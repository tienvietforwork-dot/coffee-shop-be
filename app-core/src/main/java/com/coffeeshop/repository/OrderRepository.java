package com.coffeeshop.repository;

import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.enums.OrderChannel;
import com.coffeeshop.entity.enums.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByOrderCode(String orderCode);

    Optional<Order> findFirstBySubscriptionIdOrderByIdDesc(Long subscriptionId);

    long countBySubscriptionId(Long subscriptionId);

    /** lịch hẹn: đơn mang đi / giao còn đang xử lý có giờ hẹn trong [from, to), hoặc không hẹn giờ (làm ngay) */
    @Query("""
            select o from Order o
            where o.orderType in (com.coffeeshop.entity.enums.OrderType.DELIVERY, com.coffeeshop.entity.enums.OrderType.TAKE_AWAY)
              and o.status in :active
              and ((o.pickupTime >= :from and o.pickupTime < :to) or o.pickupTime is null)
            order by o.id""")
    List<Order> findSchedule(java.util.Collection<OrderStatus> active, LocalDateTime from, LocalDateTime to);

    List<Order> findByCustomerIdOrderByOrderedAtDesc(Long customerId);

    @Query("""
            select o from Order o
            where (:status is null or o.status = :status)
              and (:channel is null or o.channel = :channel)
              and ((o.orderedAt >= :from and o.orderedAt < :to) or (o.pickupTime >= :from and o.pickupTime < :to))
            order by o.orderedAt desc
            """)
    List<Order> search(OrderStatus status, OrderChannel channel, LocalDateTime from, LocalDateTime to);

    long countByOrderedAtBetween(LocalDateTime from, LocalDateTime to);

    long countByStatusIn(List<OrderStatus> statuses);

    /** số đơn khách đã bùng */
    long countByCustomerIdAndStatus(Long customerId, OrderStatus status);

    /**
     * Đơn đang mở của bàn ({@code tableId} null = mọi bàn): còn đang xử lý, hoặc đã phục vụ xong nhưng chưa thu tiền
     * (khách ngồi bàn trả sau). Bàn trống lại khi không còn đơn nào như vậy.
     */
    @Query("""
            select o from Order o
            where o.table is not null and (:tableId is null or o.table.id = :tableId)
              and (o.status in :active
                   or (o.status = com.coffeeshop.entity.enums.OrderStatus.COMPLETED
                       and exists (select 1 from Payment p where p.order = o
                                   and p.status = com.coffeeshop.entity.enums.PaymentStatus.PENDING)))
            order by o.orderedAt""")
    List<Order> findOpenAtTables(Long tableId, java.util.Collection<OrderStatus> active);

    /** job cuối ngày: đơn còn mở đặt trước {@code before}, trừ đơn hẹn nhận / giao từ {@code before} trở đi */
    @Query("""
            select o.id from Order o
            where o.orderedAt < :before and (o.pickupTime is null or o.pickupTime < :before)
              and (o.status in :active
                   or (o.table is not null and o.status = com.coffeeshop.entity.enums.OrderStatus.COMPLETED
                       and exists (select 1 from Payment p where p.order = o
                                   and p.status = com.coffeeshop.entity.enums.PaymentStatus.PENDING)))
            order by o.id""")
    List<Long> findOpenBefore(LocalDateTime before, java.util.Collection<OrderStatus> active);

    @Query("""
            select coalesce(sum(p.amount - p.refundAmount), 0) from Payment p join p.order o
            where o.status in (com.coffeeshop.entity.enums.OrderStatus.COMPLETED, com.coffeeshop.entity.enums.OrderStatus.NO_SHOW)
              and p.status in (com.coffeeshop.entity.enums.PaymentStatus.PAID, com.coffeeshop.entity.enums.PaymentStatus.REFUNDED)
              and ((o.orderedAt >= :from and o.orderedAt < :to) or (o.pickupTime >= :from and o.pickupTime < :to))
            """)
    BigDecimal revenueBetween(LocalDateTime from, LocalDateTime to);

    /** [tableId, số đơn, doanh thu thực thu (đã thu − đã hoàn, đơn hoàn tất / khách bùng)] của các đơn tại bàn đặt trong khoảng */
    @Query("""
            select o.table.id, count(distinct o),
                   coalesce(sum(case when o.status in (com.coffeeshop.entity.enums.OrderStatus.COMPLETED, com.coffeeshop.entity.enums.OrderStatus.NO_SHOW)
                                      and p.status in (com.coffeeshop.entity.enums.PaymentStatus.PAID, com.coffeeshop.entity.enums.PaymentStatus.REFUNDED)
                                 then p.amount - p.refundAmount end), 0)
            from Order o left join o.payments p
            where o.table is not null and o.orderedAt >= :from and o.orderedAt < :to
            group by o.table.id""")
    List<Object[]> tableStatsBetween(LocalDateTime from, LocalDateTime to);

    /**
     * [orderId, tableId, orderedAt, status, thực thu (đã thu − đã hoàn), lúc thu tiền muộn nhất] của đơn tại bàn (không tính hủy / từ chối)
     * đặt trong khoảng — cho thống kê lượt khách. Chỉ lấy cột cần (không nạp entity) để nhanh với nhiều đơn.
     */
    @Query("""
            select o.id, o.table.id, o.orderedAt, o.status,
                   (select coalesce(sum(p2.amount - p2.refundAmount), 0) from Payment p2 where p2.order = o
                     and p2.status in (com.coffeeshop.entity.enums.PaymentStatus.PAID, com.coffeeshop.entity.enums.PaymentStatus.REFUNDED)),
                   (select max(p.paidAt) from Payment p where p.order = o and p.status = com.coffeeshop.entity.enums.PaymentStatus.PAID)
            from Order o
            where o.table is not null and o.orderedAt >= :from and o.orderedAt < :to
              and o.status not in (com.coffeeshop.entity.enums.OrderStatus.CANCELLED, com.coffeeshop.entity.enums.OrderStatus.REJECTED)
            order by o.orderedAt""")
    List<Object[]> tableOrderRowsBetween(LocalDateTime from, LocalDateTime to);

    /** [staffId, số đơn] nhân viên đã xử lý trong khoảng — cho màn Nhân viên */
    @Query("""
            select o.staff.id, count(o) from Order o
            where o.staff is not null and o.orderedAt >= :from and o.orderedAt < :to
            group by o.staff.id""")
    List<Object[]> countByStaffBetween(LocalDateTime from, LocalDateTime to);
}
