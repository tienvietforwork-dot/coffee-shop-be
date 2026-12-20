package com.coffeeshop.repository;

import com.coffeeshop.entity.OrderStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {
    @Query("select h from OrderStatusHistory h left join fetch h.staff where h.order.id = :orderId order by h.id")
    List<OrderStatusHistory> findByOrder(Long orderId);

    /** [orderId, lúc chuyển sang COMPLETED] — cho thống kê lượt khách tại bàn */
    @Query("""
            select h.order.id, max(h.createdAt) from OrderStatusHistory h
            where h.order.id in :orderIds and h.toStatus = com.coffeeshop.entity.enums.OrderStatus.COMPLETED
            group by h.order.id""")
    List<Object[]> completedAt(java.util.Collection<Long> orderIds);
}
