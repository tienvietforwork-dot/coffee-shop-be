package com.coffeeshop.integration.smsgate;

import com.coffeeshop.integration.SendResult;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SMS thật bằng SIM của quán: app "SMS Gateway for Android" (docs.sms-gate.app) trên một điện thoại Android, gọi qua máy chủ
 * api.sms-gate.app. Không cần brandname hay duyệt mẫu; khách thấy số điện thoại của SIM. Có username + password (app hiện ở
 * tab Home) là gửi thật.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SmsGateGateway {

    /** đánh dấu trong provider_ref để job biết tin nào hỏi trạng thái ở đây */
    public static final String REF = "AND-";

    private final Props props;
    private final RestClient http = RestClient.builder().requestFactory(timeouts()).build();

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.notify.smsgate")
    public static class Props {
        private String url = "https://api.sms-gate.app/3rdparty/v1";
        private String username = "";
        private String password = "";
        /** khe SIM 1-3; null: SIM mặc định của máy */
        private Integer simNumber;
        /** điện thoại tắt / mất mạng quá lâu thì bỏ, không gửi tin đơn đã cũ */
        private int ttlSeconds = 3600;
    }

    public boolean live() {
        return !props.getUsername().isBlank() && !props.getPassword().isBlank();
    }

    /** {@code phone}: 84xxxxxxxxx */
    public SendResult send(String phone, String content, String requestId) {
        // mã tin tối đa 36 ký tự; cùng requestId ra cùng mã nên gửi lại không bị trùng (409)
        String id = UUID.nameUUIDFromBytes(requestId.getBytes(StandardCharsets.UTF_8)).toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("textMessage", Map.of("text", content));
        body.put("phoneNumbers", List.of("+" + phone));
        body.put("withDeliveryReport", true);
        body.put("ttl", props.getTtlSeconds());
        if (props.getSimNumber() != null) body.put("simNumber", props.getSimNumber());
        try {
            http.post().uri(props.getUrl() + "/messages").headers(h -> h.setBasicAuth(props.getUsername(), props.getPassword()))
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();
            return SendResult.ok(REF + id);
        } catch (RestClientResponseException e) {
            int code = e.getStatusCode().value();
            if (code == 409) return SendResult.ok(REF + id);
            log.warn("SMS Gateway {}: {}", code, e.getResponseBodyAsString());
            if (code >= 500) return SendResult.noAnswer("SMS Gateway lỗi " + code);
            return SendResult.rejected(switch (code) {
                case 401, 403 -> "SMS Gateway: sai username / password của app trên điện thoại";
                case 429 -> "SMS Gateway: hàng đợi trên điện thoại đang đầy, kiểm tra máy có mạng không";
                default -> "SMS Gateway " + code + ": " + e.getResponseBodyAsString();
            });
        } catch (ResourceAccessException e) {
            return SendResult.noAnswer("Không kết nối được SMS Gateway");
        }
    }

    /** {@code state}: Pending, Processed, Sent, Delivered, Failed, Cancelled */
    public record State(String state, String error) {
    }

    /** trạng thái tin đã gửi; null khi chưa hỏi được */
    public State state(String providerRef) {
        try {
            JsonNode r = http.get().uri(props.getUrl() + "/messages/" + providerRef.substring(REF.length()))
                    .headers(h -> h.setBasicAuth(props.getUsername(), props.getPassword())).retrieve().body(JsonNode.class);
            return r == null ? null : new State(r.path("state").asText(), r.path("recipients").path(0).path("error").asText(null));
        } catch (Exception e) {
            log.warn("SMS Gateway, hỏi trạng thái lỗi: {}", e.getMessage());
            return null;
        }
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5_000);
        f.setReadTimeout(15_000);
        return f;
    }
}
