package com.coffeeshop.controller;

import com.coffeeshop.dto.response.ChatbotDtos.*;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.ChatbotService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Chatbot: khung chat của khách (công khai) và màn Quản lý chatbot (quyền chatbot). */
@RestController
@RequiredArgsConstructor
public class ChatbotController {

    private final ChatbotService service;

    // ---- khách ----

    @PostMapping("/api/public/chat")
    public ChatReply chat(@RequestBody ChatRequest r) {
        return service.chat(r.sessionCode(), r.message());
    }

    /** lịch sử của phiên + câu hỏi gợi ý; sessionCode trống = phiên mới */
    @GetMapping("/api/public/chat")
    public ChatHistory history(@RequestParam(required = false) String sessionCode) {
        return service.history(sessionCode);
    }

    @DeleteMapping("/api/public/chat/{sessionCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@PathVariable String sessionCode) {
        service.clear(sessionCode);
    }

    /** khách 👍 / 👎 một câu trả lời của bot */
    @PostMapping("/api/public/chat/messages/{id}/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rate(@PathVariable Long id, @RequestBody RatingRequest r) {
        service.rate(id, r);
    }

    /** khách bấm thêm món bot gợi ý vào giỏ (đo tỉ lệ chuyển đổi) */
    @PostMapping("/api/public/chat/messages/{id}/added")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void added(@PathVariable Long id, @RequestBody AddedRequest r) {
        service.addedToCart(id, r);
    }

    // ---- quản lý ----

    @GetMapping("/api/chatbot/suggestions")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public List<SuggestionResponse> suggestions() {
        return service.faqSuggestions();
    }

    @PostMapping("/api/chatbot/suggestions/{id}/accept")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public FaqResponse acceptSuggestion(@PathVariable Long id, @RequestBody FaqRequest r) {
        return service.acceptSuggestion(id, r);
    }

    @PostMapping("/api/chatbot/suggestions/{id}/ignore")
    @PreAuthorize(Perm.CAN_CHATBOT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ignoreSuggestion(@PathVariable Long id) {
        service.ignoreSuggestion(id);
    }

    /** chạy ngay job gom gợi ý + dọn tin cũ (bình thường chạy lúc 2:15 mỗi đêm) */
    @PostMapping("/api/chatbot/suggestions/refresh")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public JobResult refreshSuggestions(@RequestParam(defaultValue = "30") int days) {
        return service.runJob(Math.max(1, Math.min(days, 365)));
    }

    /** lịch sử hội thoại + tóm tắt thống kê trong khoảng ngày, file Excel */
    @GetMapping("/api/chatbot/conversations.xlsx")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public org.springframework.http.ResponseEntity<byte[]> exportConversations(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Stats s = service.stats(from, to);
        java.time.format.DateTimeFormatter d = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        com.coffeeshop.export.ExcelSheet x = new com.coffeeshop.export.ExcelSheet("Chatbot")
                .title("LỊCH SỬ HỘI THOẠI CHATBOT " + from.format(d) + " - " + to.format(d))
                .line("Hội thoại: " + s.conversations() + " · Câu hỏi: " + s.userMessages() + " · Trả lời được: " + s.answeredRate() + "%")
                .line("Gợi ý món: " + s.suggestionMessages() + " lần · Thêm vào giỏ: " + s.addedToCart() + " · Thành đơn: " + s.ordered()
                        + " (" + s.conversionRate() + "%) · Hữu ích / chưa hữu ích: " + s.liked() + " / " + s.disliked())
                .header("Thời gian", "Hội thoại #", "Khách", "Người gửi", "Nội dung", "Cách trả lời", "Đánh giá", "Đánh dấu", "Thêm vào giỏ")
                .rows(service.exportRows(from, to));
        return x.download("chatbot-" + from + "-" + to);
    }

    @GetMapping("/api/chatbot/faqs")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public List<FaqResponse> faqs() {
        return service.faqs();
    }

    @PostMapping("/api/chatbot/faqs")
    @PreAuthorize(Perm.CAN_CHATBOT)
    @ResponseStatus(HttpStatus.CREATED)
    public FaqResponse createFaq(@RequestBody FaqRequest r) {
        return service.saveFaq(null, r);
    }

    @PutMapping("/api/chatbot/faqs/{id}")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public FaqResponse updateFaq(@PathVariable Long id, @RequestBody FaqRequest r) {
        return service.saveFaq(id, r);
    }

    @DeleteMapping("/api/chatbot/faqs/{id}")
    @PreAuthorize(Perm.CAN_CHATBOT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFaq(@PathVariable Long id) {
        service.deleteFaq(id);
    }

    @GetMapping("/api/chatbot/conversations")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public List<ConversationSummary> conversations(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(defaultValue = "false") boolean flagged) {
        return service.conversations(from, to, keyword, flagged);
    }

    @GetMapping("/api/chatbot/conversations/{sessionCode}")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public List<MessageResponse> conversation(@PathVariable String sessionCode) {
        return service.conversation(sessionCode);
    }

    @PatchMapping("/api/chatbot/messages/{id}/flag")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public MessageResponse flag(@PathVariable Long id, @RequestBody FlagRequest r) {
        return service.flag(id, r);
    }

    @GetMapping("/api/chatbot/stats")
    @PreAuthorize(Perm.CAN_CHATBOT)
    public Stats stats(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.stats(from, to);
    }
}
