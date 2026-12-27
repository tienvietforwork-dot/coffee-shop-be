package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CrmCampaignDeliveryRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignEventRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignRequest;
import com.coffeeshop.crm.dto.request.JourneyStepRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class CrmCampaignService {
    private final JdbcTemplate jdbc;
    private final CrmCampaignDeliveryGateway deliveryGateway;

    public List<Map<String,Object>> list() {
        List<Map<String,Object>> rows=jdbc.queryForList("""
                select c.*, (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id) as audience_count,
                       (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id and d.status='SENT') as sent_count,
                       (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id and d.status='FAILED') as failed_count
                from crm_campaigns c order by c.created_at desc, c.id desc
                """);
        rows.forEach(row -> row.put("journey_steps", steps(((Number)row.get("id")).longValue())));
        return rows;
    }

    @Transactional
    public Map<String,Object> create(CrmCampaignRequest r, String actor) {
        boolean ab = Boolean.TRUE.equals(r.abTest());
        if (ab && (blank(r.variantAContent()) || blank(r.variantBContent())))
            throw new IllegalArgumentException("Thử nghiệm A/B cần nội dung cho cả phương án A và B");
        if (r.groupId()!=null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from customer_groups where id=? and del_flag=false)", Boolean.class, r.groupId())))
            throw new CrmNotFoundException("Không tìm thấy nhóm khách hàng");
        String status = r.scheduledAt()!=null && r.scheduledAt().isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Bangkok"))) ? "SCHEDULED" : "DRAFT";
        validateSteps(r);
        Long id = jdbc.queryForObject("""
                insert into crm_campaigns(name,campaign_type,status,group_id,channel,subject,content,offer_text,variant_a_content,variant_b_content,ab_test,budget,scheduled_at,created_by,zalo_template_id,zalo_param_order)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """, Long.class, r.name().trim(), r.campaignType(), status, r.groupId(), r.channel(), r.subject().trim(), r.content(),
                r.offerText(),ab ? r.variantAContent() : null, ab ? r.variantBContent() : null, ab,
                r.budget()==null ? BigDecimal.ZERO : r.budget(), r.scheduledAt(), actor, r.zaloTemplateId(), r.zaloParamOrder());
        saveSteps(id, r);
        return get(id);
    }

    @Transactional
    public Map<String,Object> update(long id, CrmCampaignRequest r) {
        Map<String,Object> current=get(id);
        String status=String.valueOf(current.get("status"));
        if (!"DRAFT".equals(status) && !"SCHEDULED".equals(status))
            throw new IllegalArgumentException("Chỉ sửa được chương trình nháp hoặc đã lên lịch");
        boolean ab=Boolean.TRUE.equals(r.abTest());
        if (ab && (blank(r.variantAContent()) || blank(r.variantBContent())))
            throw new IllegalArgumentException("Thử nghiệm A/B cần nội dung cho cả phương án A và B");
        validateSteps(r);
        if (r.groupId()!=null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from customer_groups where id=? and del_flag=false)", Boolean.class, r.groupId())))
            throw new CrmNotFoundException("Không tìm thấy nhóm khách hàng");
        String nextStatus=r.scheduledAt()!=null && r.scheduledAt().isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Bangkok"))) ? "SCHEDULED" : "DRAFT";
        jdbc.update("""
                update crm_campaigns set name=?,campaign_type=?,status=?,group_id=?,channel=?,subject=?,content=?,offer_text=?,
                  variant_a_content=?,variant_b_content=?,ab_test=?,budget=?,scheduled_at=?,zalo_template_id=?,zalo_param_order=?,updated_at=current_timestamp where id=?
                """,r.name().trim(),r.campaignType(),nextStatus,r.groupId(),r.channel(),r.subject().trim(),r.content(),
                r.offerText(),ab?r.variantAContent():null,ab?r.variantBContent():null,ab,r.budget()==null?BigDecimal.ZERO:r.budget(),r.scheduledAt(),r.zaloTemplateId(),r.zaloParamOrder(),id);
        saveSteps(id, r);
        return get(id);
    }

    @Transactional
    public void delete(long id) {
        Map<String,Object> current=get(id);
        if (!"DRAFT".equals(current.get("status")) && !"SCHEDULED".equals(current.get("status")))
            throw new IllegalArgumentException("Chỉ xóa được chương trình chưa khởi chạy");
        Integer deliveries=jdbc.queryForObject("select count(*) from crm_campaign_deliveries where campaign_id=?",Integer.class,id);
        if(deliveries!=null && deliveries>0) throw new IllegalArgumentException("Chương trình đã có danh sách gửi nên không thể xóa");
        jdbc.update("delete from crm_campaigns where id=?",id);
    }

    @Transactional
    public Map<String,Object> pause(long id, boolean pause) {
        String from=pause?"ACTIVE":"PAUSED", to=pause?"PAUSED":"ACTIVE";
        if(!pause) {
            Integer queued=jdbc.queryForObject("select count(*) from crm_campaign_deliveries where campaign_id=? and status in ('QUEUED','SENDING')",Integer.class,id);
            if(queued!=null && queued==0) to="COMPLETED";
        }
        int updated=jdbc.update("update crm_campaigns set status=?,updated_at=current_timestamp where id=? and status=?",to,id,from);
        if(updated==0) throw new IllegalArgumentException(pause?"Chỉ tạm dừng được chương trình đang chạy":"Chỉ tiếp tục được chương trình đang tạm dừng");
        return get(id);
    }

    public List<Long> dueScheduledIds() {
        return jdbc.query("select id from crm_campaigns where status='SCHEDULED' and scheduled_at<=(current_timestamp at time zone 'Asia/Bangkok') order by scheduled_at,id limit 50",
                (rs,n)->rs.getLong(1));
    }

    public void launchDueScheduled() {
        for(Long id:dueScheduledIds()) {
            try { launch(id); }
            catch (IllegalArgumentException ignored) { /* another scheduler tick already started it */ }
        }
    }

    public Map<String,Object> get(long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("select * from crm_campaigns where id=?",id);
        if(rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy chiến dịch");
        Map<String,Object> campaign=rows.get(0);
        campaign.put("journey_steps", steps(id));
        return campaign;
    }

    @Transactional
    public Map<String,Object> launch(long id) {
        Map<String,Object> campaign=get(id);
        String status=String.valueOf(campaign.get("status"));
        if (!"DRAFT".equals(status) && !"SCHEDULED".equals(status)) throw new IllegalArgumentException("Chỉ khởi chạy được chiến dịch nháp hoặc đã lên lịch");
        Number group=(Number)campaign.get("group_id");
        Long groupId=group==null?null:group.longValue();
        jdbc.update("""
                insert into crm_campaign_deliveries(campaign_id,customer_id,variant,step_no,available_at)
                select ?, audience.customer_id,
                       case when ? then case when (row_number() over(order by audience.customer_id) % 2)=0 then 'B' else 'A' end else 'A' end,
                       1,current_timestamp
                from (
                  select distinct c.id as customer_id from customers c
                  where c.del_flag=false and (?::bigint is null or exists (
                    select 1 from customer_group_members gm where gm.customer_id=c.id and gm.group_id=? and gm.del_flag=false))
                    and exists (select 1 from customer_notification_preferences p where p.customer_id=c.id and p.channel=? and p.consent=true)
                    and not exists(select 1 from crm_campaign_suppressions s where s.customer_id=c.id and s.active=true and s.channel in ('ALL',?))
                    and (select count(*) from crm_campaign_deliveries d
                         where d.customer_id=c.id and (d.status in ('QUEUED','SENDING') or
                           (d.status='SENT' and d.sent_at >= current_timestamp - make_interval(days => (select window_days from crm_campaign_send_settings where id=1)))))
                        < (select max_sends from crm_campaign_send_settings where id=1)
                    and ((?='EMAIL' and nullif(btrim(c.email),'') is not null)
                      or (? in ('SMS','ZALO') and nullif(btrim(c.phone),'') is not null)
                      or (?='IN_APP' and exists(select 1 from users u where u.customer_id=c.id and u.active=true and u.del_flag=false)))
                ) audience
                on conflict(campaign_id,customer_id,step_no) do nothing
                """, id, Boolean.TRUE.equals(campaign.get("ab_test")), groupId, groupId,
                campaign.get("channel"),campaign.get("channel"),campaign.get("channel"),campaign.get("channel"),
                campaign.get("channel"));
        int queued=jdbc.queryForObject("select count(*) from crm_campaign_deliveries where campaign_id=? and status in ('QUEUED','SENDING')",Integer.class,id);
        jdbc.update("update crm_campaigns set status=?, launched_at=coalesce(launched_at,current_timestamp), updated_at=current_timestamp where id=?",queued==0?"COMPLETED":"ACTIVE",id);
        return get(id);
    }

    @Transactional
    public Map<String,Object> updateDelivery(long deliveryId, CrmCampaignDeliveryRequest request) {
        if("FAILED".equals(request.status()) && blank(request.error()))
            throw new IllegalArgumentException("Cần ghi rõ lý do gửi lỗi");
        int count;
        if("SENT".equals(request.status())) {
            Map<String,Object> pending=delivery(deliveryId);
            long customerId=((Number)pending.get("customer_id")).longValue();
            jdbc.queryForObject("select id from customers where id=? for update",Long.class,customerId);
            Map<String,Object> details=jdbc.queryForMap("""
                    select c.channel,c.status from crm_campaigns c join crm_campaign_deliveries d on d.campaign_id=c.id where d.id=?
                    """,deliveryId);
            String channel=String.valueOf(details.get("channel"));
            Boolean suppressed=jdbc.queryForObject("select exists(select 1 from crm_campaign_suppressions where customer_id=? and active=true and channel in ('ALL',?))",Boolean.class,customerId,channel);
            if(Boolean.TRUE.equals(suppressed)) throw new IllegalArgumentException("Khách hàng đang nằm trong danh sách không gửi");
            Integer maxSends=jdbc.queryForObject("select max_sends from crm_campaign_send_settings where id=1",Integer.class);
            Integer windowDays=jdbc.queryForObject("select window_days from crm_campaign_send_settings where id=1",Integer.class);
            Integer sentRecently=jdbc.queryForObject("""
                    select count(*) from crm_campaign_deliveries d
                    where d.customer_id=? and d.id<>? and (d.status in ('QUEUED','SENDING') or
                      (d.status='SENT' and d.sent_at>=current_timestamp-make_interval(days=>?)))
                    """,Integer.class,customerId,deliveryId,windowDays);
            if(sentRecently!=null&&maxSends!=null&&sentRecently>=maxSends)
                throw new IllegalArgumentException("Đã đạt giới hạn số tin trong khoảng thời gian đã cấu hình");
            count=jdbc.update("""
                    update crm_campaign_deliveries d set status=?, attempts=attempts+1,
                      last_error=null, sent_at=current_timestamp,provider_status='MANUAL'
                    where d.id=? and d.status='QUEUED'
                      and exists(select 1 from crm_campaigns c where c.id=d.campaign_id and c.status='ACTIVE')
                      and exists(select 1 from customers cu where cu.id=d.customer_id and cu.del_flag=false)
                      and exists(select 1 from customer_notification_preferences p join crm_campaigns c on c.id=d.campaign_id
                                 where p.customer_id=d.customer_id and p.channel=c.channel and p.consent=true)
                    """,request.status(),deliveryId);
        } else {
            count=jdbc.update("""
                    update crm_campaign_deliveries set status=?, attempts=attempts+1,last_error=?,sent_at=sent_at,provider_status='MANUAL'
                    where id=? and status='QUEUED'
                    """,request.status(),request.error(),deliveryId);
        }
        if(count==0) {
            Boolean exists=jdbc.queryForObject("select exists(select 1 from crm_campaign_deliveries where id=?)",Boolean.class,deliveryId);
            if(!Boolean.TRUE.equals(exists)) throw new CrmNotFoundException("Không tìm thấy lượt gửi");
            if("SENT".equals(request.status())) throw new IllegalArgumentException("Lượt gửi đang dừng, đã xử lý hoặc khách đã rút đồng ý nhận tin");
            throw new IllegalArgumentException("Lượt gửi không còn ở trạng thái chờ");
        }
        if("SENT".equals(request.status())) queueNextJourneyStep(deliveryId);
        completeCampaignIfDrained(deliveryId);
        return delivery(deliveryId);
    }

    @Transactional
    public Map<String,Object> retry(long deliveryId) {
        int count=jdbc.update("update crm_campaign_deliveries set status='QUEUED',provider_status=null,last_error=null,queued_at=current_timestamp,available_at=current_timestamp where id=? and status='FAILED'",deliveryId);
        if(count==0) throw new IllegalArgumentException("Chỉ gửi lại được lượt gửi đang lỗi");
        jdbc.update("update crm_campaigns set status='ACTIVE',updated_at=current_timestamp where id=(select campaign_id from crm_campaign_deliveries where id=?) and status='COMPLETED'",deliveryId);
        return delivery(deliveryId);
    }

    @Transactional
    public Map<String,Object> event(long deliveryId, CrmCampaignEventRequest request) {
        Map<String,Object> target=delivery(deliveryId);
        if (!"SENT".equals(target.get("status"))) throw new IllegalArgumentException("Chỉ ghi nhận sự kiện cho lượt đã gửi");
        jdbc.update("insert into crm_campaign_events(delivery_id,event_type,revenue) values (?,?,?)", deliveryId, request.eventType(), request.revenue()==null?BigDecimal.ZERO:request.revenue());
        return delivery(deliveryId);
    }

    public List<Map<String,Object>> deliveries(long campaignId) {
        get(campaignId);
        return jdbc.queryForList("""
                select d.*, c.full_name as customer_name, c.phone, c.email, campaign.channel, campaign.subject,
                  replace(replace(replace(coalesce(step.subject,nullif(campaign.subject,'')),'{{fullName}}',coalesce(c.full_name,'')),'{{brandName}}','Coffeeholic'),'{{offer}}',coalesce(campaign.offer_text,'')) as rendered_subject,
                  replace(replace(replace(coalesce(step.content,case when campaign.ab_test and d.variant='B' then campaign.variant_b_content
                       when campaign.ab_test then campaign.variant_a_content else campaign.content end),'{{fullName}}',coalesce(c.full_name,'')),'{{brandName}}','Coffeeholic'),'{{offer}}',coalesce(campaign.offer_text,'')) as rendered_content
                from crm_campaign_deliveries d join customers c on c.id=d.customer_id
                join crm_campaigns campaign on campaign.id=d.campaign_id
                left join crm_campaign_journey_steps step on step.campaign_id=campaign.id and step.step_no=d.step_no
                where d.campaign_id=? order by d.id
                """,campaignId);
    }

    public Map<String,Object> report(long campaignId) {
        Map<String,Object> campaign=get(campaignId);
        List<Map<String,Object>> variants=jdbc.queryForList("""
                select d.variant, count(distinct d.id) as recipients,
                  count(distinct d.id) filter(where d.status='SENT') as sent,
                  count(distinct e.delivery_id) filter(where e.event_type='OPEN') as opened,
                  count(distinct e.delivery_id) filter(where e.event_type='CLICK') as clicked,
                  count(distinct e.delivery_id) filter(where e.event_type='CONVERSION') as conversions,
                  coalesce(sum(e.revenue) filter(where e.event_type='CONVERSION'),0) as revenue
                from crm_campaign_deliveries d left join crm_campaign_events e on e.delivery_id=d.id
                  and (e.event_type<>'CONVERSION' or e.order_id is null or exists(
                    select 1 from orders o where o.id=e.order_id and o.status='COMPLETED' and o.del_flag=false))
                where d.campaign_id=? group by d.variant order by d.variant
                """,campaignId);
        Map<String,Object> totals=jdbc.queryForMap("""
                select count(*) as recipients, count(*) filter(where status='SENT') as sent,
                  count(*) filter(where status='FAILED') as failed,
                  (select count(distinct e.delivery_id) from crm_campaign_events e join crm_campaign_deliveries x on x.id=e.delivery_id
                    where x.campaign_id=? and e.event_type='CONVERSION' and (e.order_id is null or exists(
                      select 1 from orders o where o.id=e.order_id and o.status='COMPLETED' and o.del_flag=false))) as conversions,
                  (select count(distinct e.order_id) from crm_campaign_events e join crm_campaign_deliveries x on x.id=e.delivery_id
                    where x.campaign_id=? and e.event_type='CONVERSION' and e.order_id is not null and exists(
                      select 1 from orders o where o.id=e.order_id and o.status='COMPLETED' and o.del_flag=false)) as attributed_orders,
                  coalesce((select sum(e.revenue) from crm_campaign_events e join crm_campaign_deliveries x on x.id=e.delivery_id
                    where x.campaign_id=? and e.event_type='CONVERSION' and (e.order_id is null or exists(
                      select 1 from orders o where o.id=e.order_id and o.status='COMPLETED' and o.del_flag=false))),0) as revenue
                from crm_campaign_deliveries where campaign_id=?
                """,campaignId,campaignId,campaignId,campaignId);
        BigDecimal budget=(BigDecimal)campaign.getOrDefault("budget",BigDecimal.ZERO);
        BigDecimal revenue=(BigDecimal)totals.getOrDefault("revenue",BigDecimal.ZERO);
        Map<String,Object> result=new java.util.LinkedHashMap<>(totals);
        result.put("campaignId",campaignId); result.put("budget",budget); result.put("variants",variants);
        result.put("roi",budget.signum()==0?null:revenue.subtract(budget).divide(budget,4,java.math.RoundingMode.HALF_UP));
        result.put("attributionNote","Đơn hoàn tất được tự ghép với lượt gửi CRM gần nhất của cùng khách trong 7 ngày trước khi mua; sự kiện chuyển đổi thủ công vẫn được giữ riêng.");
        return result;
    }

    /** Automatically attributes completed orders to the latest CRM delivery within the preceding 7 days. */
    @Transactional
    public int attributeCompletedOrders() {
        try {
            return jdbc.update("""
                    insert into crm_campaign_events(delivery_id,event_type,revenue,order_id,occurred_at)
                    select picked.delivery_id,'CONVERSION',coalesce(o.total_amount,0),o.id,o.ordered_at
                    from orders o
                    join lateral (
                      select d.id as delivery_id
                      from crm_campaign_deliveries d join crm_campaigns c on c.id=d.campaign_id
                      where d.customer_id=o.customer_id and d.status='SENT'
                        and d.sent_at<=o.ordered_at and d.sent_at>=o.ordered_at-interval '7 days'
                      order by d.sent_at desc,d.id desc limit 1
                    ) picked on true
                    where o.status='COMPLETED' and o.del_flag=false
                      and not exists(select 1 from crm_campaign_events e where e.event_type='CONVERSION' and e.order_id=o.id)
                    on conflict(order_id) where event_type='CONVERSION' and order_id is not null do nothing
                    """);
        } catch (DataAccessException ex) {
            log.warn("CRM order attribution is not ready; apply database/migrate_crm_remaining_uc.sql before enabling it: {}", ex.getMostSpecificCause().getMessage());
            return 0;
        }
    }

    /** Sends due rows only for channels whose provider is explicitly enabled. */
    public int dispatchDue() {
        List<String> channels=deliveryGateway.automaticChannels();
        if (channels.isEmpty()) return 0;
        String placeholders=String.join(",",java.util.Collections.nCopies(channels.size(),"?"));
        List<Long> ids=jdbc.query("""
                select d.id from crm_campaign_deliveries d join crm_campaigns c on c.id=d.campaign_id
                where d.status='QUEUED' and d.available_at<=current_timestamp and c.status='ACTIVE' and c.channel in (%s)
                order by d.available_at,d.id limit 50
                """.formatted(placeholders),(rs,n)->rs.getLong(1),channels.toArray());
        int processed=0;
        for(Long id:ids) if(dispatchOne(id)) processed++;
        return processed;
    }

    @Transactional
    public boolean dispatchOne(long deliveryId) {
        List<Map<String,Object>> rows=jdbc.queryForList("""
                select d.id,d.customer_id,d.campaign_id,d.step_no,d.variant,d.attempts,
                       c.channel,c.subject,c.content,c.offer_text,c.ab_test,c.variant_a_content,c.variant_b_content,
                       c.zalo_template_id,c.zalo_param_order,c.status as campaign_status,
                       cust.full_name,cust.phone,cust.email,cust.del_flag as customer_deleted,
                       coalesce(step.subject,nullif(c.subject,'')) as send_subject,
                       coalesce(step.content,case when c.ab_test and d.variant='B' then c.variant_b_content when c.ab_test then c.variant_a_content else c.content end) as send_content
                from crm_campaign_deliveries d join crm_campaigns c on c.id=d.campaign_id
                join customers cust on cust.id=d.customer_id
                left join crm_campaign_journey_steps step on step.campaign_id=c.id and step.step_no=d.step_no
                where d.id=? and d.status='QUEUED' and d.available_at<=current_timestamp and c.status='ACTIVE'
                limit 1 for update of d skip locked
                """,deliveryId);
        if(rows.isEmpty()) return false;
        Map<String,Object> row=rows.get(0);
        String channel=String.valueOf(row.get("channel"));
        if(!deliveryGateway.supports(channel)) return false;
        long customerId=((Number)row.get("customer_id")).longValue();
        jdbc.queryForObject("select id from customers where id=? for update",Long.class,customerId);
        if(Boolean.TRUE.equals(row.get("customer_deleted"))) {
            jdbc.update("update crm_campaign_deliveries set status='FAILED',attempts=attempts+1,last_error='Hồ sơ khách hàng không còn hoạt động',provider_status='BLOCKED' where id=? and status='QUEUED'",deliveryId);
            completeCampaignIfDrained(deliveryId);
            return true;
        }
        Boolean consent=jdbc.queryForObject("select exists(select 1 from customer_notification_preferences where customer_id=? and channel=? and consent=true)",Boolean.class,customerId,channel);
        Boolean suppressed=jdbc.queryForObject("select exists(select 1 from crm_campaign_suppressions where customer_id=? and active=true and channel in ('ALL',?))",Boolean.class,customerId,channel);
        Integer maxSends=jdbc.queryForObject("select max_sends from crm_campaign_send_settings where id=1",Integer.class);
        Integer windowDays=jdbc.queryForObject("select window_days from crm_campaign_send_settings where id=1",Integer.class);
        Integer sentRecently=jdbc.queryForObject("""
                select count(*) from crm_campaign_deliveries d
                where d.customer_id=? and d.status in ('SENT','SENDING')
                  and (d.status='SENDING' or d.sent_at>=current_timestamp-make_interval(days=>?))
                """,Integer.class,customerId,windowDays);
        if(!Boolean.TRUE.equals(consent)||Boolean.TRUE.equals(suppressed)||(maxSends!=null&&sentRecently!=null&&sentRecently>=maxSends)) {
            String reason=!Boolean.TRUE.equals(consent)?"Khách chưa đồng ý nhận tin qua kênh này":Boolean.TRUE.equals(suppressed)?"Khách nằm trong danh sách không gửi":"Đã đạt giới hạn tần suất gửi";
            jdbc.update("update crm_campaign_deliveries set status='FAILED',attempts=attempts+1,last_error=?,provider_status='BLOCKED' where id=? and status='QUEUED'",reason,deliveryId);
            completeCampaignIfDrained(deliveryId);
            return true;
        }
        int claimed=jdbc.update("update crm_campaign_deliveries set status='SENDING',attempts=attempts+1,last_error=null where id=? and status='QUEUED'",deliveryId);
        if(claimed==0) return false;
        String recipient="EMAIL".equals(channel)?(String)row.get("email"):(String)row.get("phone");
        String content=render(String.valueOf(row.get("send_content")),row);
        String subject=render(String.valueOf(row.get("send_subject")),row);
        CrmCampaignDeliveryGateway.Result result=deliveryGateway.send(channel,recipient,subject,content,
                (String)row.get("full_name"),(String)row.get("offer_text"),(String)row.get("zalo_template_id"),
                (String)row.get("zalo_param_order"),"crm-"+deliveryId);
        if(result.accepted()) {
            jdbc.update("update crm_campaign_deliveries set status='SENT',sent_at=current_timestamp,provider_ref=?,provider_status='ACCEPTED',last_error=null where id=? and status='SENDING'",result.providerRef(),deliveryId);
            queueNextJourneyStep(deliveryId);
        } else {
            jdbc.update("update crm_campaign_deliveries set status='FAILED',provider_status='FAILED',last_error=? where id=? and status='SENDING'",result.error(),deliveryId);
        }
        completeCampaignIfDrained(deliveryId);
        return true;
    }

    @Transactional
    public Map<String,Object> providerCallback(String requestId,String smsId,Integer sendStatus,Integer sendFailed,String errorInfo) {
        Long id=null;
        if(requestId!=null&&requestId.startsWith("crm-")) {
            try { id=Long.parseLong(requestId.substring(4)); } catch(NumberFormatException ignored) { }
        }
        if(id==null&&smsId!=null&&!smsId.isBlank()) {
            List<Long> found=jdbc.query("select id from crm_campaign_deliveries where provider_ref=? order by id desc limit 1",(rs,n)->rs.getLong(1),smsId);
            if(!found.isEmpty()) id=found.get(0);
        }
        if(id==null) throw new CrmNotFoundException("Không tìm thấy lượt gửi ứng với callback của nhà cung cấp");
        boolean failed=(sendFailed!=null&&sendFailed>0)||Integer.valueOf(4).equals(sendStatus);
        String providerStatus=failed?"FAILED":Integer.valueOf(5).equals(sendStatus)?"DELIVERED":"ACCEPTED";
        String safeError=failed?(blank(errorInfo)?"Nhà cung cấp báo gửi lỗi":errorInfo.substring(0,Math.min(errorInfo.length(),900))):null;
        jdbc.update("update crm_campaign_deliveries set provider_status=?,provider_ref=coalesce(provider_ref,?),last_error=case when ?='FAILED' then ? else last_error end,status=case when ?='FAILED' and status='SENT' then 'FAILED' else status end where id=?",
                providerStatus,smsId,providerStatus,safeError,providerStatus,id);
        return delivery(id);
    }

    public Map<String,Object> deliveryMode() {
        return Map.of("mode",deliveryGateway.mode(),"automaticChannels",deliveryGateway.automaticChannels());
    }

    private void validateSteps(CrmCampaignRequest request) {
        List<JourneyStepRequest> steps=request.journeySteps()==null?List.of():request.journeySteps();
        if(!"JOURNEY".equals(request.campaignType())&&!steps.isEmpty()) throw new IllegalArgumentException("Chỉ hành trình chăm sóc mới có nhiều bước");
        if("JOURNEY".equals(request.campaignType())) for(JourneyStepRequest step:steps)
            if(step.delayHours()==null||step.delayHours()<1||blank(step.content())) throw new IllegalArgumentException("Mỗi bước hành trình cần số giờ chờ và nội dung");
        if("ZALO".equals(request.channel())&&deliveryGateway.supports("ZALO")&&(blank(request.zaloTemplateId())||blank(request.zaloParamOrder())))
            throw new IllegalArgumentException("Gửi Zalo tự động cần mã ZNS đã duyệt và thứ tự biến");
    }

    private void saveSteps(long campaignId,CrmCampaignRequest request) {
        jdbc.update("delete from crm_campaign_journey_steps where campaign_id=?",campaignId);
        if(!"JOURNEY".equals(request.campaignType())||request.journeySteps()==null) return;
        int stepNo=2;
        for(JourneyStepRequest step:request.journeySteps()) jdbc.update("insert into crm_campaign_journey_steps(campaign_id,step_no,delay_hours,subject,content) values (?,?,?,?,?)",
                campaignId,stepNo++,step.delayHours(),blank(step.subject())?null:step.subject().trim(),step.content().trim());
    }

    private List<Map<String,Object>> steps(long campaignId) {
        return jdbc.queryForList("select step_no as \"stepNo\",delay_hours as \"delayHours\",subject,content from crm_campaign_journey_steps where campaign_id=? order by step_no",campaignId);
    }

    private void queueNextJourneyStep(long deliveryId) {
        Map<String,Object> current=jdbc.queryForMap("""
                select d.campaign_id,d.customer_id,d.step_no,c.campaign_type from crm_campaign_deliveries d
                join crm_campaigns c on c.id=d.campaign_id where d.id=?
                """,deliveryId);
        if(!"JOURNEY".equals(current.get("campaign_type"))) return;
        long campaignId=((Number)current.get("campaign_id")).longValue();
        long customerId=((Number)current.get("customer_id")).longValue();
        int next=((Number)current.get("step_no")).intValue()+1;
        List<Integer> delays=jdbc.query("select delay_hours from crm_campaign_journey_steps where campaign_id=? and step_no=?",(rs,n)->rs.getInt(1),campaignId,next);
        if(delays.isEmpty()) return;
        jdbc.update("""
                insert into crm_campaign_deliveries(campaign_id,customer_id,variant,step_no,available_at)
                select ?,?,?,?,current_timestamp+make_interval(hours=>?)
                where exists(select 1 from customers c where c.id=? and c.del_flag=false)
                on conflict(campaign_id,customer_id,step_no) do nothing
                """,campaignId,customerId,"A",next,delays.get(0),customerId);
    }

    private void completeCampaignIfDrained(long deliveryId) {
        jdbc.update("""
                update crm_campaigns c set status='COMPLETED',updated_at=current_timestamp
                where c.id=(select campaign_id from crm_campaign_deliveries where id=?) and c.status='ACTIVE'
                  and not exists(select 1 from crm_campaign_deliveries d where d.campaign_id=c.id and d.status in ('QUEUED','SENDING'))
                """,deliveryId);
    }

    private String render(String text,Map<String,Object> row) {
        Object name=row.get("full_name"),offer=row.get("offer_text");
        return (text==null?"":text).replace("{{fullName}}",name==null?"":name.toString())
                .replace("{{brandName}}","Coffeeholic").replace("{{offer}}",offer==null?"":offer.toString());
    }

    private Map<String,Object> delivery(long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("select * from crm_campaign_deliveries where id=?",id);
        if(rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy lượt gửi");
        return rows.get(0);
    }
    private boolean blank(String s) { return s==null || s.isBlank(); }
}
