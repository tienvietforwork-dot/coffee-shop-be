package com.coffeeshop.service;

import com.anthropic.models.messages.Tool;
import com.coffeeshop.dto.response.ChatbotDtos.*;
import com.coffeeshop.dto.response.MenuResponse;
import com.coffeeshop.dto.response.OrderResponse;
import com.coffeeshop.entity.ChatMessage;
import com.coffeeshop.entity.ChatbotFaq;
import com.coffeeshop.entity.ChatbotFaqSuggestion;
import com.coffeeshop.entity.Customer;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.integration.chatbot.ClaudeChatGateway;
import com.coffeeshop.repository.ChatMessageRepository;
import com.coffeeshop.repository.ChatbotFaqRepository;
import com.coffeeshop.repository.CustomerRepository;
import com.coffeeshop.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Chatbot tư vấn & tra cứu đơn cho khách. Có ANTHROPIC_API_KEY: Claude (Haiku) trả lời dựa trên thực đơn + câu hỏi thường
 * gặp của quán, tự tra đơn / gợi ý món qua tool. Không có key hoặc AI lỗi: chế độ FAQ — tra đơn theo mã, khớp câu hỏi
 * thường gặp theo từ khóa, tìm món theo tên. Mọi tin lưu vào chat_messages (khách xem lại / xóa, quản lý rà soát).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatbotService {

    private static final int MAX_LEN = 500;
    private static final Pattern ORDER_CODE = Pattern.compile("\\b(CH\\d{6}[A-Z0-9]{4})\\b", Pattern.CASE_INSENSITIVE);
    /** giá Claude Haiku 5.5 (USD / 1 triệu token) — chỉ để ước tính chi phí trên màn thống kê */
    private static final double PRICE_IN = 0.10, PRICE_OUT = 0.50;

    private final ClaudeChatGateway ai;
    private final ChatMessageRepository messageRepository;
    private final ChatbotFaqRepository faqRepository;
    private final com.coffeeshop.repository.ChatbotFaqSuggestionRepository suggestionRepository;
    private final CustomerRepository customerRepository;
    private final CoffeeService coffeeService;
    private final OrderService orderService;
    private final DeliveryFeeService deliveryFeeService;

    @Value("${app.public-site-url:http://localhost:5173}")
    private String siteUrl;

    private static final Map<OrderStatus, String> STATUS_TEXT = Map.of(
            OrderStatus.PENDING, "Chờ quán xác nhận", OrderStatus.CONFIRMED, "Đã xác nhận, chờ pha chế",
            OrderStatus.PREPARING, "Đang pha chế", OrderStatus.READY, "Đã sẵn sàng",
            OrderStatus.DELIVERING, "Đang giao", OrderStatus.COMPLETED, "Đã hoàn tất",
            OrderStatus.REJECTED, "Quán đã từ chối", OrderStatus.CANCELLED, "Đã hủy",
            OrderStatus.NO_SHOW, "Không nhận đơn");

    // ==== khách =======================================================================================

    @Transactional
    public ChatReply chat(String sessionCode, String message) {
        String text = message == null ? "" : message.trim();
        if (text.isEmpty()) throw new BadRequestException("Bạn nhập câu hỏi nhé");
        if (text.length() > MAX_LEN) throw new BadRequestException("Câu hỏi tối đa " + MAX_LEN + " ký tự");
        String session = sessionCode == null || !sessionCode.matches("[A-Za-z0-9-]{8,40}") ? newSession() : sessionCode;
        if (messageRepository.countBySessionCodeAndRoleAndCreatedAtAfter(session, "USER", LocalDateTime.now().minusHours(1))
                >= ai.props().getMaxMessagesPerHour()) {
            throw new BadRequestException("Bạn hỏi hơi nhiều rồi, thử lại sau ít phút hoặc hỏi nhân viên giúp mình nhé");
        }
        Long customerId = CurrentUser.customerId();
        List<ChatMessage> history = messageRepository.findBySessionCodeOrderByIdAsc(session);
        messageRepository.save(ChatMessage.builder().sessionCode(session).customerId(customerId).role("USER").content(text).build());

        Map<Long, MenuResponse.MenuCoffee> menu = menuById();
        // câu hỏi khớp chắc một câu hỏi thường gặp: trả lời luôn câu đã soạn (giống nhau mỗi lần, không tốn token);
        // câu có mã đơn để AI / luật tra đơn xử lý
        Answer a = null;
        boolean faqFirst = false;
        if (!ORDER_CODE.matcher(text).find()) {
            FaqMatch fm = matchFaq(text);
            if (fm != null && fm.score() >= FAQ_FIRST_SCORE) {
                a = faqAnswer(fm.faq());
                faqFirst = true;
            }
        }
        boolean usedAi = false;
        if (a == null && ai.enabled()) {
            try {
                a = answerWithAi(history, text, menu);
                usedAi = a != null;
            } catch (Exception e) {
                log.warn("Chatbot AI lỗi, chuyển sang chế độ FAQ: {}", e.getMessage());
            }
        }
        if (a == null) a = answerWithRules(text, menu);

        ChatMessage bot = messageRepository.save(ChatMessage.builder().sessionCode(session).customerId(customerId).role("BOT")
                .content(a.text).source(a.source).faqId(a.faqId).orderCode(a.orderCode)
                .coffeeIds(a.coffeeIds.isEmpty() ? null : a.coffeeIds.stream().map(String::valueOf).collect(Collectors.joining(",")))
                .inputTokens(a.inputTokens).outputTokens(a.outputTokens).build());
        if (a.faqId != null) faqRepository.hit(a.faqId);
        return new ChatReply(session, usedAi || (faqFirst && ai.enabled()) ? "AI" : "FAQ", item(bot, menu));
    }

    @Transactional(readOnly = true)
    public ChatHistory history(String sessionCode) {
        Map<Long, MenuResponse.MenuCoffee> menu = menuById();
        List<ChatItem> items = sessionCode == null ? List.of()
                : messageRepository.findBySessionCodeOrderByIdAsc(sessionCode).stream().map(m -> item(m, menu)).toList();
        return new ChatHistory(sessionCode, ai.enabled() ? "AI" : "FAQ", items, suggestions());
    }

    @Transactional
    public void clear(String sessionCode) {
        if (sessionCode != null && !sessionCode.isBlank()) messageRepository.softDeleteSession(sessionCode);
    }

    /** câu hỏi gợi ý hiện dưới khung chat */
    private List<String> suggestions() {
        List<String> out = new ArrayList<>(List.of("Gợi ý cho mình một món ít đắng", "Tra cứu đơn hàng của tôi"));
        faqRepository.findByActiveTrueOrderBySortOrderAscIdAsc().stream().sorted(Comparator.comparingInt(ChatbotFaq::getHitCount).reversed())
                .limit(2).forEach(f -> out.add(f.getQuestion()));
        return out;
    }

    // ---- AI ----------------------------------------------------------------------------------------

    private Answer answerWithAi(List<ChatMessage> history, String text, Map<Long, MenuResponse.MenuCoffee> menu) {
        Answer a = new Answer();
        List<ClaudeChatGateway.Turn> turns = history.stream()
                .skip(Math.max(0, history.size() - ai.props().getHistoryMessages()))
                .map(m -> new ClaudeChatGateway.Turn("USER".equals(m.getRole()), m.getContent())).toList();
        // lịch sử phải bắt đầu bằng tin của khách
        List<ClaudeChatGateway.Turn> clean = new ArrayList<>(turns);
        while (!clean.isEmpty() && !clean.get(0).user()) clean.remove(0);

        List<Tool> tools = List.of(
                ClaudeChatGateway.tool("tra_cuu_don", "Tra cứu trạng thái một đơn hàng của Coffeeholic theo mã đơn (dạng CH + 6 số + 4 ký tự, ví dụ CH261130B9N2).",
                        Map.of("ma_don", Map.of("type", "string", "description", "Mã đơn khách cung cấp")), List.of("ma_don")),
                ClaudeChatGateway.tool("goi_y_mon", "Hiển thị thẻ món (ảnh, giá, nút thêm vào giỏ) cho khách. Gọi khi bạn gợi ý món cụ thể; chỉ dùng id có trong thực đơn và đang bán.",
                        Map.of("coffee_ids", Map.of("type", "array", "items", Map.of("type", "integer"), "maxItems", 4,
                                "description", "id các món muốn gợi ý, tối đa 4")), List.of("coffee_ids")));

        ClaudeChatGateway.Reply r = ai.chat(systemPrompt(menu), clean, text, tools, (name, input) -> switch (name) {
            case "tra_cuu_don" -> {
                OrderLookup o = lookupOrder(String.valueOf(input.getOrDefault("ma_don", "")));
                if (o.card != null) a.orderCode = o.card.orderCode();
                yield o.forModel;
            }
            case "goi_y_mon" -> {
                List<Long> ids = new ArrayList<>();
                if (input.get("coffee_ids") instanceof List<?> l) {
                    for (Object v : l) if (v instanceof Number n && menu.containsKey(n.longValue())) ids.add(n.longValue());
                }
                ids.stream().filter(id -> !a.coffeeIds.contains(id)).limit(4 - a.coffeeIds.size()).forEach(a.coffeeIds::add);
                yield ids.isEmpty() ? "Không có id hợp lệ trong thực đơn." : "Đã hiển thị thẻ " + ids.size() + " món cho khách.";
            }
            default -> "Không có công cụ này.";
        });
        if (r.refused() || r.text() == null || r.text().isBlank()) return null;
        a.text = r.text();
        a.source = "AI";
        a.inputTokens = (int) r.inputTokens();
        a.outputTokens = (int) r.outputTokens();
        return a;
    }

    /** hướng dẫn + dữ liệu của quán; cố định giữa các tin (trừ khi đổi thực đơn / FAQ) để cache được */
    private String systemPrompt(Map<Long, MenuResponse.MenuCoffee> menu) {
        var s = deliveryFeeService.settings();
        StringBuilder sb = new StringBuilder("""
                Bạn là trợ lý chat của quán cà phê Coffeeholic, trả lời khách trên website bằng tiếng Việt, thân thiện, ngắn gọn \
                (thường 1-3 câu, tối đa vài gạch đầu dòng). Xưng "mình", gọi khách là "bạn".
                Quán chỉ bán cà phê pha sẵn theo thực đơn dưới đây (mỗi món một cỡ, không topping); khách có thể ghi chú cho từng món.
                Khách đặt tại quầy, quét QR trên bàn, hoặc đặt online (uống tại bàn, mang về, giao hàng).
                Quy tắc:
                - Chỉ trả lời dựa trên thông tin trong tin nhắn này (thực đơn, câu hỏi thường gặp, thông tin quán) và kết quả công cụ. \
                Không bịa giá, món, khuyến mãi hay chính sách; không biết thì nói chưa có thông tin và mời khách hỏi nhân viên.
                - Khi gợi ý món cụ thể, gọi công cụ goi_y_mon với id món (chỉ món "đang bán") để khách thấy thẻ món và thêm vào giỏ.
                - Khách hỏi về đơn hàng mà có mã đơn: gọi tra_cuu_don. Chưa có mã thì hỏi mã đơn (in trên trang theo dõi đơn / email).
                - Từ chối nhẹ nhàng các yêu cầu không liên quan tới quán.
                - Khung chat chỉ hiển thị chữ thường: không dùng markdown (không **, #, bảng); liệt kê thì mỗi dòng bắt đầu bằng "• ".
                - Khi gợi ý món, nêu tên món và lý do ngắn trong câu trả lời (thẻ món chỉ để khách bấm thêm vào giỏ).
                - Không dán đường link: thẻ món / thẻ đơn hàng đã có nút mở.
                """);
        sb.append("\n# Thông tin quán\n");
        if (s.shopAddress() != null) sb.append("Địa chỉ: ").append(s.shopAddress()).append('\n');
        sb.append("Giờ mở cửa: ").append(s.openTime() == null ? "cả ngày" : s.openTime() + " - " + s.closeTime()).append('\n');
        sb.append("Trang thực đơn: ").append(siteUrl).append("/menu\n");

        sb.append("\n# Thực đơn (id | tên | giá | trạng thái | mô tả)\n");
        for (var c : coffeeService.menu().categories()) {
            sb.append("## ").append(c.name()).append('\n');
            for (var m : c.coffees()) {
                sb.append(m.id()).append(" | ").append(m.name()).append(" | ").append(money(m.price()));
                if (m.salePrice() != null && m.salePrice().compareTo(m.price()) < 0) {
                    sb.append(" (đang giảm còn ").append(money(m.salePrice())).append(m.promotionName() == null ? "" : " - " + m.promotionName()).append(')');
                }
                sb.append(" | ").append(m.available() ? "đang bán" : "tạm hết").append(" | ")
                        .append(m.description() == null ? "" : m.description()).append('\n');
            }
        }
        sb.append("\n# Câu hỏi thường gặp\n");
        for (ChatbotFaq f : faqRepository.findByActiveTrueOrderBySortOrderAscIdAsc()) {
            sb.append("H: ").append(f.getQuestion()).append("\nĐ: ").append(f.getAnswer()).append("\n\n");
        }
        return sb.toString();
    }

    // ---- chế độ FAQ (không AI) ----------------------------------------------------------------------

    private Answer answerWithRules(String text, Map<Long, MenuResponse.MenuCoffee> menu) {
        Answer a = new Answer();
        String q = fold(text);

        // 1. mã đơn
        Matcher m = ORDER_CODE.matcher(text);
        if (m.find()) {
            OrderLookup o = lookupOrder(m.group(1));
            a.text = o.forCustomer;
            a.source = "ORDER";
            if (o.card != null) a.orderCode = o.card.orderCode();
            return a;
        }
        if (q.matches(".*\\b(tra cuu|kiem tra|don hang|don cua toi|don toi)\\b.*")) {
            a.text = "Bạn gửi giúp mình mã đơn (dạng CH261130B9N2, có trên trang theo dõi đơn hoặc email xác nhận) để mình tra nhé.";
            a.source = "ORDER";
            return a;
        }

        // 2. câu hỏi thường gặp
        FaqMatch fm = matchFaq(text);
        if (fm != null && fm.score() >= 3) return faqAnswer(fm.faq());

        Set<String> words = words(q);
        words.removeIf(w -> w.length() < 3 || STOP.contains(w));
        // 3. món: khớp tên / mô tả; hỏi gợi ý chung thì đưa món đang bán
        List<MenuResponse.MenuCoffee> available = menu.values().stream().filter(MenuResponse.MenuCoffee::available).toList();
        List<MenuResponse.MenuCoffee> hits = available.stream().filter(c -> {
            String name = fold(c.name());
            if (q.contains(name)) return true;
            String desc = fold(c.name() + " " + (c.description() == null ? "" : c.description()));
            return words.stream().filter(w -> w.length() >= 3 && !STOP.contains(w)).anyMatch(desc::contains);
        }).limit(4).toList();
        boolean askMenu = q.matches(".*\\b(goi y|nen uong|mon nao|uong gi|menu|thuc don|ngon|best|recommend|co mon)\\b.*");
        if (!hits.isEmpty() || askMenu) {
            List<MenuResponse.MenuCoffee> show = hits.isEmpty() ? available.stream().limit(4).toList() : hits;
            a.text = (hits.isEmpty() ? "Bạn tham khảo vài món đang bán của quán nhé:" : "Mình tìm được các món này:") + "\n"
                    + show.stream().map(c -> "• " + c.name() + " – " + money(c.salePrice() != null ? c.salePrice() : c.price()))
                    .collect(Collectors.joining("\n"));
            a.source = "MENU";
            show.forEach(c -> a.coffeeIds.add(c.id()));
            return a;
        }

        if (q.matches("^(xin chao|chao|hello|hi|alo|hey)\\b.*")) {
            a.text = "Chào bạn! Mình là trợ lý của Coffeeholic. Mình có thể gợi ý món, tra cứu đơn hàng hoặc trả lời về giờ mở cửa, giao hàng, thanh toán.";
            a.source = "FAQ";
            return a;
        }
        a.text = "Xin lỗi, mình chưa hiểu câu hỏi. Bạn có thể hỏi về món (vd: \"món nào ít đắng\"), gửi mã đơn để tra cứu, "
                + "hoặc hỏi giờ mở cửa, giao hàng, thanh toán. Cần gấp thì bạn hỏi nhân viên tại quầy giúp mình nhé.";
        a.source = "FALLBACK";
        return a;
    }

    /** điểm tối thiểu để trả lời bằng câu hỏi thường gặp ngay cả khi có AI: một từ khóa (3) + ít nhất một từ của câu hỏi mẫu */
    static final int FAQ_FIRST_SCORE = 4;

    record FaqMatch(ChatbotFaq faq, int score) {
    }

    /**
     * Câu hỏi thường gặp khớp nhất: điểm = từ khóa khớp (×3) + từ (có nghĩa) trong câu hỏi mẫu khớp.
     * Từ khóa so cả có dấu lẫn bỏ dấu, nhưng từ khóa ngắn (≤ 3 ký tự sau khi bỏ dấu, vd "thẻ") chỉ khớp khi
     * đúng dấu — tránh "thế nào" khớp nhầm "thẻ".
     */
    FaqMatch matchFaq(String text) {
        String q = fold(text);
        Set<String> words = words(q);
        words.removeIf(w -> w.length() < 3 || STOP.contains(w));
        String accented = " " + lowerKeepAccents(text) + " ";
        ChatbotFaq best = null;
        int bestScore = 0;
        for (ChatbotFaq f : faqRepository.findByActiveTrueOrderBySortOrderAscIdAsc()) {
            int score = 0;
            if (f.getKeywords() != null) {
                for (String k : f.getKeywords().split(",")) {
                    String kk = fold(k.trim());
                    if (kk.length() < 2) continue;
                    boolean exact = accented.contains(" " + lowerKeepAccents(k) + " ");
                    boolean loose = kk.length() >= 4 && (" " + q + " ").contains(" " + kk + " ");
                    if (exact || loose) score += 3;
                }
            }
            Set<String> fw = words(fold(f.getQuestion()));
            fw.retainAll(words);
            score += fw.size();
            if (score > bestScore) {
                bestScore = score;
                best = f;
            }
        }
        return best == null ? null : new FaqMatch(best, bestScore);
    }

    private static Answer faqAnswer(ChatbotFaq f) {
        Answer a = new Answer();
        a.text = f.getAnswer();
        a.source = "FAQ";
        a.faqId = f.getId();
        return a;
    }

    private static final Set<String> STOP = Set.of("cho", "minh", "toi", "ban", "mot", "nao", "khong", "co", "gi", "the",
            "duoc", "nhe", "voi", "cua", "quan", "mon", "uong", "can", "muon", "hay", "lam", "nhung", "cac", "la", "va", "ca", "phe",
            "nay", "hom", "sao", "khi", "bao", "nhieu", "thi", "con", "dang", "roi", "nhu", "vay", "giup", "xin", "hoi");

    // ---- dùng chung -----------------------------------------------------------------------------------

    private record OrderLookup(String forModel, String forCustomer, OrderCard card) {
    }

    private OrderLookup lookupOrder(String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase();
        OrderResponse o;
        try {
            o = orderService.findByCode(code);
        } catch (Exception e) {
            String msg = "Không tìm thấy đơn " + code + ". Bạn kiểm tra lại mã đơn giúp mình nhé.";
            return new OrderLookup(msg, msg, null);
        }
        String status = STATUS_TEXT.getOrDefault(o.status(), o.status().name());
        String items = o.items().stream().map(i -> i.quantity() + "× " + i.coffeeName()).collect(Collectors.joining(", "));
        OrderCard card = new OrderCard(o.orderCode(), o.status().name(), status, o.totalAmount(), items);
        String forModel = "Đơn " + o.orderCode() + ": trạng thái " + status + "; món: " + items + "; tổng " + money(o.totalAmount())
                + "; đặt lúc " + o.orderedAt() + (o.pickupTime() != null ? "; hẹn " + o.pickupTime() : "")
                + (o.cancelReason() != null ? "; lý do hủy: " + o.cancelReason() : "")
                + ". Link theo dõi: " + siteUrl + "/order/" + o.orderCode();
        String forCustomer = "Đơn " + o.orderCode() + " hiện: " + status + ".\nMón: " + items + " · Tổng " + money(o.totalAmount())
                + (o.cancelReason() != null ? "\nLý do: " + o.cancelReason() : "");
        return new OrderLookup(forModel, forCustomer, card);
    }

    private Map<Long, MenuResponse.MenuCoffee> menuById() {
        Map<Long, MenuResponse.MenuCoffee> out = new LinkedHashMap<>();
        coffeeService.menu().categories().forEach(c -> c.coffees().forEach(m -> out.put(m.id(), m)));
        return out;
    }

    private ChatItem item(ChatMessage m, Map<Long, MenuResponse.MenuCoffee> menu) {
        List<CoffeeCard> coffees = com.coffeeshop.dto.response.ChatbotDtos.ids(m.getCoffeeIds()).stream().map(menu::get).filter(Objects::nonNull)
                .map(c -> new CoffeeCard(c.id(), c.name(), c.imageUrl(), c.price(), c.salePrice(), c.available())).toList();
        OrderCard order = null;
        if (m.getOrderCode() != null) order = lookupOrder(m.getOrderCode()).card;
        return new ChatItem(m.getId(), m.getRole(), m.getContent(), m.getSource(), m.getCreatedAt(), coffees, order, m.getRating());
    }

    private static String newSession() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static String fold(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    /** chữ thường, giữ dấu, bỏ ký tự đặc biệt */
    private static String lowerKeepAccents(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFC).toLowerCase()
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static Set<String> words(String folded) {
        return new HashSet<>(Arrays.asList(folded.split(" ")));
    }

    private static String money(BigDecimal v) {
        return v == null ? "" : NumberFormat.getInstance(new Locale("vi", "VN")).format(v) + "đ";
    }

    private static final class Answer {
        String text;
        String source;
        Long faqId;
        String orderCode;
        final List<Long> coffeeIds = new ArrayList<>();
        Integer inputTokens;
        Integer outputTokens;
    }

    // ==== quản lý ======================================================================================

    @Transactional(readOnly = true)
    public List<FaqResponse> faqs() {
        return faqRepository.findAllByOrderBySortOrderAscIdAsc().stream().map(FaqResponse::from).toList();
    }

    @Transactional
    public FaqResponse saveFaq(Long id, FaqRequest r) {
        if (r.question() == null || r.question().isBlank()) throw new BadRequestException("Nhập câu hỏi");
        if (r.answer() == null || r.answer().isBlank()) throw new BadRequestException("Nhập câu trả lời");
        ChatbotFaq f = id == null ? new ChatbotFaq()
                : faqRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + id));
        f.setQuestion(r.question().trim());
        f.setAnswer(r.answer().trim());
        f.setKeywords(r.keywords() == null || r.keywords().isBlank() ? null : r.keywords().trim());
        f.setCategory(r.category() == null || r.category().isBlank() ? null : r.category().trim());
        if (r.active() != null) f.setActive(r.active());
        else if (id == null) f.setActive(true);
        if (r.sortOrder() != null) f.setSortOrder(r.sortOrder());
        return FaqResponse.from(faqRepository.save(f));
    }

    @Transactional
    public void deleteFaq(Long id) {
        faqRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + id)).softDelete();
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> conversations(LocalDate from, LocalDate to, String keyword, boolean flaggedOnly) {
        Map<String, List<ChatMessage>> bySession = new LinkedHashMap<>();
        for (ChatMessage m : messageRepository.findByCreatedAtBetweenOrderByIdAsc(from.atStartOfDay(), to.plusDays(1).atStartOfDay())) {
            bySession.computeIfAbsent(m.getSessionCode(), k -> new ArrayList<>()).add(m);
        }
        Set<Long> customerIds = bySession.values().stream().flatMap(List::stream).map(ChatMessage::getCustomerId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = customerRepository.findAllById(customerIds).stream()
                .collect(Collectors.toMap(Customer::getId, c -> c.getFullName() == null ? c.getPhone() : c.getFullName()));
        String kw = keyword == null ? "" : fold(keyword);
        List<ConversationSummary> out = new ArrayList<>();
        bySession.forEach((session, msgs) -> {
            int flagged = (int) msgs.stream().filter(ChatMessage::isFlagged).count();
            if (flaggedOnly && flagged == 0) return;
            if (!kw.isEmpty() && msgs.stream().noneMatch(m -> fold(m.getContent()).contains(kw))) return;
            Long customerId = msgs.stream().map(ChatMessage::getCustomerId).filter(Objects::nonNull).findFirst().orElse(null);
            Map<String, Integer> sources = new TreeMap<>();
            msgs.stream().filter(m -> m.getSource() != null).forEach(m -> sources.merge(m.getSource(), 1, Integer::sum));
            out.add(new ConversationSummary(session, customerId, customerId == null ? null : names.get(customerId),
                    msgs.get(0).getCreatedAt(), msgs.get(msgs.size() - 1).getCreatedAt(),
                    (int) msgs.stream().filter(m -> "USER".equals(m.getRole())).count(),
                    (int) msgs.stream().filter(m -> "BOT".equals(m.getRole())).count(),
                    msgs.stream().filter(m -> "USER".equals(m.getRole())).map(ChatMessage::getContent).findFirst().orElse(""),
                    flagged, sources));
        });
        out.sort(Comparator.comparing(ConversationSummary::lastAt).reversed());
        return out;
    }

    @Transactional(readOnly = true)
    public List<MessageResponse> conversation(String sessionCode) {
        return messageRepository.findBySessionCodeOrderByIdAsc(sessionCode).stream().map(MessageResponse::from).toList();
    }

    @Transactional
    public MessageResponse flag(Long id, FlagRequest r) {
        ChatMessage m = messageRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin: " + id));
        if (!"BOT".equals(m.getRole())) throw new BadRequestException("Chỉ đánh dấu câu trả lời của bot");
        m.setFlagged(r.flagged() == null || r.flagged());
        m.setFlagNote(m.isFlagged() && r.note() != null && !r.note().isBlank() ? r.note().trim() : null);
        return MessageResponse.from(m);
    }

    @Transactional(readOnly = true)
    public Stats stats(LocalDate from, LocalDate to) {
        List<ChatMessage> msgs = messageRepository.findByCreatedAtBetweenOrderByIdAsc(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        List<ChatMessage> bots = msgs.stream().filter(m -> "BOT".equals(m.getRole())).toList();
        List<ChatMessage> users = msgs.stream().filter(m -> "USER".equals(m.getRole())).toList();
        Map<String, Long> bySource = new TreeMap<>();
        bots.forEach(m -> bySource.merge(m.getSource() == null ? "FALLBACK" : m.getSource(), 1L, Long::sum));
        long fallback = bySource.getOrDefault("FALLBACK", 0L);
        long in = bots.stream().mapToLong(m -> m.getInputTokens() == null ? 0 : m.getInputTokens()).sum();
        long out = bots.stream().mapToLong(m -> m.getOutputTokens() == null ? 0 : m.getOutputTokens()).sum();

        Map<Long, String> faqNames = faqRepository.findAll().stream().collect(Collectors.toMap(ChatbotFaq::getId, ChatbotFaq::getQuestion));
        List<Count> topFaqs = bots.stream().filter(m -> m.getFaqId() != null)
                .collect(Collectors.groupingBy(ChatMessage::getFaqId, Collectors.counting())).entrySet().stream()
                .sorted(Map.Entry.<Long, Long>comparingByValue().reversed()).limit(5)
                .map(e -> new Count(faqNames.getOrDefault(e.getKey(), "#" + e.getKey()), e.getValue())).toList();
        // câu hỏi hay gặp: gộp theo nội dung đã bỏ dấu / chữ thường
        Map<String, String> sample = new HashMap<>();
        Map<String, Long> freq = new HashMap<>();
        for (ChatMessage u : users) {
            String key = fold(u.getContent());
            if (key.isEmpty()) continue;
            sample.putIfAbsent(key, u.getContent());
            freq.merge(key, 1L, Long::sum);
        }
        List<Count> topQuestions = freq.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(8)
                .map(e -> new Count(sample.get(e.getKey()), e.getValue())).toList();
        long[] hours = new long[24];
        users.forEach(u -> hours[u.getCreatedAt().getHour()]++);
        List<Count> byHour = new ArrayList<>();
        for (int h = 0; h < 24; h++) byHour.add(new Count(h + "h", hours[h]));

        // chuyển đổi: câu trả lời có gợi ý món → khách thêm vào giỏ → giỏ đó thành đơn (đơn không hủy)
        List<ChatMessage> suggested = bots.stream().filter(m -> m.getCoffeeIds() != null && !m.getCoffeeIds().isBlank()).toList();
        List<ChatMessage> added = suggested.stream().filter(ChatMessage::isAddedToCart).toList();
        Set<String> carts = added.stream().map(ChatMessage::getCartCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> ordered = carts.isEmpty() ? Set.of() : new HashSet<>(messageRepository.orderedCartCodes(carts));
        long orderedMsgs = added.stream().filter(m -> m.getCartCode() != null && ordered.contains(m.getCartCode())).count();

        return new Stats(ai.enabled() ? "AI" : "FAQ", ai.props().getModel(),
                msgs.stream().map(ChatMessage::getSessionCode).distinct().count(), users.size(), bots.size(), bySource,
                bots.isEmpty() ? 0 : Math.round((bots.size() - fallback) * 1000.0 / bots.size()) / 10.0,
                bots.stream().filter(ChatMessage::isFlagged).count(),
                bots.stream().mapToLong(m -> com.coffeeshop.dto.response.ChatbotDtos.ids(m.getCoffeeIds()).size()).sum(),
                bots.stream().filter(m -> m.getOrderCode() != null).count(),
                bots.stream().filter(m -> m.getRating() != null && m.getRating() > 0).count(),
                bots.stream().filter(m -> m.getRating() != null && m.getRating() < 0).count(),
                suggested.size(), added.size(), orderedMsgs,
                suggested.isEmpty() ? 0 : Math.round(orderedMsgs * 1000.0 / suggested.size()) / 10.0,
                in, out, Math.round((in * PRICE_IN + out * PRICE_OUT) / 1_000_000 * 10000) / 10000.0,
                topFaqs, topQuestions, byHour);
    }

    // ---- khách đánh giá / thêm món từ chat --------------------------------------------------------

    private ChatMessage botMessageOf(String sessionCode, Long id) {
        ChatMessage m = messageRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin: " + id));
        if (!"BOT".equals(m.getRole()) || sessionCode == null || !sessionCode.equals(m.getSessionCode())) {
            throw new BadRequestException("Tin không thuộc cuộc chat này");
        }
        return m;
    }

    /** khách 👍 / 👎 câu trả lời; 👎 đưa câu hỏi vào danh sách gợi ý FAQ ở lần chạy job tới */
    @Transactional
    public void rate(Long id, RatingRequest r) {
        ChatMessage m = botMessageOf(r.sessionCode(), id);
        if (r.rating() != null && r.rating() != 1 && r.rating() != -1) throw new BadRequestException("Đánh giá không hợp lệ");
        m.setRating(r.rating());
    }

    @Transactional
    public void addedToCart(Long id, AddedRequest r) {
        ChatMessage m = botMessageOf(r.sessionCode(), id);
        m.setAddedToCart(true);
        if (r.cartCode() != null && r.cartCode().matches("[A-Za-z0-9-]{8,40}")) m.setCartCode(r.cartCode());
    }

    // ---- gợi ý câu hỏi thường gặp (job đêm) ----------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SuggestionResponse> faqSuggestions() {
        return suggestionRepository.findByStatusOrderByAskCountDescLastAskedDesc("PENDING").stream().map(SuggestionResponse::from).toList();
    }

    /** thêm gợi ý thành câu hỏi thường gặp (quản lý nhập câu trả lời) */
    @Transactional
    public FaqResponse acceptSuggestion(Long id, FaqRequest r) {
        ChatbotFaqSuggestion s = suggestionRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gợi ý: " + id));
        FaqResponse faq = saveFaq(null, new FaqRequest(r.question() == null || r.question().isBlank() ? s.getQuestion() : r.question(),
                r.answer(), r.keywords(), r.category(), true, r.sortOrder()));
        s.setStatus("ADDED");
        s.setFaqId(faq.id());
        return faq;
    }

    @Transactional
    public void ignoreSuggestion(Long id) {
        suggestionRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gợi ý: " + id)).setStatus("IGNORED");
    }

    /**
     * Job đêm (2:15): gom câu khách hỏi trong {@code days} ngày gần nhất mà bot trả lời "chưa hiểu", bị quản lý đánh dấu sai
     * hoặc khách 👎 thành danh sách gợi ý (câu giống nhau gộp một, đếm số lần hỏi); dọn hội thoại cũ hơn hạn lưu.
     */
    @Scheduled(cron = "${app.chatbot.job-cron:0 15 2 * * *}")
    @Transactional
    public JobResult nightlyJob() {
        return runJob(7);
    }

    @Transactional
    public JobResult runJob(int days) {
        List<ChatMessage> msgs = messageRepository.findByCreatedAtBetweenOrderByIdAsc(LocalDate.now().minusDays(days).atStartOfDay(), LocalDateTime.now());
        Map<String, List<ChatMessage>> bySession = msgs.stream().collect(Collectors.groupingBy(ChatMessage::getSessionCode, LinkedHashMap::new, Collectors.toList()));
        int created = 0, updated = 0;
        for (List<ChatMessage> conv : bySession.values()) {
            for (int i = 0; i + 1 < conv.size(); i++) {
                ChatMessage q = conv.get(i), a = conv.get(i + 1);
                if (!"USER".equals(q.getRole()) || !"BOT".equals(a.getRole())) continue;
                String reason = "FALLBACK".equals(a.getSource()) ? "FALLBACK" : a.isFlagged() ? "FLAGGED"
                        : a.getRating() != null && a.getRating() < 0 ? "DISLIKED" : null;
                if (reason == null) continue;
                String key = fold(q.getContent());
                if (key.length() < 3) continue;
                key = key.substring(0, Math.min(500, key.length()));
                var existing = suggestionRepository.findByQuestionKey(key);
                if (existing.isPresent()) {
                    ChatbotFaqSuggestion s = existing.get();
                    // mỗi câu hỏi chỉ đếm một lần dù job chạy lại
                    if (!q.getCreatedAt().isAfter(s.getLastAsked())) continue;
                    s.setAskCount(s.getAskCount() + 1);
                    s.setLastAsked(q.getCreatedAt());
                    if ("IGNORED".equals(s.getStatus()) && s.getAskCount() >= 3) s.setStatus("PENDING"); // hỏi lại nhiều: đưa lại
                    updated++;
                } else {
                    suggestionRepository.save(ChatbotFaqSuggestion.builder().question(q.getContent().substring(0, Math.min(500, q.getContent().length())))
                            .questionKey(key).askCount(1).reason(reason).firstAsked(q.getCreatedAt()).lastAsked(q.getCreatedAt())
                            .status("PENDING").build());
                    created++;
                }
            }
        }
        int deleted = messageRepository.softDeleteBefore(LocalDate.now().minusDays(ai.props().getRetentionDays()).atStartOfDay());
        log.info("Chatbot job: {} gợi ý mới, {} cập nhật, {} tin cũ đã dọn", created, updated, deleted);
        return new JobResult(created, updated, deleted);
    }

    // ---- xuất Excel ---------------------------------------------------------------------------------

    /** các tin trong khoảng ngày kèm tên khách — cho file Excel lịch sử hội thoại */
    @Transactional(readOnly = true)
    public List<Object[]> exportRows(LocalDate from, LocalDate to) {
        List<ChatMessage> msgs = messageRepository.findByCreatedAtBetweenOrderByIdAsc(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        Set<Long> ids = msgs.stream().map(ChatMessage::getCustomerId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = customerRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Customer::getId, c -> c.getFullName() == null ? c.getPhone() : c.getFullName()));
        Map<String, Integer> sessionNo = new LinkedHashMap<>();
        List<Object[]> rows = new ArrayList<>();
        for (ChatMessage m : msgs) {
            int no = sessionNo.computeIfAbsent(m.getSessionCode(), k -> sessionNo.size() + 1);
            rows.add(new Object[]{m.getCreatedAt(), no, m.getCustomerId() == null ? "Khách vãng lai" : names.getOrDefault(m.getCustomerId(), ""),
                    "USER".equals(m.getRole()) ? "Khách" : "Bot", m.getContent(),
                    m.getSource() == null ? "" : m.getSource(),
                    m.getRating() == null ? "" : m.getRating() > 0 ? "Hữu ích" : "Chưa hữu ích",
                    m.isFlagged() ? "Sai" + (m.getFlagNote() == null ? "" : ": " + m.getFlagNote()) : "",
                    m.isAddedToCart() ? "Có" : ""});
        }
        return rows;
    }
}
