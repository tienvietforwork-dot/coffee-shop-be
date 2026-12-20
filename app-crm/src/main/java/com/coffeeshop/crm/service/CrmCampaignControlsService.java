package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CampaignSendSettingsRequest;
import com.coffeeshop.crm.dto.request.CampaignSuppressionRequest;
import com.coffeeshop.crm.dto.request.CrmMessagePreviewRequest;
import com.coffeeshop.crm.dto.request.CrmMessageTemplateRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CrmCampaignControlsService {
    private final JdbcTemplate jdbc;

    public Map<String,Object> sendSettings() {
        return jdbc.queryForMap("select max_sends as \"maxSends\",window_days as \"windowDays\",updated_by as \"updatedBy\",updated_at as \"updatedAt\" from crm_campaign_send_settings where id=1");
    }

    @Transactional
    public Map<String,Object> saveSendSettings(CampaignSendSettingsRequest request,String actor) {
        jdbc.update("update crm_campaign_send_settings set max_sends=?,window_days=?,updated_by=?,updated_at=current_timestamp where id=1",
                request.maxSends(),request.windowDays(),actor);
        return sendSettings();
    }

    public List<Map<String,Object>> suppressions() {
        return jdbc.queryForList("""
                select s.id,s.channel,s.reason,
                       s.created_by,s.created_at,s.active,s.removed_by,s.removed_at
                from crm_campaign_suppressions s
                order by s.active desc,s.created_at desc,s.id desc
                """);
    }

    @Transactional
    public Map<String,Object> addSuppression(CampaignSuppressionRequest request,String actor) {
        String channel=request.channel()==null||request.channel().isBlank()?"ALL":request.channel();
        Boolean customerExists=jdbc.queryForObject("select exists(select 1 from customers where id=? and del_flag=false)",Boolean.class,request.customerId());
        if(!Boolean.TRUE.equals(customerExists)) throw new CrmNotFoundException("Không tìm thấy hồ sơ khách hàng đang hoạt động");
        Boolean duplicate=jdbc.queryForObject("""
                select exists(select 1 from crm_campaign_suppressions where customer_id=? and active=true
                  and (channel='ALL' or ?='ALL' or channel=?))
                """,Boolean.class,request.customerId(),channel,channel);
        if(Boolean.TRUE.equals(duplicate)) throw new IllegalArgumentException("Khách hàng đã có quy tắc không gửi trùng kênh này");
        Long id=jdbc.queryForObject("insert into crm_campaign_suppressions(customer_id,channel,reason,created_by) values (?,?,?,?) returning id",
                Long.class,request.customerId(),channel,request.reason(),actor);
        return suppression(id);
    }

    @Transactional
    public void removeSuppression(long id,String actor) {
        int count=jdbc.update("update crm_campaign_suppressions set active=false,removed_by=?,removed_at=current_timestamp where id=? and active=true",actor,id);
        if(count==0) throw new CrmNotFoundException("Không tìm thấy quy tắc không gửi đang hoạt động");
    }

    public List<Map<String,Object>> templates() {
        return jdbc.queryForList("select * from crm_message_templates order by active desc,updated_at desc,id desc");
    }

    @Transactional
    public Map<String,Object> createTemplate(CrmMessageTemplateRequest request,String actor) {
        validateTemplate(request);
        Long id=jdbc.queryForObject("""
                insert into crm_message_templates(name,channel,subject,content,description,active,created_by,updated_by)
                values (?,?,?,?,?,?,?,?) returning id
                """,Long.class,request.name().trim(),request.channel(),blank(request.subject())?null:request.subject().trim(),
                request.content(),request.description(),request.active(),actor,actor);
        return template(id);
    }

    @Transactional
    public Map<String,Object> updateTemplate(long id,CrmMessageTemplateRequest request,String actor) {
        template(id);
        validateTemplate(request);
        jdbc.update("""
                update crm_message_templates set name=?,channel=?,subject=?,content=?,description=?,active=?,updated_by=?,updated_at=current_timestamp where id=?
                """,request.name().trim(),request.channel(),blank(request.subject())?null:request.subject().trim(),
                request.content(),request.description(),request.active(),actor,id);
        return template(id);
    }

    @Transactional
    public void deleteTemplate(long id) {
        int count=jdbc.update("delete from crm_message_templates where id=?",id);
        if(count==0) throw new CrmNotFoundException("Không tìm thấy mẫu tin nhắn");
    }

    public Map<String,String> preview(CrmMessagePreviewRequest request) {
        String fullName=value(request.fullName(),"Nguyễn Văn A");
        String brandName=value(request.brandName(),"Coffeeholic");
        String offer=value(request.offer(),"Ưu đãi 10%");
        Map<String,String> result=new LinkedHashMap<>();
        result.put("subject",render(request.subject(),fullName,brandName,offer));
        result.put("content",render(request.content(),fullName,brandName,offer));
        return result;
    }

    private void validateTemplate(CrmMessageTemplateRequest request) {
        if("EMAIL".equals(request.channel())&&blank(request.subject()))
            throw new IllegalArgumentException("Mẫu Email cần có tiêu đề");
    }
    private String render(String text,String name,String brand,String offer) {
        return value(text,"").replace("{{fullName}}",name).replace("{{brandName}}",brand).replace("{{offer}}",offer);
    }
    private String value(String value,String fallback) { return value==null||value.isBlank()?fallback:value; }
    private boolean blank(String value) { return value==null||value.isBlank(); }
    private Map<String,Object> template(long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("select * from crm_message_templates where id=?",id);
        if(rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy mẫu tin nhắn");
        return rows.get(0);
    }
    private Map<String,Object> suppression(long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("""
                select s.id,s.channel,s.reason,s.created_by,s.created_at,s.active
                from crm_campaign_suppressions s where s.id=?
                """,id);
        if(rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy quy tắc không gửi");
        return rows.get(0);
    }
}
