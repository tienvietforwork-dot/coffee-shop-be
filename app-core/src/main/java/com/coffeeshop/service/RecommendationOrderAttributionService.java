package com.coffeeshop.service;

import com.coffeeshop.dto.request.CheckoutRequest;
import com.coffeeshop.entity.Order;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/** Attaches recommendation clicks to the matching coffee order lines at checkout. */
@Service
@RequiredArgsConstructor
public class RecommendationOrderAttributionService {
    private final JdbcTemplate jdbc;

    public void record(Order order, List<CheckoutRequest.RecommendationAttributionRequest> attributions, String visitorId) {
        if (order == null || order.getId() == null || attributions == null || attributions.isEmpty()) return;
        String safeVisitorId = visitorId == null || visitorId.isBlank() ? null : visitorId.trim();
        if (safeVisitorId != null && safeVisitorId.length() > 100) safeVisitorId = safeVisitorId.substring(0, 100);
        for (CheckoutRequest.RecommendationAttributionRequest item : attributions) {
            if (item == null || item.ruleId() == null || item.coffeeId() == null || item.impressionId() == null) continue;
            jdbc.update("""
                    INSERT INTO recommendation_order_attributions
                        (order_id, order_item_id, rule_id, rule_name, coffee_id, impression_id, visitor_id, created_at)
                    SELECT o.id, oi.id, r.id, r.name, oi.coffee_id, ?::uuid, ?, now()
                      FROM orders o
                      JOIN order_items oi ON oi.order_id = o.id AND oi.coffee_id = ? AND oi.del_flag = false
                      JOIN recommendation_rules r ON r.id = ?
                     WHERE o.id = ? AND o.del_flag = false
                       AND EXISTS (
                           SELECT 1 FROM recommendation_events e
                            WHERE e.rule_id = r.id AND e.coffee_id = oi.coffee_id
                              AND e.impression_id = ?::uuid
                              AND e.event_type IN ('IMPRESSION', 'CLICK', 'ADD_TO_CART')
                       )
                    ON CONFLICT (order_item_id, rule_id) DO NOTHING
                    """, item.impressionId(), safeVisitorId, item.coffeeId(), item.ruleId(), order.getId(), item.impressionId());
        }
    }
}
