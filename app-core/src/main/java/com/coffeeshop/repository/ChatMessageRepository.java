package com.coffeeshop.repository;

import com.coffeeshop.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findBySessionCodeOrderByIdAsc(String sessionCode);

    long countBySessionCodeAndRoleAndCreatedAtAfter(String sessionCode, String role, LocalDateTime after);

    /** tin trong khoảng ngày — cho danh sách hội thoại / thống kê của quản lý */
    List<ChatMessage> findByCreatedAtBetweenOrderByIdAsc(LocalDateTime from, LocalDateTime to);

    /** dọn hội thoại cũ (xóa mềm) — job đêm */
    @Modifying
    @Query("update ChatMessage m set m.delFlag = true, m.delUser = 'retention' where m.createdAt < :before")
    int softDeleteBefore(LocalDateTime before);

    /** mã giỏ (carts.session_code) đã đặt thành đơn (không hủy / từ chối) — tỉ lệ chuyển đổi của chatbot */
    @Query("""
            select distinct c.sessionCode from Order o join o.cart c
            where c.sessionCode in :cartCodes
              and o.status not in (com.coffeeshop.entity.enums.OrderStatus.CANCELLED, com.coffeeshop.entity.enums.OrderStatus.REJECTED)""")
    List<String> orderedCartCodes(java.util.Collection<String> cartCodes);

    /** khách xóa lịch sử chat của mình (xóa mềm) */
    @Modifying
    @Query("update ChatMessage m set m.delFlag = true, m.delUser = 'customer' where m.sessionCode = :sessionCode")
    int softDeleteSession(String sessionCode);
}
