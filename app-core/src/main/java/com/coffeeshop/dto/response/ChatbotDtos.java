package com.coffeeshop.dto.response;

import com.coffeeshop.entity.ChatMessage;
import com.coffeeshop.entity.ChatbotFaq;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Request / response của chatbot (khách) và màn Quản lý chatbot. */
public final class ChatbotDtos {
    private ChatbotDtos() {
    }

    // ---- khách ---------------------------------------------------------------

    public record ChatRequest(String sessionCode, String message) {
    }

    /** món bot gợi ý (khách bấm thêm vào giỏ) */
    public record CoffeeCard(Long id, String name, String imageUrl, BigDecimal price, BigDecimal salePrice, boolean available) {
    }

    /** đơn bot tra được */
    public record OrderCard(String orderCode, String status, String statusText, BigDecimal totalAmount, String summary) {
    }

    public record ChatItem(Long id, String role, String content, String source, LocalDateTime createdAt,
                           List<CoffeeCard> coffees, OrderCard order) {
    }

    /** {@code mode}: AI (đang dùng Claude) | FAQ (không có API key / AI lỗi) */
    public record ChatReply(String sessionCode, String mode, ChatItem reply) {
    }

    public record ChatHistory(String sessionCode, String mode, List<ChatItem> messages, List<String> suggestions) {
    }

    // ---- quản lý -------------------------------------------------------------

    public record FaqRequest(String question, String answer, String keywords, String category, Boolean active, Integer sortOrder) {
    }

    public record FaqResponse(Long id, String question, String answer, String keywords, String category, boolean active,
                              int sortOrder, int hitCount, LocalDateTime updatedAt, String updatedBy) {
        public static FaqResponse from(ChatbotFaq f) {
            return new FaqResponse(f.getId(), f.getQuestion(), f.getAnswer(), f.getKeywords(), f.getCategory(), f.isActive(),
                    f.getSortOrder(), f.getHitCount(), f.getUpdatedAt() == null ? f.getCreatedAt() : f.getUpdatedAt(),
                    f.getUpdatedBy() == null ? f.getCreatedBy() : f.getUpdatedBy());
        }
    }

    /** một hội thoại (phiên) trong danh sách */
    public record ConversationSummary(String sessionCode, Long customerId, String customerName, LocalDateTime startedAt,
                                      LocalDateTime lastAt, int userMessages, int botMessages, String firstQuestion,
                                      int flagged, Map<String, Integer> sources) {
    }

    public record MessageResponse(Long id, String role, String content, String source, Long faqId, String orderCode,
                                  List<Long> coffeeIds, boolean flagged, String flagNote, Integer inputTokens,
                                  Integer outputTokens, LocalDateTime createdAt) {
        public static MessageResponse from(ChatMessage m) {
            return new MessageResponse(m.getId(), m.getRole(), m.getContent(), m.getSource(), m.getFaqId(), m.getOrderCode(),
                    ids(m.getCoffeeIds()), m.isFlagged(), m.getFlagNote(), m.getInputTokens(), m.getOutputTokens(), m.getCreatedAt());
        }
    }

    public record FlagRequest(Boolean flagged, String note) {
    }

    public record Count(String label, long count) {
    }

    /** thống kê trong khoảng ngày */
    public record Stats(String mode, String model, long conversations, long userMessages, long botMessages,
                        Map<String, Long> bySource, double answeredRate, long flagged, long suggestedCoffees,
                        long orderLookups, long inputTokens, long outputTokens, double estimatedCostUsd,
                        List<Count> topFaqs, List<Count> topQuestions, List<Count> byHour) {
    }

    public static List<Long> ids(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return java.util.Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList();
    }
}
