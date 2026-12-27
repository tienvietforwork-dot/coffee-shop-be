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
public class StatsDailySnapshotService {
    private static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
    private final NamedParameterJdbcTemplate jdbc;

    public List<Map<String, Object>> list(LocalDate from, LocalDate to) {
        validateRange(from, to);
        return jdbc.queryForList("""
                SELECT report_date AS date, completed_orders AS orders, revenue,
                       average_order_value AS "averageOrderValue", customers,
                       cancelled_orders AS "cancelledOrders", cancel_rate AS "cancelRate",
                       generated_at AS "generatedAt"
                FROM public.stats_daily_snapshots
                WHERE report_date >= :fromDate AND report_date <= :toDate
                ORDER BY report_date DESC
                """, new MapSqlParameterSource().addValue("fromDate", from).addValue("toDate", to));
    }

    /** Rebuild is idempotent: a rerun replaces the snapshot for the same local business date. */
    public Map<String, Object> rebuild(LocalDate date) {
        if (date == null || date.isBefore(MIN_DATE) || date.isAfter(ShopTime.today())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày snapshot không hợp lệ");
        }
        var params = new MapSqlParameterSource()
                .addValue("reportDate", date)
                .addValue("from", date.atStartOfDay())
                .addValue("to", date.plusDays(1).atStartOfDay());
        return jdbc.queryForMap(RevenueSql.expand("""
                INSERT INTO public.stats_daily_snapshots
                    (report_date, completed_orders, revenue, average_order_value,
                     customers, cancelled_orders, cancel_rate, generated_at)
                SELECT :reportDate,
                       COUNT(*) FILTER (WHERE o.status = 'COMPLETED')::bigint,
                       COALESCE(SUM(net_paid(o)) FILTER (WHERE o.status IN ('COMPLETED', 'NO_SHOW')), 0),
                       COALESCE(ROUND(AVG(net_paid(o)) FILTER (WHERE o.status = 'COMPLETED')), 0),
                       COUNT(DISTINCT o.customer_id) FILTER (
                           WHERE o.status = 'COMPLETED' AND o.customer_id IS NOT NULL)::bigint,
                       COUNT(*) FILTER (WHERE o.status IN ('CANCELLED', 'REJECTED'))::bigint,
                       CASE WHEN COUNT(*) = 0 THEN 0
                            ELSE COUNT(*) FILTER (WHERE o.status IN ('CANCELLED', 'REJECTED'))::numeric / COUNT(*)
                       END,
                       :generatedAt
                FROM public.orders o
                WHERE o.del_flag = false AND o.ordered_at >= :from AND o.ordered_at < :to
                ON CONFLICT (report_date) DO UPDATE SET
                    completed_orders = EXCLUDED.completed_orders,
                    revenue = EXCLUDED.revenue,
                    average_order_value = EXCLUDED.average_order_value,
                    customers = EXCLUDED.customers,
                    cancelled_orders = EXCLUDED.cancelled_orders,
                    cancel_rate = EXCLUDED.cancel_rate,
                    generated_at = EXCLUDED.generated_at
                RETURNING report_date AS date, completed_orders AS orders, revenue,
                          average_order_value AS "averageOrderValue", customers,
                          cancelled_orders AS "cancelledOrders", cancel_rate AS "cancelRate",
                          generated_at AS "generatedAt"
                """), params.addValue("generatedAt", ShopTime.now()));
    }

    private void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || from.isBefore(MIN_DATE)
                || to.isAfter(ShopTime.today()) || from.plusYears(3).isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ (tối đa 3 năm)");
        }
    }
}
