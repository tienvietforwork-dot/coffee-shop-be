package com.coffeeshop.crm.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CustomerAuditService {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Transactional
    public void record(Long customerId, String action, String source, Map<String, ?> details) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String actor = authentication == null || authentication.getName() == null ? "system" : authentication.getName();
        try {
            jdbcTemplate.update("""
                    insert into crm_customer_audit_logs(customer_id, actor, action, source, details)
                    values (?, ?, ?, ?, cast(? as jsonb))
                    """, customerId, actor, action, source, objectMapper.writeValueAsString(details == null ? Map.of() : details));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được nhật ký CRM", e);
        }
    }

    @Transactional
    public void recordMany(List<Long> customerIds, String action, String source, Map<String, ?> details) {
        if (customerIds == null) return;
        for (Long id : customerIds.stream().distinct().toList()) record(id, action, source, details);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> forCustomer(Long customerId) {
        return jdbcTemplate.queryForList("""
                select id, actor, action, source, details, created_at as \"createdAt\"
                from crm_customer_audit_logs where customer_id = ? order by created_at desc, id desc limit 500
                """, customerId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recent(int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 500));
        return jdbcTemplate.queryForList("""
                select id, customer_id as customerId, actor, action, source, details::text as details,
                       created_at as createdAt
                from crm_customer_audit_logs order by created_at desc, id desc limit ?
                """, limit);
    }
}
