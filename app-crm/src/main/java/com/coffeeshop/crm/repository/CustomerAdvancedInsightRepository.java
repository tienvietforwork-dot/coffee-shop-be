package com.coffeeshop.crm.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Repository
public class CustomerAdvancedInsightRepository {
    @PersistenceContext private EntityManager entityManager;

    public List<RfmRow> rfm(LocalDateTime from, LocalDateTime to) {
        Query query = entityManager.createNativeQuery("""
                with customer_metrics as (
                    select c.id, c.full_name, c.phone,
                           current_date - max(o.ordered_at)::date as recency_days,
                           count(o.id) as frequency,
                           coalesce(sum(o.total_amount), 0) as monetary
                    from customers c
                    join orders o on o.customer_id = c.id and o.del_flag = false and o.status = 'COMPLETED'
                      and (cast(:fromDate as timestamp) is null or o.ordered_at >= :fromDate)
                      and (cast(:toDate as timestamp) is null or o.ordered_at < :toDate)
                    where c.del_flag = false
                    group by c.id, c.full_name, c.phone
                ), scored as (
                    select m.*,
                           ntile(5) over (order by recency_days desc) as r_score,
                           ntile(5) over (order by frequency asc) as f_score,
                           ntile(5) over (order by monetary asc) as m_score
                    from customer_metrics m
                )
                select id, full_name, phone, recency_days, frequency, monetary, r_score, f_score, m_score,
                       case when r_score >= 4 and f_score >= 4 and m_score >= 4 then 'Khách hàng giá trị cao'
                            when r_score >= 4 and f_score >= 4 then 'Khách hàng thân thiết'
                            when r_score <= 2 then 'Cần chăm sóc lại'
                            else 'Khách hàng đang phát triển' end
                from scored
                order by r_score desc, f_score desc, m_score desc, monetary desc
                limit 500
                """);
        query.setParameter("fromDate", from);
        query.setParameter("toDate", to);
        List<RfmRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            rows.add(new RfmRow(num(r[0]).longValue(), (String) r[1], (String) r[2], num(r[3]).intValue(),
                    num(r[4]).longValue(), money(r[5]), num(r[6]).intValue(), num(r[7]).intValue(),
                    num(r[8]).intValue(), (String) r[9]));
        }
        return rows;
    }

    public List<PeakDayRow> peakDays(LocalDateTime from, LocalDateTime to) {
        Query query = entityManager.createNativeQuery("""
                select extract(isodow from ordered_at)::int, count(*), count(distinct customer_id), coalesce(sum(total_amount), 0)
                from orders
                where del_flag = false and status = 'COMPLETED'
                  and (cast(:fromDate as timestamp) is null or ordered_at >= :fromDate)
                  and (cast(:toDate as timestamp) is null or ordered_at < :toDate)
                group by extract(isodow from ordered_at)::int
                order by count(*) desc
                """);
        bindRange(query, from, to);
        List<PeakDayRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            rows.add(new PeakDayRow(num(r[0]).intValue(), num(r[1]).longValue(), num(r[2]).longValue(), money(r[3])));
        }
        return rows;
    }

    public List<PeakHourRow> peakHours(LocalDateTime from, LocalDateTime to) {
        Query query = entityManager.createNativeQuery("""
                select extract(hour from ordered_at)::int, count(*), count(distinct customer_id), coalesce(sum(total_amount), 0)
                from orders
                where del_flag = false and status = 'COMPLETED'
                  and (cast(:fromDate as timestamp) is null or ordered_at >= :fromDate)
                  and (cast(:toDate as timestamp) is null or ordered_at < :toDate)
                group by extract(hour from ordered_at)::int
                order by count(*) desc
                """);
        bindRange(query, from, to);
        List<PeakHourRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            rows.add(new PeakHourRow(num(r[0]).intValue(), num(r[1]).longValue(), num(r[2]).longValue(), money(r[3])));
        }
        return rows;
    }

    public List<CohortRow> repurchaseCohorts(LocalDate fromMonth, LocalDate toMonth, int months) {
        Query query = entityManager.createNativeQuery("""
                with successful_orders as (
                    select o.customer_id, o.ordered_at
                    from orders o join customers c on c.id = o.customer_id and c.del_flag = false
                    where o.del_flag = false and o.status = 'COMPLETED'
                ), first_purchase as (
                    select customer_id, date_trunc('month', min(ordered_at)) as cohort_month
                    from successful_orders group by customer_id
                ), monthly_purchases as (
                    select distinct customer_id, date_trunc('month', ordered_at) as purchase_month
                    from successful_orders
                ), cohorts as (
                    select cohort_month, count(*) as cohort_size
                    from first_purchase
                    where cohort_month >= cast(:fromMonth as date)
                      and cohort_month < cast(:toMonth as date) + interval '1 month'
                    group by cohort_month
                ), cohort_grid as (
                    select c.cohort_month, c.cohort_size, offsets.month_number
                    from cohorts c
                    cross join generate_series(0, cast(:months as integer) - 1) as offsets(month_number)
                )
                select grid.cohort_month, grid.month_number, grid.cohort_size,
                       count(distinct mp.customer_id)
                from cohort_grid grid
                left join first_purchase fp on fp.cohort_month = grid.cohort_month
                left join monthly_purchases mp on mp.customer_id = fp.customer_id
                    and mp.purchase_month = grid.cohort_month + (grid.month_number * interval '1 month')
                where grid.cohort_month + (grid.month_number * interval '1 month') < date_trunc('month', current_date) + interval '1 month'
                group by grid.cohort_month, grid.month_number, grid.cohort_size
                order by grid.cohort_month, grid.month_number
                """);
        query.setParameter("fromMonth", fromMonth);
        query.setParameter("toMonth", toMonth);
        query.setParameter("months", months);
        List<CohortRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            long cohortSize = num(r[2]).longValue();
            long retained = num(r[3]).longValue();
            BigDecimal rate = cohortSize == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(retained * 100.0 / cohortSize);
            rows.add(new CohortRow(((java.sql.Timestamp) r[0]).toLocalDateTime().toLocalDate(), num(r[1]).intValue(),
                    cohortSize, retained, rate.setScale(1, java.math.RoundingMode.HALF_UP)));
        }
        return rows;
    }

    public List<StaffCareRow> staffCare(LocalDateTime from, LocalDateTime to) {
        Query query = entityManager.createNativeQuery("""
                select s.id, s.full_name, s."position",
                       count(i.id), count(i.id) filter (where i.status = 'CLOSED'),
                       count(i.id) filter (where i.status <> 'CLOSED'),
                       count(i.id) filter (where i.status <> 'CLOSED' and i.remind_at < current_timestamp),
                       count(distinct i.customer_id)
                from staff s
                left join interactions i on i.staff_id = s.id and i.del_flag = false
                  and (cast(:fromDate as timestamp) is null or i.occurred_at >= :fromDate)
                  and (cast(:toDate as timestamp) is null or i.occurred_at < :toDate)
                where s.del_flag = false
                group by s.id, s.full_name, s."position"
                order by count(i.id) desc, s.full_name
                """);
        bindRange(query, from, to);
        List<StaffCareRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            rows.add(new StaffCareRow(num(r[0]).longValue(), (String) r[1], (String) r[2], num(r[3]).longValue(),
                    num(r[4]).longValue(), num(r[5]).longValue(), num(r[6]).longValue(), num(r[7]).longValue()));
        }
        return rows;
    }

    public List<ClvRow> clv(int limit) {
        Query query = entityManager.createNativeQuery("""
                with customer_spend as (
                    select c.id, c.full_name, c.phone, c.registered_at,
                           coalesce(sum(o.total_amount), 0) as total_spend,
                           count(o.id) as total_orders,
                           greatest(1, ceil((current_date - c.registered_at::date)::numeric / 30))::int as tenure_months
                    from customers c
                    left join orders o on o.customer_id = c.id and o.del_flag = false and o.status = 'COMPLETED'
                    where c.del_flag = false
                    group by c.id, c.full_name, c.phone, c.registered_at
                )
                select id, full_name, phone, total_spend, total_orders, tenure_months,
                       total_spend / tenure_months as average_monthly_spend,
                       (total_spend / tenure_months) * 12 as projected_next_12_months
                from customer_spend
                where total_orders > 0
                order by projected_next_12_months desc
                limit :rowLimit
                """);
        query.setParameter("rowLimit", limit);
        List<ClvRow> rows = new ArrayList<>();
        for (Object item : query.getResultList()) {
            Object[] r = (Object[]) item;
            rows.add(new ClvRow(num(r[0]).longValue(), (String) r[1], (String) r[2], money(r[3]),
                    num(r[4]).longValue(), num(r[5]).intValue(), money(r[6]), money(r[7])));
        }
        return rows;
    }

    private static void bindRange(Query query, LocalDateTime from, LocalDateTime to) {
        query.setParameter("fromDate", from);
        query.setParameter("toDate", to);
    }

    private static Number num(Object value) { return value instanceof Number n ? n : 0; }
    private static BigDecimal money(Object value) { return value instanceof BigDecimal b ? b : BigDecimal.ZERO; }

    public record RfmRow(Long customerId, String fullName, String phone, int recencyDays, long frequency,
                         BigDecimal monetary, int rScore, int fScore, int mScore, String segment) { }
    public record PeakDayRow(int dayOfWeek, long orders, long customers, BigDecimal revenue) { }
    public record PeakHourRow(int hour, long orders, long customers, BigDecimal revenue) { }
    public record CohortRow(LocalDate cohortMonth, int monthNumber, long cohortSize, long returningCustomers,
                            BigDecimal retentionPercent) { }
    public record StaffCareRow(Long staffId, String staffName, String position, long assignedInteractions,
                               long completedInteractions, long openInteractions, long overdueInteractions,
                               long customersTouched) { }
    public record ClvRow(Long customerId, String fullName, String phone, BigDecimal totalSpend, long totalOrders,
                         int tenureMonths, BigDecimal averageMonthlySpend, BigDecimal projectedNext12Months) { }
}
