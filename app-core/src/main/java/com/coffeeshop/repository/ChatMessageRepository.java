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

    /** khách xóa lịch sử chat của mình (xóa mềm) */
    @Modifying
    @Query("update ChatMessage m set m.delFlag = true, m.delUser = 'customer' where m.sessionCode = :sessionCode")
    int softDeleteSession(String sessionCode);
}
