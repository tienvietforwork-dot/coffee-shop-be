package com.coffeeshop.service;

import com.coffeeshop.entity.NotificationMessage;
import com.coffeeshop.entity.NotificationTemplate;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.repository.NotificationMessageRepository;
import com.coffeeshop.repository.NotificationTemplateRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** Gửi Zalo (eSMS) và SMS (điện thoại Android) thật, với hai nhà cung cấp giả lập trên máy: đúng định dạng, chuyển kênh, không gửi trùng. */
@SpringBootTest(properties = {"app.notify.send-ms=3600000", "app.notify.status-ms=3600000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhoneNotificationTest {

    record Call(String path, String auth, JsonNode body) {
    }

    static final ObjectMapper JSON = new ObjectMapper();
    static final List<Call> calls = new CopyOnWriteArrayList<>();
    static volatile String zns;
    static volatile int smsStatus;
    static volatile String smsState;
    static final HttpServer server = start();

    static HttpServer start() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", x -> {
                String path = x.getRequestURI().getPath();
                byte[] in = x.getRequestBody().readAllBytes();
                calls.add(new Call(path, x.getRequestHeaders().getFirst("Authorization"), in.length == 0 ? null : JSON.readTree(in)));
                int code = 200;
                String out;
                if (path.startsWith("/esms/GetTemplate")) {
                    out = """
                            {"CodeResult":"100","ZNSTemplates":[{"TempId":2301,"ZNSTempDetail":[
                              {"Param":"order_code","RequireType":"type_text","Limit":30},{"Param":"amount","RequireType":"type_number","Limit":12},
                              {"Param":"reason","RequireType":"type_text","Limit":30}]}]}""";
                } else if (path.startsWith("/esms/")) {
                    out = zns;
                } else if (x.getRequestMethod().equals("GET")) {
                    out = "{\"state\":\"" + smsState + "\",\"recipients\":[{\"error\":\"RESULT_ERROR_NO_SERVICE\"}]}";
                } else {
                    code = smsStatus;
                    out = "{\"id\":\"x\",\"state\":\"Pending\"}";
                }
                byte[] b = out.getBytes(StandardCharsets.UTF_8);
                x.getResponseHeaders().add("Content-Type", "application/json");
                x.sendResponseHeaders(code, b.length);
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
        r.add("app.notify.smsgate.url", () -> base + "/sms");
        r.add("app.notify.smsgate.username", () -> "u");
        r.add("app.notify.smsgate.password", () -> "p");
        r.add("app.notify.esms.url", () -> base + "/esms");
        r.add("app.notify.esms.mode", () -> "production");
        r.add("app.notify.esms.api-key", () -> "k");
        r.add("app.notify.esms.secret-key", () -> "s");
        r.add("app.notify.esms.oa-id", () -> "oa");
        r.add("app.notify.esms.callback-token", () -> "tok");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired CustomerNotificationService service;
    @Autowired NotificationTemplateRepository templates;
    @Autowired NotificationMessageRepository messages;

    @BeforeEach
    void reset() {
        messages.deleteAll();
        calls.clear();
        zns = "{\"CodeResult\":\"100\",\"SMSID\":\"" + UUID.randomUUID() + "\"}";
        smsStatus = 202;
        smsState = "Delivered";
        template("2301", true);
    }

    void template(String znsId, boolean fallback) {
        templates.save(NotificationTemplate.builder().code("ORDER_CANCELLED").name("Hủy").enabled(true).znsTemplateId(znsId)
                .smsContent("x").smsFallback(fallback).build());
    }

    NotificationMessage queue() {
        return messages.save(NotificationMessage.builder().templateCode("ORDER_CANCELLED").phone("84912345678").status("PENDING")
                .requestId("CH" + UUID.randomUUID().toString().substring(0, 8) + "-ORDER_CANCELLED").content("Don da huy")
                .params("{\"order_code\":\"CH1\",\"amount\":\"125.000đ\",\"reason\":\"\",\"link\":\"l\"}").createdAt(LocalDateTime.now()).build());
    }

    NotificationMessage reload(NotificationMessage m) {
        return messages.findById(m.getId()).orElseThrow();
    }

    List<Call> sms() {
        return calls.stream().filter(c -> c.path().equals("/sms/messages")).toList();
    }

    @Test
    void zaloGetsOnlyTheParamsOfItsTemplate() {
        NotificationMessage m = queue();
        assertThat(service.sendQueued()).isEqualTo(1);
        JsonNode b = calls.stream().filter(c -> c.path().startsWith("/esms/SendZaloMessage_V6")).findFirst().orElseThrow().body();
        assertThat(b.path("Phone").asText()).isEqualTo("0912345678");
        assertThat(b.path("TempData")).hasToString("{\"order_code\":\"CH1\",\"amount\":\"125000\",\"reason\":\"-\"}");
        assertThat(reload(m).getChannel()).isEqualTo("ZNS");
        assertThat(sms()).isEmpty();
    }

    @Test
    void rejectedZaloGoesBySms() {
        zns = "{\"CodeResult\":\"103\",\"ErrorMessage\":\"x\"}";
        NotificationMessage m = queue();
        service.sendQueued();
        assertThat(reload(m).getStatus()).isEqualTo("SENT");
        assertThat(reload(m).getChannel()).isEqualTo("SMS");
        Call c = sms().get(0);
        assertThat(c.auth()).startsWith("Basic ");
        assertThat(c.body().path("phoneNumbers").path(0).asText()).isEqualTo("+84912345678");
        assertThat(c.body().path("textMessage").path("text").asText()).isEqualTo("Don da huy");
        assertThat(c.body().path("id").asText()).hasSize(36);

        service.refreshSmsStatus();
        assertThat(reload(m).getStatus()).isEqualTo("DELIVERED");
    }

    @Test
    void withoutFallbackAZaloErrorStaysAnError() {
        template("2301", false);
        zns = "{\"CodeResult\":\"103\"}";
        NotificationMessage m = queue();
        service.sendQueued();
        service.sendQueued();
        service.sendQueued();
        assertThat(reload(m).getStatus()).isEqualTo("FAILED");
        assertThat(reload(m).getError()).contains("không đủ tiền");
        assertThat(sms()).isEmpty();
    }

    @Test
    void zaloFailureReportedLaterMovesToSms() throws Exception {
        NotificationMessage m = queue();
        service.sendQueued();
        String ref = reload(m).getProviderRef();
        String q = "?SMSID=" + ref + "&SendStatus=5&SendSuccess=0&SendFailed=1&error_info=inactive";
        mvc.perform(get("/api/public/notifications/esms/callback/sai" + q)).andExpect(jsonPath("$.result").value("ignored"));
        assertThat(reload(m).getStatus()).isEqualTo("SENT");
        mvc.perform(get("/api/public/notifications/esms/callback/tok" + q)).andExpect(jsonPath("$.result").value("ok"));
        service.sendQueued();
        assertThat(reload(m).getChannel()).isEqualTo("SMS");
        assertThat(sms()).hasSize(1);
    }

    @Test
    void anUnclearAnswerIsRetriedWithTheSameIdAndAcceptedAsDuplicate() {
        template(null, true);
        smsStatus = 502;
        NotificationMessage m = queue();
        service.sendQueued();
        assertThat(reload(m).getStatus()).isEqualTo("PENDING");
        smsStatus = 409; // lần trước thật ra đã nhận
        service.sendQueued();
        assertThat(reload(m).getStatus()).isEqualTo("SENT");
        assertThat(sms().get(0).body().path("id")).isEqualTo(sms().get(1).body().path("id"));
    }

    @Test
    void thePhoneReportsAFailureAndAResendUsesANewId() throws Exception {
        template(null, true);
        smsState = "Failed";
        NotificationMessage m = queue();
        service.sendQueued();
        service.refreshSmsStatus();
        assertThat(reload(m).getStatus()).isEqualTo("FAILED");
        assertThat(reload(m).getError()).contains("NO_SERVICE");
        Thread.sleep(1100); // mã yêu cầu theo giây
        service.resend(m.getId());
        service.sendQueued();
        assertThat(sms().get(0).body().path("id")).isNotEqualTo(sms().get(1).body().path("id"));
    }

    @Test
    void testMessage() {
        assertThatThrownBy(() -> service.sendTest("0212345678")).isInstanceOf(BadRequestException.class);
        assertThat(service.sendTest("0912 345 678").getStatus()).isEqualTo("SENT");
        smsStatus = 401;
        NotificationMessage bad = service.sendTest("0912345678");
        assertThat(bad.getStatus()).isEqualTo("FAILED");
        assertThat(bad.getError()).contains("username");
        assertThat(service.channels()).isEqualTo(new CustomerNotificationService.Channels(true, "ANDROID", true, false, false));
    }
}
