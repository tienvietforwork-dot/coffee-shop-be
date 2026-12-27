package com.coffeeshop.stats.service;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import com.coffeeshop.stats.util.ShopTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class MerchandisingAnalyticsService {
    private final NamedParameterJdbcTemplate jdbc;

    private MapSqlParameterSource period(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || from.isBefore(LocalDate.of(2000,1,1))
                || to.isAfter(ShopTime.today()) || from.plusYears(3).isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ (tối đa 3 năm)");
        }
        return new MapSqlParameterSource().addValue("from", from.atStartOfDay())
                .addValue("to", to.plusDays(1).atStartOfDay());
    }
    private List<Map<String,Object>> query(String sql, MapSqlParameterSource params) {
        return jdbc.queryForList(RevenueSql.expand(sql), params);
    }
    public Map<String,Object> report(LocalDate from, LocalDate to) {
        var p=period(from,to);
        // Sales are actual completed orders, not attributable to a placement impression.
        var products=query("""
            SELECT c.id AS coffee_id, c.name AS coffee_name,
                   COALESCE(SUM(CASE WHEN o.id IS NOT NULL THEN oi.quantity ELSE 0 END),0)::bigint AS units_sold,
                   COALESCE(SUM(CASE WHEN o.id IS NOT NULL THEN oi.line_total ELSE 0 END),0) AS line_revenue,
                   COUNT(DISTINCT o.id)::bigint AS completed_orders
            FROM coffees c
            LEFT JOIN order_items oi ON oi.coffee_id=c.id AND oi.del_flag=false
            LEFT JOIN orders o ON o.id=oi.order_id AND o.status='COMPLETED'
                AND o.del_flag=false AND o.ordered_at>=:from AND o.ordered_at<:to
            WHERE c.del_flag=false
            GROUP BY c.id,c.name ORDER BY units_sold DESC, c.id LIMIT 300
            """,p);
        var bundles=query("""
            SELECT b.id AS bundle_id, b.name AS bundle_name,
                   COALESCE(SUM(CASE WHEN o.id IS NOT NULL THEN s.quantity ELSE 0 END),0)::bigint AS units_sold,
                   COALESCE(SUM(CASE WHEN o.id IS NOT NULL THEN s.quantity*s.unit_price+s.optional_total ELSE 0 END),0) AS revenue
            FROM product_bundles b LEFT JOIN order_bundle_sales s ON s.bundle_id=b.id
            LEFT JOIN orders o ON o.id=s.order_id AND o.status='COMPLETED' AND o.del_flag=false
              AND o.ordered_at>=:from AND o.ordered_at<:to
            WHERE b.del_flag=false
            GROUP BY b.id,b.name ORDER BY units_sold DESC, b.id LIMIT 200
            """,p);
        var cross=query("""
            SELECT r.id AS rule_id, r.name AS rule_name,
              COUNT(e.id) FILTER (WHERE e.event_type='IMPRESSION')::bigint AS impressions,
              COUNT(e.id) FILTER (WHERE e.event_type='CLICK')::bigint AS clicks
            FROM cross_sell_rules r LEFT JOIN cross_sell_events e ON e.rule_id=r.id
              AND e.created_at>=:from AND e.created_at<:to
            GROUP BY r.id,r.name ORDER BY impressions DESC,r.id
            """,p);
        var upsell=query("""
            SELECT r.id AS rule_id, r.name AS rule_name,
              COUNT(e.id) FILTER (WHERE e.event_type='IMPRESSION')::bigint AS impressions,
              COUNT(e.id) FILTER (WHERE e.event_type='ACCEPT')::bigint AS accepts
            FROM upsell_rules r LEFT JOIN upsell_events e ON e.rule_id=r.id
              AND e.created_at>=:from AND e.created_at<:to
            GROUP BY r.id,r.name ORDER BY impressions DESC,r.id
            """,p);
        var recommendations=query("""
            SELECT r.id AS rule_id, r.name AS rule_name,
              COUNT(e.id) FILTER (WHERE e.event_type='IMPRESSION')::bigint AS impressions,
              COUNT(e.id) FILTER (WHERE e.event_type='CLICK')::bigint AS clicks,
              COUNT(e.id) FILTER (WHERE e.event_type='ADD_TO_CART')::bigint AS add_to_cart
            FROM recommendation_rules r LEFT JOIN recommendation_events e ON e.rule_id=r.id
              AND e.created_at>=:from AND e.created_at<:to
            GROUP BY r.id,r.name ORDER BY impressions DESC,r.id
            """,p);
        var placementEvents=query("""
            SELECT p.section,
              COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='IMPRESSION')::bigint AS impressions,
              COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='CLICK')::bigint AS clicks
            FROM product_placement_rules p LEFT JOIN product_placement_events e ON e.placement_id=p.id
              AND e.created_at>=:from AND e.created_at<:to
            WHERE p.del_flag=false GROUP BY p.section ORDER BY p.section
            """,p);
        var placementSales=query("""
            SELECT p.section, COUNT(DISTINCT o.id)::bigint AS attributed_orders,
              COALESCE(SUM(oi.quantity),0)::bigint AS attributed_units,
              COALESCE(SUM(oi.line_total),0) AS attributed_revenue
            FROM product_placement_order_attributions a
            JOIN product_placement_rules p ON p.id=a.placement_id
            JOIN orders o ON o.id=a.order_id AND o.status='COMPLETED' AND o.del_flag=false
              AND o.ordered_at>=:from AND o.ordered_at<:to
            JOIN order_items oi ON oi.id=a.order_item_id AND oi.del_flag=false
            GROUP BY p.section ORDER BY p.section
            """,p);
        Map<String,Map<String,Object>> placementSummary=new LinkedHashMap<>();
        for(var row:placementEvents){String key=String.valueOf(row.get("section"));placementSummary.put(key,new LinkedHashMap<>(row));}
        for(var row:placementSales){String key=String.valueOf(row.get("section"));Map<String,Object> summary=placementSummary.computeIfAbsent(key,k->{Map<String,Object> x=new LinkedHashMap<>();x.put("section",k);x.put("impressions",0L);x.put("clicks",0L);return x;});summary.putAll(row);}
        var recommendationPurchases=query("""
            SELECT a.rule_id,
              COUNT(DISTINCT o.id)::bigint AS attributed_orders,
              COALESCE(SUM(oi.quantity),0)::bigint AS attributed_units,
              COALESCE(SUM(oi.line_total),0) AS attributed_revenue,
              COUNT(DISTINCT a.impression_id)::bigint AS converted_impressions
            FROM recommendation_order_attributions a
            JOIN orders o ON o.id=a.order_id AND o.status='COMPLETED' AND o.del_flag=false
              AND o.ordered_at>=:from AND o.ordered_at<:to
            JOIN order_items oi ON oi.id=a.order_item_id AND oi.del_flag=false
            JOIN recommendation_events ie ON ie.rule_id=a.rule_id AND ie.coffee_id=a.coffee_id
              AND ie.impression_id=a.impression_id AND ie.event_type='IMPRESSION'
              AND ie.created_at>=:from AND ie.created_at<:to
            GROUP BY a.rule_id
            """,p);
        Map<Long,Map<String,Object>> purchaseByRule=new HashMap<>();
        for (var row:recommendationPurchases) purchaseByRule.put(((Number)row.get("rule_id")).longValue(),row);
        for (var row:recommendations) {
            long ruleId=((Number)row.get("rule_id")).longValue();
            long impressions=((Number)row.get("impressions")).longValue();
            Map<String,Object> purchase=purchaseByRule.getOrDefault(ruleId,Map.of());
            long converted=purchase.isEmpty()?0:((Number)purchase.get("converted_impressions")).longValue();
            row.put("attributed_orders",purchase.getOrDefault("attributed_orders",0L));
            row.put("attributed_units",purchase.getOrDefault("attributed_units",0L));
            row.put("attributed_revenue",purchase.getOrDefault("attributed_revenue",java.math.BigDecimal.ZERO));
            row.put("converted_impressions",converted);
            row.put("conversion_rate",impressions==0?0d:(double)converted/impressions);
        }
        var orders=query("""
            SELECT COUNT(*) FILTER (WHERE o.status='COMPLETED')::bigint AS orders, COALESCE(SUM(net_paid(o)),0) AS revenue,
              COALESCE(ROUND(AVG(net_paid(o)) FILTER (WHERE o.status='COMPLETED')),0) AS aov
            FROM orders o WHERE o.status IN ('COMPLETED','NO_SHOW') AND o.del_flag=false
              AND o.ordered_at>=:from AND o.ordered_at<:to
            """,p);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("from",from.toString()); result.put("to",to.toString());
        result.put("orders",orders.get(0)); result.put("products",products); result.put("bundles",bundles);
        result.put("crossSell",cross); result.put("upsell",upsell); result.put("recommendations",recommendations);
        result.put("placementSections",new ArrayList<>(placementSummary.values()));
        result.put("tracking",Map.of(
                "productImpressionsAvailable",true,"productClicksAvailable",true,
                "orderAttributionAvailable",true,"averageOrderValueComparisonAvailable",false));
        result.put("note","Doanh thu món, combo và AOV từ đơn COMPLETED; lượt recommendation được nối với dòng món trong đơn. Tỷ lệ chuyển đổi tính theo impressionId có đơn hoàn tất / lượt hiển thị trong khoảng đã chọn.");
        return result;
    }
}
