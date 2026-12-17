package com.coffeeshop.service;

import com.coffeeshop.dto.request.CheckoutRequest;
import com.coffeeshop.entity.Order;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/** Links a displayed merchandising product to its actual order line for section revenue reporting. */
@Service
@RequiredArgsConstructor
public class ProductPlacementOrderAttributionService {
    private final JdbcTemplate jdbc;

    public void record(Order order, List<CheckoutRequest.ProductPlacementAttributionRequest> attributions) {
        if (order == null || order.getId() == null || attributions == null || attributions.isEmpty()) return;
        for (var item : attributions) {
            if (item == null || item.placementId() == null || item.coffeeId() == null || item.impressionId() == null) continue;
            jdbc.update("""
                    INSERT INTO product_placement_order_attributions(order_id,order_item_id,placement_id,coffee_id,impression_id)
                    SELECT o.id,oi.id,p.id,oi.coffee_id,?::uuid
                      FROM orders o JOIN order_items oi ON oi.order_id=o.id AND oi.coffee_id=? AND oi.del_flag=false
                      JOIN product_placement_rules p ON p.id=? AND p.coffee_id=oi.coffee_id AND p.del_flag=false
                     WHERE o.id=? AND o.del_flag=false
                       AND EXISTS(SELECT 1 FROM product_placement_events e WHERE e.placement_id=p.id
                         AND e.coffee_id=oi.coffee_id AND e.impression_id=?::uuid AND e.event_type IN ('IMPRESSION','CLICK'))
                    ON CONFLICT(order_item_id,placement_id) DO NOTHING
                    """, item.impressionId(), item.coffeeId(), item.placementId(), order.getId(), item.impressionId());
        }
    }
}
