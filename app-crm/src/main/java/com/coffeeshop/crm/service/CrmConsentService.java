package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.NotificationConsentRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CrmConsentService {
    private final JdbcTemplate jdbc;

    public long customerId(String username) {
        List<Long> ids=jdbc.query("select customer_id from users where username=? and active=true and del_flag=false and customer_id is not null",
                (rs,n)->rs.getLong(1),username);
        if(ids.isEmpty()) throw new CrmNotFoundException("Tài khoản chưa liên kết hồ sơ khách hàng");
        return ids.get(0);
    }

    public List<Map<String,Object>> preferences(String username) {
        return jdbc.queryForList("select channel,consent,policy_version,updated_at from customer_notification_preferences where customer_id=? order by channel",customerId(username));
    }

    @Transactional
    public Map<String,Object> saveConsent(String username, NotificationConsentRequest req) {
        long customer=customerId(username);
        jdbc.update("""
                insert into customer_notification_preferences(customer_id,channel,consent,policy_version,updated_at) values (?,?,?,'1',current_timestamp)
                on conflict(customer_id,channel) do update set consent=excluded.consent,policy_version=excluded.policy_version,updated_at=current_timestamp
                """,customer,req.channel(),req.consent());
        jdbc.update("insert into customer_notification_consent_history(customer_id,channel,consent,source,policy_version,changed_by) values (?,?,?,?,?,?)",
                customer,req.channel(),req.consent(),"CUSTOMER_ACCOUNT","1",username);
        return jdbc.queryForMap("select channel,consent,policy_version,updated_at from customer_notification_preferences where customer_id=? and channel=?",customer,req.channel());
    }

    public List<Map<String,Object>> history(Long customerId) {
        if(customerId==null) return jdbc.queryForList("select h.*,c.full_name as customer_name,c.phone from customer_notification_consent_history h join customers c on c.id=h.customer_id order by changed_at desc,id desc limit 500");
        return jdbc.queryForList("select h.*,c.full_name as customer_name,c.phone from customer_notification_consent_history h join customers c on c.id=h.customer_id where h.customer_id=? order by changed_at desc,id desc",customerId);
    }
}
