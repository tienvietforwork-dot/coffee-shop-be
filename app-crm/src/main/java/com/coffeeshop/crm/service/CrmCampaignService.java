package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CrmCampaignDeliveryRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignEventRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CrmCampaignService {
    private final JdbcTemplate jdbc;

    public List<Map<String,Object>> list() {
        return jdbc.queryForList("""
                select c.*, (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id) as audience_count,
                       (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id and d.status='SENT') as sent_count,
                       (select count(*) from crm_campaign_deliveries d where d.campaign_id=c.id and d.status='FAILED') as failed_count
                from crm_campaigns c order by c.created_at desc, c.id desc
                """);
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
        Long id = jdbc.queryForObject("""
                insert into crm_campaigns(name,campaign_type,status,group_id,channel,subject,content,offer_text,variant_a_content,variant_b_content,ab_test,budget,scheduled_at,created_by)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """, Long.class, r.name().trim(), r.campaignType(), status, r.groupId(), r.channel(), r.subject().trim(), r.content(),
                r.offerText(),ab ? r.variantAContent() : null, ab ? r.variantBContent() : null, ab,
                r.budget()==null ? BigDecimal.ZERO : r.budget(), r.scheduledAt(), actor);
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
        if (r.groupId()!=null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from customer_groups where id=? and del_flag=false)", Boolean.class, r.groupId())))
            throw new CrmNotFoundException("Không tìm thấy nhóm khách hàng");
        String nextStatus=r.scheduledAt()!=null && r.scheduledAt().isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Bangkok"))) ? "SCHEDULED" : "DRAFT";
        jdbc.update("""
                update crm_campaigns set name=?,campaign_type=?,status=?,group_id=?,channel=?,subject=?,content=?,offer_text=?,
                  variant_a_content=?,variant_b_content=?,ab_test=?,budget=?,scheduled_at=?,updated_at=current_timestamp where id=?
                """,r.name().trim(),r.campaignType(),nextStatus,r.groupId(),r.channel(),r.subject().trim(),r.content(),
                r.offerText(),ab?r.variantAContent():null,ab?r.variantBContent():null,ab,r.budget()==null?BigDecimal.ZERO:r.budget(),r.scheduledAt(),id);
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
            Integer queued=jdbc.queryForObject("select count(*) from crm_campaign_deliveries where campaign_id=? and status='QUEUED'",Integer.class,id);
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
        return rows.get(0);
    }

    @Transactional
    public Map<String,Object> launch(long id) {
        Map<String,Object> campaign=get(id);
        String status=String.valueOf(campaign.get("status"));
        if (!"DRAFT".equals(status) && !"SCHEDULED".equals(status)) throw new IllegalArgumentException("Chỉ khởi chạy được chiến dịch nháp hoặc đã lên lịch");
        Number group=(Number)campaign.get("group_id");
        Long groupId=group==null?null:group.longValue();
        jdbc.update("""
                insert into crm_campaign_deliveries(campaign_id,customer_id,variant)
                select ?, audience.customer_id,
                       case when ? then case when (row_number() over(order by audience.customer_id) % 2)=0 then 'B' else 'A' end else 'A' end
                from (
                  select distinct c.id as customer_id from customers c
                  where c.del_flag=false and (?::bigint is null or exists (
                    select 1 from customer_group_members gm where gm.customer_id=c.id and gm.group_id=? and gm.del_flag=false))
                    and exists (select 1 from customer_notification_preferences p where p.customer_id=c.id and p.channel=? and p.consent=true)
                    and not exists(select 1 from crm_campaign_suppressions s where s.customer_id=c.id and s.active=true and s.channel in ('ALL',?))
                    and (select count(*) from crm_campaign_deliveries d join crm_campaigns prior on prior.id=d.campaign_id
                         where d.customer_id=c.id and prior.channel=? and (d.status='QUEUED' or
                           (d.status='SENT' and d.sent_at >= current_timestamp - make_interval(days => (select window_days from crm_campaign_send_settings where id=1)))))
                        < (select max_sends from crm_campaign_send_settings where id=1)
                    and ((?='EMAIL' and nullif(btrim(c.email),'') is not null)
                      or (? in ('SMS','ZALO') and nullif(btrim(c.phone),'') is not null)
                      or (?='IN_APP' and exists(select 1 from users u where u.customer_id=c.id and u.active=true and u.del_flag=false)))
                ) audience
                on conflict(campaign_id,customer_id) do nothing
                """, id, Boolean.TRUE.equals(campaign.get("ab_test")), groupId, groupId,
                campaign.get("channel"),campaign.get("channel"),campaign.get("channel"),campaign.get("channel"),
                campaign.get("channel"),campaign.get("channel"));
        int queued=jdbc.queryForObject("select count(*) from crm_campaign_deliveries where campaign_id=? and status='QUEUED'",Integer.class,id);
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
                    select count(*) from crm_campaign_deliveries d join crm_campaigns c on c.id=d.campaign_id
                    where d.customer_id=? and c.channel=? and d.status='SENT'
                      and d.sent_at>=current_timestamp-make_interval(days=>?)
                    """,Integer.class,customerId,channel,windowDays);
            if(sentRecently!=null&&maxSends!=null&&sentRecently>=maxSends)
                throw new IllegalArgumentException("Đã đạt giới hạn số tin trong khoảng thời gian đã cấu hình");
            count=jdbc.update("""
                    update crm_campaign_deliveries d set status=?, attempts=attempts+1,
                      last_error=null, sent_at=current_timestamp
                    where d.id=? and d.status='QUEUED'
                      and exists(select 1 from crm_campaigns c where c.id=d.campaign_id and c.status='ACTIVE')
                      and exists(select 1 from customer_notification_preferences p join crm_campaigns c on c.id=d.campaign_id
                                 where p.customer_id=d.customer_id and p.channel=c.channel and p.consent=true)
                    """,request.status(),deliveryId);
        } else {
            count=jdbc.update("""
                    update crm_campaign_deliveries set status=?, attempts=attempts+1,last_error=?,sent_at=sent_at
                    where id=? and status='QUEUED'
                    """,request.status(),request.error(),deliveryId);
        }
        if(count==0) {
            Boolean exists=jdbc.queryForObject("select exists(select 1 from crm_campaign_deliveries where id=?)",Boolean.class,deliveryId);
            if(!Boolean.TRUE.equals(exists)) throw new CrmNotFoundException("Không tìm thấy lượt gửi");
            if("SENT".equals(request.status())) throw new IllegalArgumentException("Lượt gửi đang dừng, đã xử lý hoặc khách đã rút đồng ý nhận tin");
            throw new IllegalArgumentException("Lượt gửi không còn ở trạng thái chờ");
        }
        jdbc.update("""
                update crm_campaigns c set status='COMPLETED',updated_at=current_timestamp
                where c.id=(select campaign_id from crm_campaign_deliveries where id=?) and c.status='ACTIVE'
                  and not exists(select 1 from crm_campaign_deliveries d where d.campaign_id=c.id and d.status='QUEUED')
                """,deliveryId);
        return delivery(deliveryId);
    }

    @Transactional
    public Map<String,Object> retry(long deliveryId) {
        int count=jdbc.update("update crm_campaign_deliveries set status='QUEUED', last_error=null, queued_at=current_timestamp where id=? and status='FAILED'",deliveryId);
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
                  replace(replace(replace(campaign.subject,'{{fullName}}',coalesce(c.full_name,'')),'{{brandName}}','Coffeeholic'),'{{offer}}',coalesce(campaign.offer_text,'')) as rendered_subject,
                  replace(replace(replace(case when campaign.ab_test and d.variant='B' then campaign.variant_b_content
                       when campaign.ab_test then campaign.variant_a_content else campaign.content end,'{{fullName}}',coalesce(c.full_name,'')),'{{brandName}}','Coffeeholic'),'{{offer}}',coalesce(campaign.offer_text,'')) as rendered_content
                from crm_campaign_deliveries d join customers c on c.id=d.customer_id
                join crm_campaigns campaign on campaign.id=d.campaign_id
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
                where d.campaign_id=? group by d.variant order by d.variant
                """,campaignId);
        Map<String,Object> totals=jdbc.queryForMap("""
                select count(*) as recipients, count(*) filter(where status='SENT') as sent,
                  count(*) filter(where status='FAILED') as failed,
                  (select count(distinct e.delivery_id) from crm_campaign_events e join crm_campaign_deliveries x on x.id=e.delivery_id where x.campaign_id=? and e.event_type='CONVERSION') as conversions,
                  coalesce((select sum(e.revenue) from crm_campaign_events e join crm_campaign_deliveries x on x.id=e.delivery_id where x.campaign_id=? and e.event_type='CONVERSION'),0) as revenue
                from crm_campaign_deliveries where campaign_id=?
                """,campaignId,campaignId,campaignId);
        BigDecimal budget=(BigDecimal)campaign.getOrDefault("budget",BigDecimal.ZERO);
        BigDecimal revenue=(BigDecimal)totals.getOrDefault("revenue",BigDecimal.ZERO);
        Map<String,Object> result=new java.util.LinkedHashMap<>(totals);
        result.put("campaignId",campaignId); result.put("budget",budget); result.put("variants",variants);
        result.put("roi",budget.signum()==0?null:revenue.subtract(budget).divide(budget,4,java.math.RoundingMode.HALF_UP));
        result.put("attributionNote","Doanh thu dựa trên sự kiện CONVERSION được ghi nhận cho từng lượt gửi; không tự suy đoán đơn hàng.");
        return result;
    }

    private Map<String,Object> delivery(long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("select * from crm_campaign_deliveries where id=?",id);
        if(rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy lượt gửi");
        return rows.get(0);
    }
    private boolean blank(String s) { return s==null || s.isBlank(); }
}
