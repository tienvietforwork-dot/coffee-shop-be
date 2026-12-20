package com.coffeeshop.repository;

import com.coffeeshop.entity.ChatbotFaqSuggestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChatbotFaqSuggestionRepository extends JpaRepository<ChatbotFaqSuggestion, Long> {
    Optional<ChatbotFaqSuggestion> findByQuestionKey(String questionKey);

    List<ChatbotFaqSuggestion> findByStatusOrderByAskCountDescLastAskedDesc(String status);
}
