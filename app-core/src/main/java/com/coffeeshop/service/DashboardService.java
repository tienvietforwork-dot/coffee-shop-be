package com.coffeeshop.service;

import com.coffeeshop.dto.response.DashboardResponse;
import com.coffeeshop.dto.response.DashboardResponse.*;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.ShiftAssignment;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.repository.OrderItemRepository;
import com.coffeeshop.repository.OrderRepository;
import com.coffeeshop.repository.ShiftAssignmentRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Operational overview for the admin home page (detailed analytics live in app-stats). */
@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final List<OrderStatus> ACTIVE = List.of(OrderStatus.PENDING, OrderStatus.CONFIRMED,
            OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.DELIVERING);
    /** đơn chưa pha xong quá chừng này phút thì báo chờ lâu */
    private static final long LATE_MINUTES = 15;

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ShiftAssignmentRepository assignmentRepository;
    private final CashShiftService cashShiftService;
    private final MaterialBatchService materialBatchService;
    private final EntityManager em;

    @Transactional(readOnly = true)
    public DashboardResponse summary() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime today = LocalDate.now().atStartOfDay();
        LocalDateTime tomorrow = today.plusDays(1);
        LocalDateTime yesterday = today.minusDays(1);

        Kpi kToday = kpi(today, tomorrow);
        Kpi kYesterday = kpi(yesterday, today);
        List<TopCoffee> week = top(today.minusDays(6), tomorrow);
        Map<String, Long> active = new LinkedHashMap<>();
        ACTIVE.forEach(s -> active.put(s.name(), 0L));
        for (Object[] r : em.createQuery("select o.status, count(o) from Order o where o.status in :s group by o.status", Object[].class)
                .setParameter("s", ACTIVE).getResultList()) {
            active.put(((OrderStatus) r[0]).name(), (Long) r[1]);
        }

        return new DashboardResponse(
                kToday.orders(), kToday.revenue(), active.values().stream().mapToLong(Long::longValue).sum(), week,
                kToday, kYesterday, channels(today, tomorrow), active, hours(yesterday, today, tomorrow),
                lateOrders(now), tables(), delivery(today, tomorrow), cashShiftService.current(), staffing(now),
                alerts(today), top(today, tomorrow), now);
    }

    private Kpi kpi(LocalDateTime from, LocalDateTime to) {
        Object[] r = em.createQuery("""
                        select count(o),
                               sum(case when o.status = com.coffeeshop.entity.enums.OrderStatus.COMPLETED then 1 else 0 end),
                               sum(case when o.status in (com.coffeeshop.entity.enums.OrderStatus.CANCELLED,
                                                         com.coffeeshop.entity.enums.OrderStatus.REJECTED) then 1 else 0 end),
                               0
                        from Order o where o.orderedAt >= :from and o.orderedAt < :to""", Object[].class)
                .setParameter("from", from).setParameter("to", to).getSingleResult();
        long orders = num(r[0]), completed = num(r[1]), cancelled = num(r[2]);
        // doanh thu thực thu: đơn hoàn tất / khách bùng, tiền đã thu trừ phần đã hoàn (không tính khoản không thu được)
        BigDecimal revenue = new BigDecimal(String.valueOf(em.createQuery("""
                        select coalesce(sum(p.amount - p.refundAmount), 0)
                        from Payment p join p.order o
                        where o.status in (com.coffeeshop.entity.enums.OrderStatus.COMPLETED, com.coffeeshop.entity.enums.OrderStatus.NO_SHOW)
                          and p.status in (com.coffeeshop.entity.enums.PaymentStatus.PAID, com.coffeeshop.entity.enums.PaymentStatus.REFUNDED)
                          and o.orderedAt >= :from and o.orderedAt < :to""", Object.class)
                .setParameter("from", from).setParameter("to", to).getSingleResult()));
        return new Kpi(orders, completed, cancelled, revenue,
                completed == 0 ? BigDecimal.ZERO : revenue.divide(BigDecimal.valueOf(completed), 0, RoundingMode.HALF_UP));
    }

    private List<ChannelStat> channels(LocalDateTime from, LocalDateTime to) {
        return em.createQuery("""
                        select o.channel, count(o)
                        from Order o where o.orderedAt >= :from and o.orderedAt < :to group by o.channel""", Object[].class)
                .setParameter("from", from).setParameter("to", to).getResultList().stream()
                .map(r -> new ChannelStat(String.valueOf(r[0]), num(r[1]), revenueByChannel(from, to).getOrDefault(String.valueOf(r[0]), BigDecimal.ZERO)))
                .toList();
    }

    /** doanh thu thực thu theo kênh (xem {@link #kpi}) */
    private Map<String, BigDecimal> revenueByChannel(LocalDateTime from, LocalDateTime to) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (Object[] r : em.createQuery("""
                        select o.channel, coalesce(sum(p.amount - p.refundAmount), 0)
                        from Payment p join p.order o
                        where o.status in (com.coffeeshop.entity.enums.OrderStatus.COMPLETED, com.coffeeshop.entity.enums.OrderStatus.NO_SHOW)
                          and p.status in (com.coffeeshop.entity.enums.PaymentStatus.PAID, com.coffeeshop.entity.enums.PaymentStatus.REFUNDED)
                          and o.orderedAt >= :from and o.orderedAt < :to
                        group by o.channel""", Object[].class)
                .setParameter("from", from).setParameter("to", to).getResultList()) {
            out.put(String.valueOf(r[0]), new BigDecimal(String.valueOf(r[1])));
        }
        return out;
    }

    /** số đơn theo giờ: hôm nay và hôm qua */
    private List<HourStat> hours(LocalDateTime yesterday, LocalDateTime today, LocalDateTime tomorrow) {
        long[] t = new long[24], y = new long[24];
        for (LocalDateTime at : em.createQuery("select o.orderedAt from Order o where o.orderedAt >= :from and o.orderedAt < :to", LocalDateTime.class)
                .setParameter("from", yesterday).setParameter("to", tomorrow).getResultList()) {
            (at.isBefore(today) ? y : t)[at.getHour()]++;
        }
        List<HourStat> out = new ArrayList<>();
        for (int h = 6; h <= 23; h++) out.add(new HourStat(h, t[h], y[h]));
        return out;
    }

    private List<LateOrder> lateOrders(LocalDateTime now) {
        List<Order> late = em.createQuery("""
                        select o from Order o left join fetch o.table
                        where o.status in (com.coffeeshop.entity.enums.OrderStatus.PENDING, com.coffeeshop.entity.enums.OrderStatus.CONFIRMED,
                                           com.coffeeshop.entity.enums.OrderStatus.PREPARING)
                          and o.pickupTime is null and o.orderedAt < :before
                        order by o.orderedAt""", Order.class)
                .setParameter("before", now.minusMinutes(LATE_MINUTES)).setMaxResults(8).getResultList();
        return late.stream().map(o -> new LateOrder(o.getId(), o.getOrderCode(), o.getStatus().name(), o.getChannel().name(),
                o.getTable() == null ? null : o.getTable().getTableNo(), Duration.between(o.getOrderedAt(), now).toMinutes())).toList();
    }

    private Tables tables() {
        long total = em.createQuery("select count(t) from DiningTable t where t.status <> com.coffeeshop.entity.enums.TableStatus.INACTIVE", Long.class)
                .getSingleResult();
        long occupied = orderRepository.findOpenAtTables(null, ACTIVE).stream().map(o -> o.getTable().getId()).distinct().count();
        return new Tables(total, occupied);
    }

    private Delivery delivery(LocalDateTime today, LocalDateTime tomorrow) {
        Map<String, Long> by = new HashMap<>();
        for (Object[] r : em.createQuery("select s.status, count(s) from Shipment s join s.order o where o.status in :s group by s.status", Object[].class)
                .setParameter("s", ACTIVE).getResultList()) {
            by.put(String.valueOf(r[0]), (Long) r[1]);
        }
        long done = em.createQuery("""
                        select count(o) from Order o where o.orderType = com.coffeeshop.entity.enums.OrderType.DELIVERY
                          and o.status = com.coffeeshop.entity.enums.OrderStatus.COMPLETED and o.orderedAt >= :from and o.orderedAt < :to""", Long.class)
                .setParameter("from", today).setParameter("to", tomorrow).getSingleResult();
        long delivering = by.getOrDefault("DELIVERING", 0L);
        long waiting = by.values().stream().mapToLong(Long::longValue).sum() - delivering;
        return new Delivery(waiting, delivering, done);
    }

    private Staffing staffing(LocalDateTime now) {
        List<ShiftAssignment> list = assignmentRepository.findBetween(LocalDate.now(), LocalDate.now(), null);
        long scheduled = list.stream().filter(a -> a.getLeaveType() == null).count();
        List<ShiftAssignment> working = list.stream().filter(a -> "WORKING".equals(a.state(now))).toList();
        return new Staffing(scheduled, working.size(), list.stream().filter(a -> a.lateMinutes() > 0).count(),
                list.stream().filter(a -> "ABSENT".equals(a.state(now))).count(),
                working.stream().map(a -> a.getStaff().getFullName()).distinct().toList());
    }

    private Alerts alerts(LocalDateTime today) {
        List<String> soldOut = em.createQuery("select c.name from Coffee c where c.status = com.coffeeshop.entity.enums.CoffeeStatus.SOLD_OUT order by c.name", String.class)
                .getResultList();
        long incidents = em.createQuery("select count(i) from Incident i where i.resolvedAt is null", Long.class).getSingleResult();
        long refunds = em.createQuery("select count(p) from Payment p where p.status = com.coffeeshop.entity.enums.PaymentStatus.REFUND_PENDING", Long.class)
                .getSingleResult();
        long notifications = em.createQuery("select count(m) from NotificationMessage m where m.status = 'FAILED' and m.createdAt >= :from", Long.class)
                .setParameter("from", today).getSingleResult();
        long invoices = em.createQuery("select count(i) from Invoice i where i.status = 'FAILED'", Long.class).getSingleResult();
        var batches = materialBatchService.expiring();
        long expired = batches.stream().filter(b -> "EXPIRED".equals(b.expiryStatus())).count();
        return new Alerts(soldOut, incidents, refunds, notifications, invoices, batches.size() - expired, expired);
    }

    private List<TopCoffee> top(LocalDateTime from, LocalDateTime to) {
        return orderItemRepository.topCoffees(from, to).stream().limit(5)
                .map(r -> new TopCoffee((Long) r[0], (String) r[1], ((Number) r[2]).longValue())).toList();
    }

    private static long num(Object v) {
        return v == null ? 0 : ((Number) v).longValue();
    }
}
