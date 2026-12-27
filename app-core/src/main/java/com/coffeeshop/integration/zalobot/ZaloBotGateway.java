package com.coffeeshop.integration.zalobot;

import com.coffeeshop.integration.SendResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * Zalo thật qua Zalo Bot (bot.zapps.me/docs): tạo bằng tài khoản Zalo cá nhân, không cần OA hay duyệt mẫu. Bot chỉ nhắn được
 * cho người đã nhắn bot trước (theo chat_id, không theo số điện thoại). Token nằm trong URL: không ghi URL hay lỗi kết nối ra log.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ZaloBotGateway {

    private static final int MAX_TEXT = 2000;

    private final Props props;
    private final ObjectMapper json;
    private final RestClient http = RestClient.builder().requestFactory(timeouts()).build();

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.notify.zalobot")
    public static class Props {
        private String url = "https://bot-api.zaloplatforms.com";
        private String token = "";
        /** link chia sẻ của bot (Zalo Bot Creator), dùng làm mã QR */
        private String link = "";
        /** địa chỉ công khai của app-core; Render tự có RENDER_EXTERNAL_URL */
        private String callbackBase = "";
    }

    public Props props() {
        return props;
    }

    public boolean live() {
        return !props.getToken().isBlank();
    }

    /** khách nối được: có cả token lẫn link để mở bot */
    public boolean linkable() {
        return live() && props.getLink().startsWith("https://");
    }

    /** {@code gone}: khách đã chặn / xóa bot, chat_id không dùng được nữa */
    public record Sent(SendResult result, boolean gone) {
    }

    public Sent send(String chatId, String text) {
        Answer a = call("sendMessage", Map.of("chat_id", chatId, "text", text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text));
        if (a.ok()) return new Sent(SendResult.ok("ZBOT-" + a.body().path("result").path("message_id").asText()), false);
        if (a.code() == 0 || a.code() >= 500) return new Sent(SendResult.noAnswer(a.error()), false);
        return new Sent(SendResult.rejected(a.error()), a.code() == 410 || a.code() == 422);
    }

    /** báo Zalo gửi tin nhắn của khách về {@code url} */
    public boolean setWebhook(String url) {
        Answer a = call("setWebhook", Map.of("url", url, "secret_token", webhookSecret()));
        if (!a.ok()) log.warn("Zalo Bot, đặt webhook lỗi: {}", a.error());
        return a.ok();
    }

    /** suy ra từ token nên không cần thêm biến cấu hình; không suy ngược lại được token */
    public String webhookSecret() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(("coffeeholic-webhook:" + props.getToken().trim()).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code code} 0: không kết nối được */
    private record Answer(boolean ok, int code, JsonNode body, String error) {
    }

    private Answer call(String method, Map<String, Object> body) {
        try {
            return http.post().uri(URI.create(props.getUrl() + "/bot" + props.getToken().trim() + "/" + method))
                    .contentType(MediaType.APPLICATION_JSON).body(body).exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        JsonNode b;
                        try {
                            b = json.readTree(res.getBody());
                        } catch (IOException e) {
                            b = json.createObjectNode();
                        }
                        // lỗi có thể nằm trong nội dung dù HTTP là 200
                        if (status < 300 && b.path("ok").asBoolean()) return new Answer(true, status, b, null);
                        int code = b.path("error_code").asInt(status < 300 ? 400 : status);
                        return new Answer(false, code, b, switch (code) {
                            case 401 -> "Zalo Bot: token sai hoặc đã đổi";
                            case 410, 422 -> "Zalo Bot: khách đã chặn hoặc xóa bot";
                            case 429 -> "Zalo Bot: hết số tin trong tháng";
                            default -> "Zalo Bot " + code + ": " + b.path("description").asText("lỗi");
                        });
                    });
        } catch (Exception e) {
            log.warn("Zalo Bot {}: không kết nối được ({})", method, e.getClass().getSimpleName());
            return new Answer(false, 0, null, "Không kết nối được Zalo Bot");
        }
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5_000);
        f.setReadTimeout(15_000);
        return f;
    }
}
