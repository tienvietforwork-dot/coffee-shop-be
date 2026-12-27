package com.coffeeshop.service;

import com.coffeeshop.entity.*;
import com.coffeeshop.entity.enums.*;
import com.coffeeshop.integration.zalobot.ZaloBotGateway;
import com.coffeeshop.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Khách nối Zalo bằng mã trên trang đơn, nhận tin qua bot (máy chủ Zalo giả lập), không được thì về SMS. */
@SpringBootTest(properties = {"app.notify.send-ms=3600000", "app.notify.status-ms=3600000",
        "app.notify.zalobot.token=1:abc", "app.notify.zalobot.link=https://zalo.me/bot", "app.notify.zalobot.callback-base=https://core.test/"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ZaloBotTest {

    record Call(String path, JsonNode body) {
    }

    static final ObjectMapper JSON = new ObjectMapper();
    static final List<Call> calls = new CopyOnWriteArrayList<>();
    static volatile String botAnswer;
    static final HttpServer server = start();

    static HttpServer start() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", x -> {
                String path = x.getRequestURI().getPath();
                calls.add(new Call(path, JSON.readTree(x.getRequestBody().readAllBytes())));
                byte[] b = (path.startsWith("/bot") ? botAnswer : "{}").getBytes(StandardCharsets.UTF_8);
                x.getResponseHeaders().add("Content-Type", "application/json");
                x.sendResponseHeaders(200, b.length);
                x.getResponseBody().write(b);
                x.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        String base = "http://localhost:" + server.getAddress().getPort();
        r.add("app.notify.zalobot.url", () -> base);
        r.add("app.notify.smsgate.url", () -> base + "/sms");
        r.add("app.notify.smsgate.username", () -> "u");
        r.add("app.notify.smsgate.password", () -> "p");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired CustomerNotificationService service;
    @Autowired ZaloBotService zalo;
    @Autowired ZaloBotGateway gateway;
    @Autowired ZaloBotLinkRepository links;
    @Autowired CustomerRepository customers;
    @Autowired OrderRepository orders;
    @Autowired NotificationTemplateRepository templates;
    @Autowired NotificationMessageRepository messages;

    Order order;
    String chat;

    @BeforeEach
    void setUp() {
        messages.deleteAll();
        links.deleteAll();
        calls.clear();
        botAnswer = "{\"ok\":true,\"result\":{\"message_id\":\"m1\"}}";
        chat = UUID.randomUUID().toString();
        templates.save(NotificationTemplate.builder().code("ORDER_CONFIRMED").name("Xác nhận").enabled(true)
                .smsContent("Đơn {order_code} đã xác nhận").smsFallback(true).build());
        Customer c = customers.save(Customer.builder().fullName("Lan").phone("09" + (10000000 + (int) (Math.random() * 8999999))).build());
        order = order(c, OrderChannel.ONLINE, OrderStatus.PENDING);
    }

    Order order(Customer c, OrderChannel channel, OrderStatus status) {
        return orders.save(Order.builder().orderCode("CH" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()).customer(c)
                .orderType(OrderType.TAKE_AWAY).channel(channel).status(status).subtotal(BigDecimal.TEN).discountAmount(BigDecimal.ZERO)
                .totalAmount(BigDecimal.TEN).build());
    }

    JsonNode info(Order o) throws Exception {
        return JSON.readTree(mvc.perform(post("/api/public/orders/" + o.getOrderCode() + "/zalo-link")).andReturn().getResponse().getContentAsString());
    }

    int say(String secret, String text) throws Exception {
        return mvc.perform(post(ZaloBotService.WEBHOOK).header("X-Bot-Api-Secret-Token", secret).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("event_name", "message.text.received", "message",
                        Map.of("text", text, "chat", Map.of("id", chat, "chat_type", "PRIVATE")))))).andReturn().getResponse().getStatus();
    }

    void say(String text) throws Exception {
        assertThat(say(gateway.webhookSecret(), text)).isEqualTo(200);
    }

    List<String> botTexts() {
        return calls.stream().filter(c -> c.path().equals("/bot1:abc/sendMessage")).map(c -> c.body().path("text").asText()).toList();
    }

    long sms() {
        return calls.stream().filter(c -> c.path().equals("/sms/messages")).count();
    }

    NotificationMessage confirm() {
        service.onOrderStatus(order, OrderStatus.CONFIRMED);
        service.sendQueued();
        return messages.findByRequestId(order.getOrderCode() + "-ORDER_CONFIRMED").orElseThrow();
    }

    @Test
    void customerLinksOnceThenGetsOrderNewsOnZalo() throws Exception {
        String code = info(order).path("code").asText();
        assertThat(code).matches("\\d{6}");
        assertThat(info(order).path("code").asText()).isEqualTo(code); // tải lại trang không đổi mã
        assertThat(say("sai", code)).isEqualTo(403);
        assertThat(info(order).path("linked").asBoolean()).isFalse();

        say(" " + code.substring(0, 3) + " " + code.substring(3));
        assertThat(botTexts().get(0)).contains("đã bật thông báo");
        assertThat(info(order).path("linked").asBoolean()).isTrue();
        assertThat(info(order).hasNonNull("code")).isFalse();

        NotificationMessage m = confirm();
        assertThat(m.getStatus()).isEqualTo("SENT");
        assertThat(m.getChannel()).isEqualTo("ZALO");
        assertThat(botTexts().get(1)).isEqualTo("Đơn " + order.getOrderCode() + " đã xác nhận");
        assertThat(sms()).isZero();

        say("Hủy");
        assertThat(info(order).path("linked").asBoolean()).isFalse();
    }

    @Test
    void unlinkedCustomerStillGetsSms() {
        assertThat(confirm().getChannel()).isEqualTo("SMS");
        assertThat(botTexts()).isEmpty();
    }

    @Test
    void blockedBotFallsBackToSmsAndUnlinks() throws Exception {
        say(info(order).path("code").asText());
        botAnswer = "{\"ok\":false,\"error_code\":422,\"description\":\"x\"}";
        assertThat(confirm().getChannel()).isEqualTo("SMS");
        assertThat(sms()).isEqualTo(1);
        assertThat(info(order).path("linked").asBoolean()).isFalse();
    }

    @Test
    void usedUpQuotaFallsBackToSmsButKeepsTheLink() throws Exception {
        say(info(order).path("code").asText());
        botAnswer = "{\"ok\":false,\"error_code\":429}";
        assertThat(confirm().getChannel()).isEqualTo("SMS");
        assertThat(info(order).path("linked").asBoolean()).isTrue();
    }

    @Test
    void expiredAndGuessedCodesDoNotLink() throws Exception {
        String code = info(order).path("code").asText();
        ZaloBotLink l = links.findByCode(code).orElseThrow();
        l.setCodeExpiresAt(LocalDateTime.now().minusMinutes(1));
        links.save(l);
        say(code);
        assertThat(botTexts().get(0)).contains("hết hạn");
        for (int i = 0; i < 10; i++) say("000000");
        assertThat(botTexts()).hasSize(8); // rồi im lặng, kể cả khi đoán trúng
        say(info(order).path("code").asText());
        assertThat(info(order).path("linked").asBoolean()).isFalse();
    }

    @Test
    void onlyActiveQrAndOnlineOrdersOfferZalo() throws Exception {
        assertThat(info(order(order.getCustomer(), OrderChannel.COUNTER, OrderStatus.PENDING)).path("available").asBoolean()).isFalse();
        assertThat(info(order(order.getCustomer(), OrderChannel.ONLINE, OrderStatus.COMPLETED)).path("available").asBoolean()).isFalse();
    }

    @Test
    void webhookIsRegisteredWithTheSecret() {
        zalo.registerWebhook();
        Call c = calls.stream().filter(x -> x.path().endsWith("/setWebhook")).findFirst().orElseThrow();
        assertThat(c.body().path("url").asText()).isEqualTo("https://core.test" + ZaloBotService.WEBHOOK);
        assertThat(c.body().path("secret_token").asText()).isEqualTo(gateway.webhookSecret()).hasSize(64);
    }
}
