package com.coffeeshop.controller;

import com.coffeeshop.entity.NotificationMessage;
import com.coffeeshop.entity.NotificationTemplate;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.CustomerNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Tin nhắn ZNS / SMS gửi khách theo đơn: mẫu tin (bật / tắt, nội dung), nhật ký gửi, gửi lại; callback của eSMS. */
@RestController
@RequiredArgsConstructor
public class CustomerNotificationController {

    private final CustomerNotificationService service;

    public record TemplateRequest(Boolean enabled, String znsTemplateId, String smsContent, Boolean smsFallback, Boolean emailEnabled) {
    }

    /** one row of the send log */
    public record Message(Long id, String orderCode, String templateCode, String phone, String email, String status, String channel,
                          String content, int attempts, String providerRef, String error, LocalDateTime sentAt,
                          LocalDateTime createdAt) {
        static Message from(NotificationMessage m) {
            return new Message(m.getId(), m.getOrder() == null ? null : m.getOrder().getOrderCode(), m.getTemplateCode(),
                    m.getPhone(), m.getEmail(), m.getStatus(), m.getChannel(), m.getContent(), m.getAttempts(), m.getProviderRef(),
                    m.getError(), m.getSentAt(), m.getCreatedAt());
        }
    }

    @GetMapping("/api/notifications/templates")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public List<NotificationTemplate> templates() {
        return service.templates();
    }

    @PutMapping("/api/notifications/templates/{code}")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public NotificationTemplate update(@PathVariable String code, @RequestBody TemplateRequest r) {
        return service.updateTemplate(code, r.enabled(), r.znsTemplateId(), r.smsContent(), r.smsFallback(), r.emailEnabled());
    }

    @GetMapping("/api/notifications/messages")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public List<Message> messages(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(required = false) String phone) {
        return service.search(from, to, status, phone).stream().map(Message::from).toList();
    }

    @PostMapping("/api/notifications/messages/{id}/resend")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public Message resend(@PathVariable Long id) {
        return Message.from(service.resend(id));
    }

    public record TestRequest(String phone) {
    }

    @GetMapping("/api/notifications/channels")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public CustomerNotificationService.Channels channels() {
        return service.channels();
    }

    @PostMapping("/api/notifications/test")
    @PreAuthorize(Perm.CAN_NOTIFICATIONS)
    public Message test(@RequestBody TestRequest r) {
        return Message.from(service.sendTest(r.phone()));
    }

    /** eSMS gọi GET khi có kết quả gửi */
    @GetMapping("/api/public/notifications/esms/callback/{token}")
    public Map<String, String> callback(@PathVariable String token, @RequestParam(name = "SMSID", required = false) String smsId,
                                        @RequestParam(name = "SendStatus", required = false) String sendStatus,
                                        @RequestParam(name = "SendSuccess", defaultValue = "0") int success,
                                        @RequestParam(name = "SendFailed", defaultValue = "0") int failed,
                                        @RequestParam(name = "error_info", required = false) String errorInfo) {
        return Map.of("result", service.delivered(token, smsId, sendStatus, success, failed, errorInfo) ? "ok" : "ignored");
    }
}
