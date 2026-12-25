package com.coffeeshop.service;

import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.ZaloBotLink;
import com.coffeeshop.entity.enums.OrderChannel;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.integration.zalobot.ZaloBotGateway;
import com.coffeeshop.repository.OrderRepository;
import com.coffeeshop.repository.ZaloBotLinkRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nối Zalo của khách với số điện thoại đặt đơn: trang theo dõi đơn hiện QR mở bot và mã 6 số, khách nhắn mã đó cho bot là xong,
 * các đơn sau cùng số không phải làm lại. Nhắn HUY để ngừng. Gửi tin đơn nằm ở {@link CustomerNotificationService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ZaloBotService {

    public static final String WEBHOOK = "/api/public/notifications/zalo-bot/webhook";
    private static final int CODE_MINUTES = 30;
    /** chống dò mã: quá số lần sai trong một giờ thì bot im lặng */
    private static final int MAX_WRONG = 8;
    private static final Set<OrderStatus> FINAL = EnumSet.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED, OrderStatus.REJECTED, OrderStatus.NO_SHOW);

    private final ZaloBotGateway bot;
    private final ZaloBotLinkRepository links;
    private final OrderRepository orders;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Integer> wrong = new ConcurrentHashMap<>();
    private volatile boolean webhookSet;

    /** {@code available} false: ẩn phần Zalo. Đã nối thì không trả mã, để người khác có link đơn không giành được. */
    public record LinkInfo(boolean available, boolean linked, String botLink, String code) {
        static final LinkInfo NONE = new LinkInfo(false, false, null, null);
    }

    @Transactional
    public LinkInfo linkInfo(String orderCode) {
        if (!bot.linkable()) return LinkInfo.NONE;
        Order o = orders.findByOrderCode(orderCode).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng: " + orderCode));
        String phone = o.getCustomer() == null ? "" : CustomerNotificationService.intl(o.getCustomer().getPhone());
        if (o.getChannel() == OrderChannel.COUNTER || phone.isEmpty() || FINAL.contains(o.getStatus())) return LinkInfo.NONE;
        ZaloBotLink l = links.findByPhone(phone).orElseGet(() -> ZaloBotLink.builder().phone(phone).build());
        if (l.getChatId() != null) return new LinkInfo(true, true, bot.props().getLink(), null);
        LocalDateTime now = LocalDateTime.now();
        // còn dưới 5 phút thì đổi mã mới, kẻo khách gõ xong đã hết hạn
        if (l.getCode() == null || l.getCodeExpiresAt().isBefore(now.plusMinutes(5))) {
            l.setCode(newCode());
            l.setCodeExpiresAt(now.plusMinutes(CODE_MINUTES));
            links.save(l);
        }
        return new LinkInfo(true, false, bot.props().getLink(), l.getCode());
    }

    private String newCode() {
        String c;
        do c = String.valueOf(100_000 + random.nextInt(900_000)); while (links.existsByCode(c));
        return c;
    }

    /** tin khách nhắn cho bot; false: không phải Zalo gọi */
    public boolean onEvent(String secret, JsonNode event) {
        if (!bot.live() || secret == null || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), bot.webhookSecret().getBytes(StandardCharsets.UTF_8))) return false;
        JsonNode m = event.path("message");
        String chatId = m.path("chat").path("id").asText("");
        if (!"message.text.received".equals(event.path("event_name").asText()) || "GROUP".equals(m.path("chat").path("chat_type").asText())
                || chatId.isBlank() || chatId.length() > 64) return true;
        String reply = tx.execute(s -> answer(chatId, m.path("text").asText("")));
        if (reply != null) bot.send(chatId, reply);
        return true;
    }

    private String answer(String chatId, String text) {
        String plain = Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase();
        List<ZaloBotLink> mine = links.findByChatId(chatId);
        if (plain.equals("HUY")) {
            links.deleteAll(mine);
            return mine.isEmpty() ? "Zalo này chưa nhận thông báo đơn nào." : "Đã ngừng gửi thông báo đơn hàng qua Zalo.";
        }
        if (wrong.getOrDefault(chatId, 0) >= MAX_WRONG) return null;
        String digits = text.replaceAll("\\D", "");
        ZaloBotLink l = digits.length() == 6 ? links.findByCode(digits).orElse(null) : null;
        if (l != null && l.getChatId() == null && l.getCodeExpiresAt().isAfter(LocalDateTime.now())) {
            l.setChatId(chatId);
            l.setCode(null);
            l.setCodeExpiresAt(null);
            l.setLinkedAt(LocalDateTime.now());
            wrong.remove(chatId);
            return "Coffeeholic: đã bật thông báo đơn hàng cho số *******" + l.getPhone().substring(Math.max(0, l.getPhone().length() - 3))
                    + ". Tin về đơn sẽ được gửi tại đây. Nhắn HUY để ngừng.";
        }
        wrong.merge(chatId, 1, Integer::sum);
        if (digits.length() == 6 && mine.isEmpty()) return "Mã không đúng hoặc đã hết hạn. Bạn xem lại mã trên trang theo dõi đơn nhé.";
        return mine.isEmpty() ? "Chào bạn! Nhắn mã 6 số trên trang theo dõi đơn để nhận thông báo đơn hàng tại đây."
                : "Zalo này đang nhận thông báo đơn hàng. Nhắn HUY để ngừng.";
    }

    @Scheduled(fixedDelay = 3_600_000)
    void forgetWrong() {
        wrong.clear();
    }

    /** đặt webhook một lần sau khi chạy (chờ Render mở cổng), lỗi thì thử lại sau 10 phút */
    @Scheduled(fixedDelay = 600_000, initialDelay = 60_000)
    void registerWebhook() {
        String base = bot.props().getCallbackBase();
        if (webhookSet || !bot.live() || !base.startsWith("https://")) return;
        webhookSet = bot.setWebhook(base.replaceAll("/+$", "") + WEBHOOK);
        if (webhookSet) log.info("Zalo Bot: đã đặt webhook");
    }
}
