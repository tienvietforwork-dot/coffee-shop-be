package com.coffeeshop.repository;

import com.coffeeshop.entity.ChatbotFaq;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ChatbotFaqRepository extends JpaRepository<ChatbotFaq, Long> {
    List<ChatbotFaq> findAllByOrderBySortOrderAscIdAsc();

    List<ChatbotFaq> findByActiveTrueOrderBySortOrderAscIdAsc();

    @Modifying
    @Query("update ChatbotFaq f set f.hitCount = f.hitCount + 1 where f.id = :id")
    void hit(Long id);
}
