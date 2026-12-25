package com.coffeeshop.integration.esms;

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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * eSMS (developers.esms.vn): Zalo ZNS (SendZaloMessage_V6) và SMS brandname chăm sóc khách hàng (SendMultipleMessage_V4, SmsType 2).
 * CodeResult 100 chỉ là eSMS đã nhận yêu cầu; kết quả thật đến qua callback.
 * app.notify.esms.mode: {@code simulated} (mặc định) không gọi eSMS; {@code sandbox} gọi nhưng không gửi, không tính tiền; {@code production}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EsmsGateway {

    private final Props props;
    private final ObjectMapper json;
    private final RestClient http = RestClient.builder().requestFactory(timeouts()).build();
    /** biến của từng mẫu ZNS (đã duyệt thì không đổi) */
    private final Map<String, List<Param>> templates = new ConcurrentHashMap<>();

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.notify.esms")
    public static class Props {
        private String mode = "simulated";
        private String url = "https://rest.esms.vn/MainService.svc/json";
        private String apiKey = "";
        private String secretKey = "";
        private String brandname = "";
        /** Zalo Official Account id */
        private String oaId = "";
        /** địa chỉ công khai của API; trống thì không nhận kết quả gửi */
        private String callbackBase = "";
        private String callbackToken = "";

        boolean on() {
            return ("sandbox".equalsIgnoreCase(mode) || "production".equalsIgnoreCase(mode)) && !apiKey.isBlank() && !secretKey.isBlank();
        }
    }

    record Param(String name, String type, int limit) {
    }

    public Props props() {
        return props;
    }

    public boolean smsLive() {
        return props.on() && !props.getBrandname().isBlank();
    }

    public boolean znsLive() {
        return props.on() && !props.getOaId().isBlank();
    }

    /** SMS brandname (nội dung phải khớp mẫu đã đăng ký với eSMS) */
    public SendResult sendSms(String phone, String content, String requestId) {
        Map<String, Object> body = common(phone, requestId);
        body.put("Content", content);
        body.put("Brandname", props.getBrandname());
        body.put("SmsType", "2");
        body.put("IsUnicode", "0");
        return post("/SendMultipleMessage_V4_post_json/", body);
    }

    /** ZNS theo mẫu đã duyệt: chỉ gửi đúng các biến mẫu đó khai báo */
    public SendResult sendZns(String phone, String templateId, Map<String, String> values, String requestId) {
        List<Param> wanted;
        try {
            wanted = params(templateId);
        } catch (IllegalStateException e) {
            return SendResult.rejected(e.getMessage());
        } catch (Exception e) {
            return SendResult.noAnswer("Không kết nối được eSMS");
        }
        Map<String, String> data = new LinkedHashMap<>();
        for (Param p : wanted) {
            if (!values.containsKey(p.name())) return SendResult.rejected("Mẫu ZNS " + templateId + " có biến hệ thống không hỗ trợ: " + p.name());
            data.put(p.name(), fit(values.get(p.name()), p));
        }
        Map<String, Object> body = common(phone, requestId);
        body.put("OAID", props.getOaId());
        body.put("TempID", templateId);
        body.put("TempData", data);
        return post("/SendZaloMessage_V6/", body);
    }

    private static String fit(String value, Param p) {
        String v = value == null || value.isBlank() ? "-" : value; // Zalo không nhận biến trống
        if ("type_number".equals(p.type())) v = v.replaceAll("\\D", "");
        return p.limit() > 0 && v.length() > p.limit() ? v.substring(0, p.limit()) : v;
    }

    private Map<String, Object> common(String phone, String requestId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ApiKey", props.getApiKey());
        body.put("SecretKey", props.getSecretKey());
        body.put("Phone", phone.startsWith("84") ? "0" + phone.substring(2) : phone);
        body.put("RequestId", requestId);
        body.put("Sandbox", "production".equalsIgnoreCase(props.getMode()) ? "0" : "1");
        if (!props.getCallbackBase().isBlank() && !props.getCallbackToken().isBlank())
            body.put("CallbackUrl", props.getCallbackBase() + "/api/public/notifications/esms/callback/" + props.getCallbackToken());
        return body;
    }

    private SendResult post(String path, Map<String, Object> body) {
        try {
            JsonNode r = call(path, body);
            String code = r.path("CodeResult").asText();
            // 124: RequestId này eSMS đã nhận ở lần trước (lần đó mất kết nối)
            if ("100".equals(code) || "124".equals(code)) return SendResult.ok(r.path("SMSID").asText(null));
            return SendResult.rejected("eSMS " + code + ": " + explain(code, r.path("ErrorMessage").asText("")));
        } catch (Exception e) {
            log.warn("eSMS failed: {}", e.getMessage());
            return SendResult.noAnswer("Không kết nối được eSMS");
        }
    }

    private List<Param> params(String templateId) throws Exception {
        List<Param> known = templates.get(templateId);
        if (known != null) return known;
        for (String type : List.of("25", "24")) { // ZNS thường, ZNS ưu tiên
            JsonNode r = call("/GetTemplate/", Map.of("ApiKey", props.getApiKey(), "SecretKey", props.getSecretKey(), "OAId", props.getOaId(), "SmsType", type));
            String code = r.path("CodeResult").asText();
            if ("101".equals(code)) throw new IllegalStateException("eSMS 101: " + explain(code, ""));
            for (JsonNode t : r.path("ZNSTemplates")) {
                if (!templateId.equals(t.path("TempId").asText(t.path("Tempid").asText()))) continue;
                List<Param> list = new ArrayList<>();
                for (JsonNode d : t.path("ZNSTempDetail")) list.add(new Param(d.path("Param").asText(), d.path("RequireType").asText(), d.path("Limit").asInt()));
                templates.put(templateId, list);
                return list;
            }
        }
        throw new IllegalStateException("Không thấy mẫu ZNS " + templateId + " trong tài khoản eSMS (chưa duyệt hoặc sai OA)");
    }

    private JsonNode call(String path, Map<String, Object> body) throws Exception {
        String raw = http.post().uri(props.getUrl() + path).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
        return json.readTree(raw == null ? "{}" : raw);
    }

    private static String explain(String code, String message) {
        return switch (code) {
            case "99" -> "số điện thoại bị chặn";
            case "101" -> "sai ApiKey / SecretKey";
            case "103" -> "tài khoản eSMS không đủ tiền";
            case "104" -> "brandname chưa đăng ký hoặc chưa kích hoạt";
            case "108" -> "số điện thoại không hợp lệ";
            case "140" -> "máy chủ chưa được eSMS cho phép (IP)";
            case "143" -> "tài khoản eSMS chưa kích hoạt hoặc bị khóa";
            case "146" -> "nội dung không khớp mẫu SMS đã đăng ký";
            case "177" -> "brandname chưa đăng ký nhà mạng của số này";
            case "204", "799" -> "OA chưa được thêm vào tài khoản eSMS";
            case "789", "790", "791" -> "mẫu ZNS không hợp lệ hoặc không thuộc OA này";
            default -> message;
        };
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5_000);
        f.setReadTimeout(15_000);
        return f;
    }
}
