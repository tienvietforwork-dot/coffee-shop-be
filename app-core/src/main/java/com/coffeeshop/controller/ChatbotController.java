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

    // ---- quản lý ----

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
