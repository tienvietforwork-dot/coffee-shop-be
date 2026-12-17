package com.coffeeshop.stats.service;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProductPlacementTrackingService {
    private final JdbcTemplate jdbc;
    public record Event(Long placementId, Long coffeeId, String impressionId, String eventType) {}

    @Transactional
    public void record(Event event) {
        if (event == null || event.placementId() == null || event.coffeeId() == null
                || event.eventType() == null || !List.of("IMPRESSION", "CLICK").contains(event.eventType())) throw bad("Sự kiện trưng bày không hợp lệ");
        UUID impression;
        try { impression = UUID.fromString(event.impressionId()); }
        catch (Exception error) { throw bad("Mã lượt hiển thị không hợp lệ"); }
        Integer eligible = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product_placement_rules p
                JOIN coffees c ON c.id=p.coffee_id
                WHERE p.id=? AND p.coffee_id=? AND p.del_flag=false AND p.active=true AND p.publication_status='PUBLISHED'
                  AND p.excluded=false
                  AND (p.starts_at IS NULL OR p.starts_at<=now()) AND (p.ends_at IS NULL OR p.ends_at>now())
                  AND c.del_flag=false AND c.status='AVAILABLE' AND c.auto_sold_out=false
                """, Integer.class, event.placementId(), event.coffeeId());
        if (eligible == null || eligible == 0) throw bad("Cấu hình trưng bày không còn hiển thị");
        if ("CLICK".equals(event.eventType())) {
            Integer viewed = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM product_placement_events
                     WHERE placement_id=? AND coffee_id=? AND impression_id=? AND event_type='IMPRESSION'
                    """, Integer.class, event.placementId(), event.coffeeId(), impression);
            if (viewed == null || viewed == 0) throw bad("Không tìm thấy lượt hiển thị trưng bày tương ứng");
        }
        jdbc.update("INSERT INTO product_placement_events(placement_id,coffee_id,impression_id,event_type) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                event.placementId(), event.coffeeId(), impression, event.eventType());
    }

    private ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
