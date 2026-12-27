package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CustomerRetentionPolicyRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC-135: anonymizes expired, soft-deleted profiles while keeping business record links intact. */
@Service
@RequiredArgsConstructor
public class CustomerRetentionService {
    private static final int BATCH_SIZE = 200;
    private static final String ANON = "Đã ẩn danh theo chính sách lưu trữ";
    private final JdbcTemplate jdbc;

    public Map<String, Object> policy() {
        return jdbc.queryForMap("""
                select enabled,retention_days as "retentionDays",updated_by as "updatedBy",updated_at as "updatedAt"
                from crm_customer_retention_policy where id=1
                """);
    }

    @Transactional
    public Map<String, Object> savePolicy(CustomerRetentionPolicyRequest request, String actor) {
        jdbc.update("""
                update crm_customer_retention_policy
                   set enabled=?,retention_days=?,updated_by=?,updated_at=current_timestamp where id=1
                """, request.enabled(), request.retentionDays(), safeActor(actor, 100));
        return policy();
    }

    public Map<String, Object> preview() {
        int days = jdbc.queryForObject("select retention_days from crm_customer_retention_policy where id=1", Integer.class);
        Map<String, Object> counts = jdbc.queryForMap("""
                with p as (select current_timestamp-make_interval(days=>?) as cutoff)
                select count(*) filter(where c.del_flag=true) as "softDeletedCustomers",
                       count(*) filter(where c.del_flag=true and c.deleted_at is null) as "missingDeletionDate",
                       count(*) filter(where c.del_flag=true and c.deleted_at is not null and c.crm_anonymized_at is null
                                       and c.deleted_at>(select cutoff from p)) as "waitingForRetention",
                       count(*) filter(where c.del_flag=true and c.deleted_at is not null and c.crm_anonymized_at is null
                                       and c.deleted_at<=(select cutoff from p)
                                       and exists(select 1 from users u where u.customer_id=c.id and u.active=true and u.del_flag=false)) as "activeLoginAccounts",
                       count(*) filter(where c.crm_anonymized_at is not null) as "alreadyAnonymized",
                       count(*) filter(where c.del_flag=true and c.deleted_at is not null and c.crm_anonymized_at is null
                                       and c.deleted_at<=(select cutoff from p)
                                       and not exists(select 1 from users u where u.customer_id=c.id and u.active=true and u.del_flag=false)) as "eligibleCustomers"
                from customers c
                """, days);
        Map<String, Object> result = new LinkedHashMap<>(counts);
        result.put("retentionDays", days);
        result.put("cutoffAt", jdbc.queryForObject("select current_timestamp-make_interval(days=>?)", java.time.LocalDateTime.class, days));
        result.put("scope", "Chỉ hồ sơ đã xóa mềm, đã có ngày xóa, quá thời hạn và không còn tài khoản khách đang hoạt động.");
        return result;
    }

    public List<Map<String, Object>> runs() {
        return jdbc.queryForList("""
                select id,trigger_type as "triggerType",retention_days as "retentionDays",
                       anonymized_customers as "anonymizedCustomers",anonymized_addresses as "anonymizedAddresses",
                       anonymized_accounts as "anonymizedAccounts",executed_by as "executedBy",executed_at as "executedAt"
                from crm_customer_anonymization_runs order by executed_at desc,id desc limit 50
                """);
    }

    @Transactional
    public Map<String, Object> runNow(String actor) {
        return run("MANUAL", safeActor(actor, 100));
    }

    @Transactional
    public Map<String, Object> runAutomatically() {
        Map<String, Object> policy = policy();
        if (!Boolean.TRUE.equals(policy.get("enabled"))) return Map.of("skipped", true, "reason", "Chính sách đang tắt");
        return run("AUTO", "crm-retention-job");
    }

    private Map<String, Object> run(String trigger, String actor) {
        Map<String, Object> policy = policy();
        if (!Boolean.TRUE.equals(policy.get("enabled")))
            throw new IllegalArgumentException("Hãy bật chính sách lưu trữ trước khi chạy ẩn danh");
        int days = ((Number) policy.get("retentionDays")).intValue();
        List<Long> customerIds = jdbc.query("""
                select c.id
                from customers c
                where c.del_flag=true and c.deleted_at is not null and c.crm_anonymized_at is null
                  and c.deleted_at <= current_timestamp-make_interval(days=>?)
                  and not exists(select 1 from users u where u.customer_id=c.id and u.active=true and u.del_flag=false)
                order by c.deleted_at,c.id
                limit 200
                for update of c skip locked
                """, (rs, row) -> rs.getLong(1), days);

        int addresses = 0;
        int accounts = 0;
        for (Long customerId : customerIds) {
            // Keep transaction/history foreign keys, but remove direct identifiers and free-text CRM notes.
            accounts += jdbc.update("""
                    update users set username='CRM-ANON-'||id::text,full_name=null,email=null,phone=null,
                                     active=false,del_flag=true,del_user='crm-retention',updated_by=?,updated_at=current_timestamp
                    where customer_id=? and del_flag=false
                    """, safeActor(actor, 50), customerId);
            addresses += jdbc.update("""
                    update customer_addresses set label=null,recipient_name=?,recipient_phone='000000000000000',address=?,
                                                 is_default=false,del_flag=true,del_user='crm-retention',
                                                 updated_by=?,updated_at=current_timestamp
                    where customer_id=?
                    """, ANON, ANON, safeActor(actor, 50), customerId);
            jdbc.update("""
                    update customers set full_name=?,phone='000000000000000',email=null,date_of_birth=null,gender=null,
                                        description=null,loyalty_points=0,crm_anonymized_at=current_timestamp,
                                        updated_by=?,updated_at=current_timestamp,del_user='crm-retention'
                    where id=? and del_flag=true and crm_anonymized_at is null
                    """, ANON, safeActor(actor, 50), customerId);

            redactIfPresent("customer_profile_history", """
                    update customer_profile_history set before_values='{"anonymized":true}'::jsonb,
                        after_values='{"anonymized":true}'::jsonb where customer_id=?
                    """, customerId);
            redactIfPresent("crm_customer_audit_logs", """
                    update crm_customer_audit_logs set details='{"redacted":true}'::jsonb where customer_id=?
                    """, customerId);
            redactIfPresent("interactions", "update interactions set content=?,note=null,outcome=null,updated_by=?,updated_at=current_timestamp where customer_id=?", ANON, safeActor(actor, 50), customerId);
            redactIfPresent("feedbacks", "update feedbacks set topic=null,content=?,resolution=null,updated_by=?,updated_at=current_timestamp where customer_id=?", ANON, safeActor(actor, 50), customerId);
            redactRelatedIfPresent("feedback_responses", "update feedback_responses set message=? where feedback_id in (select id from feedbacks where customer_id=?)", ANON, customerId);
            redactIfPresent("customer_surveys", "update customer_surveys set answer=? where customer_id=?", ANON, customerId);
            redactIfPresent("crm_customer_data_rights_requests", "update crm_customer_data_rights_requests set details=null,resolution_note=null where customer_id=?", customerId);
            redactIfPresent("customer_notification_consent_history", "update customer_notification_consent_history set changed_by='anonymized' where customer_id=?", customerId);
            redactRelatedIfPresent("crm_manager_notifications", "update crm_manager_notifications set message=? where feedback_id in (select id from feedbacks where customer_id=?)", ANON, customerId);
            redactRelatedIfPresent("crm_campaign_deliveries", "update crm_campaign_deliveries set last_error=null where customer_id=?", customerId);
        }

        Long runId = jdbc.queryForObject("""
                insert into crm_customer_anonymization_runs(trigger_type,retention_days,anonymized_customers,
                    anonymized_addresses,anonymized_accounts,executed_by)
                values (?,?,?,?,?,?) returning id
                """, Long.class, trigger, days, customerIds.size(), addresses, accounts, actor);
        Map<String, Object> run = jdbc.queryForMap("""
                select id,trigger_type as "triggerType",retention_days as "retentionDays",
                       anonymized_customers as "anonymizedCustomers",anonymized_addresses as "anonymizedAddresses",
                       anonymized_accounts as "anonymizedAccounts",executed_by as "executedBy",executed_at as "executedAt"
                from crm_customer_anonymization_runs where id=?
                """, runId);
        return run;
    }

    private void redactIfPresent(String table, String sql, Object... args) {
        if (tableExists(table)) jdbc.update(sql, args);
    }

    private void redactRelatedIfPresent(String table, String sql, Object... args) {
        if (tableExists(table)) jdbc.update(sql, args);
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass(?) is not null", Boolean.class, "public." + table));
    }

    private String safeActor(String actor, int maxLength) {
        if (actor == null || actor.isBlank()) return "system";
        return actor.length() <= maxLength ? actor : actor.substring(0, maxLength);
    }
}
