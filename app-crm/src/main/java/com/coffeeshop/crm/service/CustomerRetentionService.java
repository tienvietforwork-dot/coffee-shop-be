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

    /** Immediate one-customer anonymization after an approved deletion request. */
    @Transactional
    public Map<String, Object> anonymizeForDataRights(long customerId, String actor) {
        Map<String, Object> customer = jdbc.queryForMap(
                "select crm_anonymized_at as \"anonymizedAt\" from customers where id=? for update", customerId);
        if (customer.get("anonymizedAt") != null) {
            return Map.of("alreadyAnonymized", true, "anonymizedCustomers", 0, "anonymizedAddresses", 0, "anonymizedAccounts", 0);
        }
        Boolean activeAccount = jdbc.queryForObject("""
                select exists(select 1 from users where customer_id=? and active=true and del_flag=false)
                """, Boolean.class, customerId);
        if (Boolean.TRUE.equals(activeAccount)) {
            throw new IllegalArgumentException("Tài khoản đăng nhập vẫn đang hoạt động. Hãy xử lý việc đóng tài khoản trong hệ thống tài khoản trước; CRM không thay đổi thông tin đăng nhập.");
        }
        Map<String, Integer> counts = anonymizeCustomer(customerId, actor, "crm-data-rights");
        Long runId = jdbc.queryForObject("""
                insert into crm_customer_anonymization_runs(trigger_type,retention_days,anonymized_customers,
                    anonymized_addresses,anonymized_accounts,executed_by)
                values ('RIGHTS',0,1,?,?,?) returning id
                """, Long.class, counts.get("addresses"), counts.get("accounts"), safeActor(actor, 100));
        return Map.of("alreadyAnonymized", false, "runId", runId, "anonymizedCustomers", 1,
                "anonymizedAddresses", counts.get("addresses"), "anonymizedAccounts", counts.get("accounts"));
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
            Map<String, Integer> changed = anonymizeCustomer(customerId, actor, "crm-retention");
            addresses += changed.get("addresses");
            accounts += changed.get("accounts");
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

    private Map<String, Integer> anonymizeCustomer(long customerId, String actor, String deletedBy) {
        String safeActor = safeActor(actor, 50);
        int accounts = jdbc.update("""
                update users set username='CRM-ANON-'||id::text,full_name=null,email=null,phone=null,
                                 active=false,del_flag=true,del_user=?,updated_by=?,updated_at=current_timestamp
                where customer_id=?
                """, deletedBy, safeActor, customerId);
        int addresses = jdbc.update("""
                update customer_addresses set label=null,recipient_name=?,recipient_phone='000000000000000',address=?,
                                             is_default=false,del_flag=true,del_user=?,updated_by=?,updated_at=current_timestamp
                where customer_id=?
                """, ANON, ANON, deletedBy, safeActor, customerId);
        jdbc.update("""
                update customers set full_name=?,phone='000000000000000',email=null,date_of_birth=null,gender=null,
                                    description=null,loyalty_points=0,crm_anonymized_at=current_timestamp,
                                    del_flag=true,deleted_at=coalesce(deleted_at,current_timestamp),del_user=?,
                                    updated_by=?,updated_at=current_timestamp
                where id=? and crm_anonymized_at is null
                """, ANON, deletedBy, safeActor, customerId);

        redactIfPresent("customer_profile_history", """
                update customer_profile_history set before_values='{"anonymized":true}'::jsonb,
                    after_values='{"anonymized":true}'::jsonb where customer_id=?
                """, customerId);
        redactIfPresent("crm_customer_audit_logs", """
                update crm_customer_audit_logs set details='{"redacted":true}'::jsonb where customer_id=?
                """, customerId);
        redactIfPresent("interactions", "update interactions set content=?,note=null,outcome=null,updated_by=?,updated_at=current_timestamp where customer_id=?", ANON, safeActor, customerId);
        redactIfPresent("feedbacks", "update feedbacks set topic=null,content=?,resolution=null,updated_by=?,updated_at=current_timestamp where customer_id=?", ANON, safeActor, customerId);
        redactRelatedIfPresent("feedback_responses", "update feedback_responses set message=? where feedback_id in (select id from feedbacks where customer_id=?)", ANON, customerId);
        redactIfPresent("customer_surveys", "update customer_surveys set answer=? where customer_id=?", ANON, customerId);
        redactIfPresent("crm_customer_data_rights_requests", "update crm_customer_data_rights_requests set details=null,resolution_note=null,scope_codes=null,request_field=null,current_value=null,requested_value=null where customer_id=?", customerId);
        redactRelatedIfPresent("crm_customer_data_rights_messages", "update crm_customer_data_rights_messages set sender_name='anonymized',message='[Đã ẩn danh]' where request_id in (select id from crm_customer_data_rights_requests where customer_id=?)", customerId);
        if (tableExists("customer_notification_consent_history")) {
            jdbc.update("update customer_notification_consent_history set changed_by='anonymized' where customer_id=?", customerId);
            if (columnExists("customer_notification_consent_history", "actor"))
                jdbc.update("update customer_notification_consent_history set actor='anonymized' where customer_id=?", customerId);
        }
        redactRelatedIfPresent("crm_manager_notifications", "update crm_manager_notifications set message=? where feedback_id in (select id from feedbacks where customer_id=?)", ANON, customerId);
        redactRelatedIfPresent("crm_campaign_deliveries", "update crm_campaign_deliveries set last_error=null where customer_id=?", customerId);
        return Map.of("addresses", addresses, "accounts", accounts);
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

    private boolean columnExists(String table, String column) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from information_schema.columns
                              where table_schema='public' and table_name=? and column_name=?)
                """, Boolean.class, table, column));
    }

    private String safeActor(String actor, int maxLength) {
        if (actor == null || actor.isBlank()) return "system";
        return actor.length() <= maxLength ? actor : actor.substring(0, maxLength);
    }
}
