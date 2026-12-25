package com.coffeeshop.service;

import com.coffeeshop.entity.NotificationMessage;
import com.coffeeshop.entity.NotificationTemplate;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.ZaloBotLink;
import com.coffeeshop.entity.enums.OrderChannel;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.entity.enums.OrderType;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.integration.SendResult;
import com.coffeeshop.integration.email.EmailGateway;
import com.coffeeshop.integration.esms.EsmsGateway;
import com.coffeeshop.integration.smsgate.SmsGateGateway;
import com.coffeeshop.integration.zalobot.ZaloBotGateway;
import com.coffeeshop.repository.NotificationMessageRepository;
import com.coffeeshop.repository.NotificationTemplateRepository;
import com.coffeeshop.repository.ZaloBotLinkRepository;
import com.coffeeshop.security.CurrentUser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Thông báo đơn hàng cho khách qua Zalo ZNS / SMS brandname (tin chăm sóc khách hàng, không quảng cáo): xác nhận đơn,
 * đồ uống sẵn sàng (mang về), đang giao, hoàn tất, hủy. Only QR / online orders with a phone; counter customers are there.
 * Messages are queued with the order and sent by a job (retries, ZNS → SMS fallback); each event goes once.
 * Khách đã nối Zalo Bot (ZaloBotService) thì nhận qua bot trước, không được mới tới ZNS / SMS.
 * SMS thật đi qua SIM trên điện thoại Android (SmsGateGateway) nếu đã cấu hình, không thì brandname của eSMS; ZNS qua eSMS.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerNotificationService {

    private static final int MAX_ATTEMPTS = 3;
    private static final String EMAIL = "EMAIL";
    private static final String ZNS = "ZNS";
    private static final String SMS = "SMS";
    /** Zalo Bot */
    private static final String ZALO = "ZALO";
    private static final String TEST = "TEST";
    /** provider_ref của lần gửi chưa rõ kết quả: giữ mã yêu cầu để lần sau gửi lại đúng mã đó */
    private static final String UNSURE = "REQ:";

    private final NotificationTemplateRepository templateRepository;
    private final NotificationMessageRepository messageRepository;
    private final EsmsGateway esms;
    private final SmsGateGateway smsGate;
    private final EmailGateway emailGateway;
    private final ZaloBotGateway zaloBot;
    private final ZaloBotLinkRepository zaloLinks;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    @Value("${app.public-site-url:http://localhost:5173}")
    private String siteUrl;
    /** DB dùng chung: máy chưa cấu hình (chỉ mô phỏng) nhường máy gửi thật lấy tin trước */
    @Value("${app.notify.simulated-delay-seconds:120}")
    private long simulatedDelaySeconds;

    /** called on every order status change */
    @Transactional
    public void onOrderStatus(Order order, OrderStatus to) {
        if (order.getChannel() == OrderChannel.COUNTER || order.getCustomer() == null) return;
        String code = switch (to) {
            case CONFIRMED -> "ORDER_CONFIRMED";
            case READY -> order.getOrderType() == OrderType.TAKE_AWAY ? "ORDER_READY" : null;
            case DELIVERING -> "ORDER_DELIVERING";
            case COMPLETED -> "ORDER_COMPLETED";
            case CANCELLED, REJECTED -> "ORDER_CANCELLED";
            default -> null;
        };
        if (code == null) return;
        NotificationTemplate t = templateRepository.findById(code).orElse(null);
        if (t == null || !t.isEnabled()) return;
        String requestId = order.getOrderCode() + "-" + code;
        if (messageRepository.existsByRequestId(requestId)) return;
        Map<String, String> params = params(order, to);
        String phone = intl(order.getCustomer().getPhone());
        if (!phone.isEmpty()) messageRepository.save(NotificationMessage.builder().order(order).templateCode(code).phone(phone)
                .status("PENDING").requestId(requestId).params(write(params)).content(render(t.getSmsContent(), params))
                .createdAt(LocalDateTime.now()).build());
        // email (miễn phí): cùng nội dung nhưng giữ dấu tiếng Việt, khi khách có email và mẫu bật email
        String email = order.getCustomer().getEmail();
        if (t.isEmailEnabled() && email != null && !email.isBlank()) {
            messageRepository.save(NotificationMessage.builder().order(order).templateCode(code).phone(phone).email(email.trim())
                    .channel(EMAIL).status("PENDING").requestId(requestId + "-" + EMAIL).params(write(params))
                    .content(fill(t.getSmsContent(), params)).createdAt(LocalDateTime.now()).build());
        }
    }

    @Scheduled(fixedDelayString = "${app.notify.send-ms:10000}", initialDelay = 20_000)
    public int sendQueued() {
        int sent = 0;
        // mỗi tin một giao dịch: tin sau lỗi không làm tin đã gửi quay lại hàng đợi
        for (Long id : messageRepository.findQueued(MAX_ATTEMPTS).stream().map(NotificationMessage::getId).toList()) {
            if (Boolean.TRUE.equals(tx.execute(s -> sendOne(id)))) sent++;
        }
        return sent;
    }

    private boolean sendOne(Long id) {
        NotificationMessage m = messageRepository.findById(id).orElseThrow();
        if (!"PENDING".equals(m.getStatus())) return false;
        if (simulated(m) && m.getCreatedAt().isAfter(LocalDateTime.now().minusSeconds(simulatedDelaySeconds))) return false;
        NotificationTemplate t = templateRepository.findById(m.getTemplateCode()).orElse(null);
        if (t == null || !t.isEnabled() || (m.getEmail() != null && !t.isEmailEnabled())) {
            m.setStatus("FAILED");
            m.setError(t != null && t.isEnabled() ? "Mẫu tin đã tắt gửi email" : "Mẫu tin đã tắt");
            return false;
        }
        if (m.getEmail() != null) {
            String subject = t.getName() + " · đơn " + (m.getOrder() == null ? "" : m.getOrder().getOrderCode());
            EmailGateway.Result r = emailGateway.send(m.getEmail(), subject, m.getContent(), read(m.getParams()).get("link"),
                    m.getRequestId() + (m.getAttempts() > 0 ? "-" + m.getAttempts() : ""));
            m.setAttempts(m.getAttempts() + 1);
            if (r.accepted()) {
                m.setStatus("SENT");
                m.setProviderRef(r.providerRef() == null ? null : r.providerRef().substring(0, Math.min(60, r.providerRef().length())));
                m.setSentAt(LocalDateTime.now());
                m.setError(null);
            } else {
                m.setError(r.error() == null ? "Lỗi gửi email" : r.error().substring(0, Math.min(500, r.error().length())));
                if (m.getAttempts() >= MAX_ATTEMPTS) m.setStatus("FAILED");
            }
            return "SENT".equals(m.getStatus());
        }
        return sendPhone(m, t);
    }

    /** không có kênh thật nào cho tin này */
    private boolean simulated(NotificationMessage m) {
        return m.getEmail() != null ? emailGateway.props().simulated() : !esms.znsLive() && !smsLive() && zaloLink(m) == null;
    }

    /** Zalo khách đã nối với số này; null: chưa nối hoặc chưa cấu hình bot */
    private ZaloBotLink zaloLink(NotificationMessage m) {
        return zaloBot.live() ? zaloLinks.findByPhone(m.getPhone()).filter(l -> l.getChatId() != null).orElse(null) : null;
    }

    private boolean smsLive() {
        return smsGate.live() || esms.smsLive();
    }

    /** Zalo Bot (khách đã nối), rồi ZNS (mẫu có ID), không được thì SMS */
    private boolean sendPhone(NotificationMessage m, NotificationTemplate t) {
        boolean hasZns = t.getZnsTemplateId() != null && !t.getZnsTemplateId().isBlank();
        boolean zns = hasZns && !SMS.equals(m.getChannel());
        String id = requestId(m);
        m.setAttempts(m.getAttempts() + 1);
        if (simulated(m)) return record(m, zns ? ZNS : SMS, SendResult.ok("SIM-" + m.getRequestId()), id);
        ZaloBotLink link = SMS.equals(m.getChannel()) ? null : zaloLink(m);
        if (link != null) {
            String text = fill(t.getSmsContent(), read(m.getParams()));
            ZaloBotGateway.Sent s = zaloBot.send(link.getChatId(), text);
            if (s.gone()) zaloLinks.delete(link);
            if (s.result().accepted()) m.setContent(cut(text, 1000));
            // không còn kênh nào khác thì giữ lỗi của Zalo Bot
            if (s.result().accepted() || s.result().unknown() || (!esms.znsLive() && !smsLive())) return record(m, ZALO, s.result(), id);
        }
        if (zns) {
            SendResult r = esms.znsLive() ? esms.sendZns(m.getPhone(), t.getZnsTemplateId(), read(m.getParams()), id)
                    : SendResult.rejected("Chưa cấu hình eSMS để gửi Zalo");
            // chưa rõ kết quả thì không gửi thêm SMS, tránh khách nhận hai tin
            if (r.accepted() || r.unknown() || !t.isSmsFallback() || !smsLive()) return record(m, ZNS, r, id);
            m.setChannel(SMS);
            id = requestId(m) + "s";
        }
        return record(m, SMS, sendSms(m, id), id);
    }

    private SendResult sendSms(NotificationMessage m, String id) {
        if (smsGate.live()) return smsGate.send(m.getPhone(), m.getContent(), id);
        if (esms.smsLive()) return esms.sendSms(m.getPhone(), m.getContent(), id);
        return SendResult.rejected("Chưa cấu hình kênh gửi SMS");
    }

    /** mỗi lần gửi một mã mới, trừ khi lần trước chưa rõ kết quả */
    private static String requestId(NotificationMessage m) {
        String ref = m.getProviderRef();
        return ref != null && ref.startsWith(UNSURE) ? ref.substring(UNSURE.length())
                : m.getRequestId() + "-" + Long.toString(System.currentTimeMillis() / 1000, 36);
    }

    private boolean record(NotificationMessage m, String channel, SendResult r, String requestId) {
        if (r.accepted()) {
            m.setStatus("SENT");
            m.setChannel(channel);
            m.setProviderRef(cut(r.providerRef(), 60));
            m.setSentAt(LocalDateTime.now());
            m.setError(null);
            return true;
        }
        m.setProviderRef(r.unknown() ? UNSURE + requestId : null);
        m.setError(r.error() == null ? "Lỗi gửi" : cut(r.error(), 500));
        if (m.getAttempts() >= MAX_ATTEMPTS) m.setStatus("FAILED");
        return false;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    /** hỏi điện thoại Android xem tin đã đến khách chưa */
    @Scheduled(fixedDelayString = "${app.notify.status-ms:30000}", initialDelay = 30_000)
    @Transactional
    public void refreshSmsStatus() {
        if (!smsGate.live()) return;
        for (NotificationMessage m : messageRepository.findAwaitingReport(SmsGateGateway.REF + "%", LocalDateTime.now().minusHours(2), PageRequest.of(0, 20))) {
            SmsGateGateway.State s = smsGate.state(m.getProviderRef());
            if (s == null) continue;
            if ("Delivered".equals(s.state())) {
                m.setStatus("DELIVERED");
            } else if ("Failed".equals(s.state()) || "Cancelled".equals(s.state())) {
                m.setStatus("FAILED");
                m.setError(cut("Điện thoại không gửi được: " + (s.error() == null ? s.state() : s.error()), 500));
            }
        }
    }

    /** kết quả gửi từ eSMS (SendStatus 5 = đã xử lý xong, 4 = từ chối); Zalo không đến được khách thì chuyển sang SMS */
    @Transactional
    public boolean delivered(String token, String smsId, String sendStatus, int success, int failed, String errorInfo) {
        String expected = esms.props().getCallbackToken();
        if (expected.isBlank() || !expected.equals(token) || smsId == null || smsId.isBlank()) return false;
        NotificationMessage m = messageRepository.findFirstByProviderRef(smsId).orElse(null);
        if (m == null || !"SENT".equals(m.getStatus())) return false;
        if ("5".equals(sendStatus) && success > 0) {
            m.setStatus("DELIVERED");
        } else if ("4".equals(sendStatus) || ("5".equals(sendStatus) && failed > 0)) {
            m.setError(cut((ZNS.equals(m.getChannel()) ? "Zalo không gửi được" : "SMS không gửi được") + (errorInfo == null ? "" : ": " + errorInfo), 500));
            NotificationTemplate t = templateRepository.findById(m.getTemplateCode()).orElse(null);
            if (ZNS.equals(m.getChannel()) && t != null && t.isSmsFallback() && smsLive()) {
                m.setChannel(SMS);
                m.setStatus("PENDING");
                m.setAttempts(0);
                m.setProviderRef(null);
            } else {
                m.setStatus("FAILED");
            }
        }
        return true;
    }

    /** kênh nào gửi thật, kênh nào đang mô phỏng (không trả khóa) */
    public record Channels(boolean smsLive, String smsProvider, boolean znsLive, boolean emailLive, boolean zaloBotLive) {
    }

    public Channels channels() {
        return new Channels(smsLive(), smsGate.live() ? "ANDROID" : esms.smsLive() ? "ESMS" : null, esms.znsLive(), !emailGateway.props().simulated(), zaloBot.linkable());
    }

    /** gửi ngay một SMS thật để kiểm tra cấu hình */
    @Transactional
    public NotificationMessage sendTest(String rawPhone) {
        String phone = intl(rawPhone);
        if (!phone.matches("84[35789]\\d{8}")) throw new BadRequestException("Số điện thoại di động không hợp lệ");
        if (!smsLive()) throw new BadRequestException("Chưa cấu hình kênh gửi SMS thật (xem SETUP.md, mục Gửi SMS / Zalo thật)");
        LocalDateTime now = LocalDateTime.now();
        NotificationMessage m = NotificationMessage.builder().templateCode(TEST).phone(phone).status("PENDING").attempts(MAX_ATTEMPTS)
                .requestId("TEST-" + Long.toString(System.currentTimeMillis(), 36).toUpperCase())
                .content("Coffeeholic: tin nhan thu luc " + now.toLocalTime().withNano(0) + ". Kenh SMS da hoat dong.").createdAt(now).build();
        String id = requestId(m);
        record(m, SMS, sendSms(m, id), id);
        return messageRepository.save(m);
    }


    // ---- quản lý -------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<NotificationTemplate> templates() {
        return templateRepository.findAll();
    }

    @Transactional
    public NotificationTemplate updateTemplate(String code, Boolean enabled, String znsTemplateId, String smsContent, Boolean smsFallback,
                                               Boolean emailEnabled) {
        NotificationTemplate t = templateRepository.findById(code).orElseThrow(() -> new ResourceNotFoundException("Không có mẫu tin: " + code));
        if (smsContent != null) {
            if (smsContent.isBlank()) throw new BadRequestException("Nội dung SMS không được trống");
            // SMS brandname: không dấu, tối đa 2 tin (≈ 320 ký tự)
            if (smsContent.length() > 320) throw new BadRequestException("Nội dung SMS tối đa 320 ký tự");
            t.setSmsContent(smsContent.trim());
        }
        if (enabled != null) t.setEnabled(enabled);
        if (znsTemplateId != null) t.setZnsTemplateId(znsTemplateId.isBlank() ? null : znsTemplateId.trim());
        if (smsFallback != null) t.setSmsFallback(smsFallback);
        if (emailEnabled != null) t.setEmailEnabled(emailEnabled);
        t.setUpdatedBy(CurrentUser.username());
        return t;
    }

    @Transactional(readOnly = true)
    public List<NotificationMessage> search(LocalDate from, LocalDate to, String status, String phone) {
        String p = phone == null || phone.isBlank() ? null : "%" + phone.trim().replaceFirst("^0", "") + "%";
        return messageRepository.search(from.atStartOfDay(), to.plusDays(1).atStartOfDay(), status == null || status.isBlank() ? null : status, p);
    }

    /** Gửi lại a failed message */
    @Transactional
    public NotificationMessage resend(Long id) {
        NotificationMessage m = messageRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin: " + id));
        if (!"FAILED".equals(m.getStatus())) throw new BadRequestException("Chỉ gửi lại tin lỗi");
        if (TEST.equals(m.getTemplateCode())) throw new BadRequestException("Tin thử: bấm Gửi thử để gửi tin mới");
        m.setStatus("PENDING");
        m.setAttempts(0);
        m.setError(null);
        if (m.getEmail() == null) m.setChannel(null); // thử lại từ Zalo
        if (m.getProviderRef() != null && !m.getProviderRef().startsWith(UNSURE)) m.setProviderRef(null);
        return m;
    }

    // ---- helpers ---------------------------------------------------------------------

    private Map<String, String> params(Order o, OrderStatus to) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("customer_name", o.getCustomer().getFullName() == null ? "Quý khách" : o.getCustomer().getFullName());
        p.put("order_code", o.getOrderCode());
        p.put("amount", NumberFormat.getInstance(new Locale("vi", "VN")).format(o.getTotalAmount()) + "đ");
        p.put("status", accentedStatus(to));
        p.put("link", siteUrl + "/order/" + o.getOrderCode());
        var shipper = o.getShipment() == null ? null : o.getShipment().getShipper();
        p.put("driver", shipper == null ? "" : shipper.getFullName() + " " + shipper.getPhone()); // người giao của quán
        p.put("reason", o.getCancelReason() == null ? "" : o.getCancelReason());
        return p;
    }

    /** {customer_name}, {order_code}… replaced; SMS brandname text goes without accents */
    private static String render(String template, Map<String, String> params) {
        return java.text.Normalizer.normalize(fill(template, params), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D');
    }

    /** chỉ điền biến, giữ nguyên dấu (email) */
    private static String fill(String template, Map<String, String> params) {
        String s = template;
        for (var e : params.entrySet()) s = s.replace("{" + e.getKey() + "}", e.getValue());
        return s;
    }

    private static String accentedStatus(OrderStatus to) {
        return switch (to) {
            case CONFIRMED -> "Đã xác nhận";
            case PREPARING -> "Đang pha chế";
            case READY -> "Sẵn sàng";
            case DELIVERING -> "Đang giao";
            case COMPLETED -> "Hoàn tất";
            default -> "Đã hủy";
        };
    }

    /** 0912… → 84912… as eSMS / Zalo expect */
    static String intl(String phone) {
        if (phone == null) return "";
        String p = phone.replaceAll("\\D", "");
        return p.startsWith("0") ? "84" + p.substring(1) : p;
    }

    private String write(Map<String, String> m) {
        try {
            return json.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> read(String s) {
        try {
            return s == null ? Map.of() : json.readValue(s, LinkedHashMap.class);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }
}
