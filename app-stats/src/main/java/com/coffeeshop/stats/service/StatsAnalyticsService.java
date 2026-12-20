package com.coffeeshop.stats.service;

import com.coffeeshop.stats.util.ShopTime;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class StatsAnalyticsService {
    private static final List<String> CHANNELS = List.of("COUNTER", "QR", "ONLINE");
    private static final List<String> ORDER_TYPES = List.of("DINE_IN", "TAKE_AWAY", "DELIVERY");
    private static final List<String> GRANULARITIES = List.of("day", "week", "month");

    private final NamedParameterJdbcTemplate jdbc;

    private MapSqlParameterSource period(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)
                || from.isBefore(LocalDate.of(2000, 1, 1))
                || to.isAfter(ShopTime.today())
                || from.plusYears(3).isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ (tối đa 3 năm)");
        }
        return new MapSqlParameterSource()
                .addValue("from", from.atStartOfDay())
                .addValue("to", to.plusDays(1).atStartOfDay());
    }

    private MapSqlParameterSource filters(MapSqlParameterSource params, String channel, String orderType) {
        if (channel != null && !CHANNELS.contains(channel)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kênh đặt hàng không hợp lệ");
        }
        if (orderType != null && !ORDER_TYPES.contains(orderType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loại đơn hàng không hợp lệ");
        }
        if (channel != null) {
            params.addValue("channel", channel);
        }
        if (orderType != null) {
            params.addValue("orderType", orderType);
        }
        return params;
    }

    private String orderFilters(String alias, String channel, String orderType) {
        StringBuilder sql = new StringBuilder();
        if (channel != null) sql.append(" AND ").append(alias).append(".channel = :channel");
        if (orderType != null) sql.append(" AND ").append(alias).append(".order_type = :orderType");
        return sql.toString();
    }

    public Map<String, Object> summary(LocalDate from, LocalDate to, String channel, String orderType) {
        var p = filters(period(from, to), channel, orderType);
        String sql = """
                SELECT
                    COUNT(*) FILTER (WHERE o.status = 'COMPLETED')::bigint AS orders,
                    COALESCE(SUM(net_paid(o)) FILTER (WHERE o.status IN ('COMPLETED', 'NO_SHOW')), 0) AS revenue,
                    COALESCE(SUM(o.discount_amount) FILTER (WHERE o.status = 'COMPLETED'), 0) AS discount,
                    COALESCE(ROUND(AVG(net_paid(o)) FILTER (WHERE o.status = 'COMPLETED')), 0) AS "avgOrderValue",
                    COUNT(DISTINCT o.customer_id) FILTER (WHERE o.status = 'COMPLETED' AND o.customer_id IS NOT NULL)::bigint AS customers,
                    CASE WHEN COUNT(*) = 0 THEN 0
                         ELSE COUNT(*) FILTER (WHERE o.status IN ('CANCELLED', 'REJECTED'))::numeric / COUNT(*)
                    END AS "cancelRate"
                FROM public.orders o
                WHERE o.del_flag = false AND o.ordered_at >= :from AND o.ordered_at < :to
                """ + orderFilters("o", channel, orderType);
        return jdbc.queryForMap(RevenueSql.expand(sql), p);
    }

    public List<Map<String, Object>> revenue(LocalDate from, LocalDate to, String granularity,
                                              String channel, String orderType) {
        var p = filters(period(from, to), channel, orderType);
        String bucket = granularity == null ? "day" : granularity;
        if (!GRANULARITIES.contains(bucket)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kiểu gộp doanh thu không hợp lệ");
        }
        String format = "month".equals(bucket) ? "YYYY-MM" : "YYYY-MM-DD";
        String sql = """
                SELECT to_char(date_trunc(:bucket, o.ordered_at), :format) AS date,
                       COUNT(*) FILTER (WHERE o.status = 'COMPLETED')::bigint AS orders,
                       COALESCE(SUM(net_paid(o)), 0) AS revenue,
                       COALESCE(SUM(o.discount_amount) FILTER (WHERE o.status = 'COMPLETED'), 0) AS discount
                FROM public.orders o
                WHERE o.status IN ('COMPLETED', 'NO_SHOW') AND o.del_flag = false
                  AND o.ordered_at >= :from AND o.ordered_at < :to
                """ + orderFilters("o", channel, orderType) + " GROUP BY 1 ORDER BY 1";
        p.addValue("bucket", bucket).addValue("format", format);
        return jdbc.queryForList(RevenueSql.expand(sql), p);
    }

    public List<Map<String, Object>> topCoffees(LocalDate from, LocalDate to, Long categoryId, int limit,
                                                 String channel, String orderType) {
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số món cần xem phải từ 1 đến 100");
        }
        var p = filters(period(from, to), channel, orderType).addValue("limit", limit);
        String categoryFilter = "";
        if (categoryId != null) {
            categoryFilter = " AND c.category_id = :categoryId";
            p.addValue("categoryId", categoryId);
        }
        String sql = """
                SELECT c.id AS "coffeeId", c.name,
                       COALESCE(SUM(oi.quantity), 0)::bigint AS quantity,
                       COALESCE(SUM(oi.line_total), 0) AS revenue
                FROM public.order_items oi
                JOIN public.orders o ON o.id = oi.order_id
                JOIN public.coffees c ON c.id = oi.coffee_id
                WHERE o.status = 'COMPLETED' AND o.del_flag = false AND oi.del_flag = false
                  AND c.del_flag = false AND o.ordered_at >= :from AND o.ordered_at < :to
                """ + orderFilters("o", channel, orderType) + categoryFilter
                + " GROUP BY c.id, c.name ORDER BY quantity DESC, revenue DESC, c.id LIMIT :limit";
        return jdbc.queryForList(sql, p);
    }

    public List<Map<String, Object>> channels(LocalDate from, LocalDate to, String channel, String orderType) {
        var p = filters(period(from, to), channel, orderType);
        return jdbc.queryForList(RevenueSql.expand("""
                SELECT o.channel AS channel, COUNT(*) FILTER (WHERE o.status = 'COMPLETED')::bigint AS orders,
                       COALESCE(SUM(net_paid(o)), 0) AS revenue
                FROM public.orders o
                WHERE o.status IN ('COMPLETED', 'NO_SHOW') AND o.del_flag = false
                  AND o.ordered_at >= :from AND o.ordered_at < :to
                """ + orderFilters("o", channel, orderType) + " GROUP BY o.channel ORDER BY revenue DESC, o.channel"), p);
    }

    public List<Map<String, Object>> hours(LocalDate from, LocalDate to, String channel, String orderType) {
        var p = filters(period(from, to), channel, orderType);
        return jdbc.queryForList("""
                SELECT EXTRACT(HOUR FROM o.ordered_at)::int AS hour, COUNT(*)::bigint AS orders
                FROM public.orders o
                WHERE o.status = 'COMPLETED' AND o.del_flag = false
                  AND o.ordered_at >= :from AND o.ordered_at < :to
                """ + orderFilters("o", channel, orderType)
                + " GROUP BY 1 ORDER BY 1", p);
    }

    public List<Map<String, Object>> categories() {
        return jdbc.queryForList("""
                SELECT id, name FROM public.categories
                WHERE del_flag = false AND product_type = 'DRINK'
                ORDER BY display_order, id
                """, new MapSqlParameterSource());
    }
}
