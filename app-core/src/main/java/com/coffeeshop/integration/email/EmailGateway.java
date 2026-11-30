package com.coffeeshop.integration.email;

import jakarta.mail.internet.MimeMessage;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Email thông báo đơn qua SMTP (miễn phí, ví dụ Gmail + mật khẩu ứng dụng).
 * app.notify.email.mode: {@code simulated} (mặc định) chỉ ghi nhận, không gửi; {@code smtp} gửi thật qua spring.mail.*.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailGateway {

    private final Props props;
    private final ObjectProvider<JavaMailSender> mailSender;

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.notify.email")
    public static class Props {
        private String mode = "simulated";
        private String from = "no-reply@coffeeholic.vn";
        private String fromName = "Coffeeholic";

        public boolean simulated() {
            return !"smtp".equalsIgnoreCase(mode);
        }
    }

    public record Result(boolean accepted, String providerRef, String error) {
    }

    public Props props() {
        return props;
    }

    /** {@code body}: nội dung có dấu (đã điền thông tin đơn); {@code link}: trang theo dõi đơn, null thì không có nút */
    public Result send(String to, String subject, String body, String link, String requestId) {
        if (props.simulated()) {
            log.info("[email simulated] to={} subject={}", to, subject);
            return new Result(true, "SIM-" + requestId, null);
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) return new Result(false, null, "Chưa cấu hình SMTP (spring.mail.*)");
        try {
            MimeMessage msg = sender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, false, "UTF-8");
            h.setFrom(props.getFrom(), props.getFromName());
            h.setTo(to);
            h.setSubject(subject);
            h.setText(body + (link == null ? "" : "\n\nTheo dõi đơn: " + link), html(subject, body, link));
            sender.send(msg);
            return new Result(true, msg.getMessageID(), null);
        } catch (Exception e) {
            log.warn("Gửi email tới {} lỗi: {}", to, e.getMessage());
            return new Result(false, null, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static String html(String subject, String body, String link) {
        String text = HtmlUtils.htmlEscape(body).replace("\n", "<br>");
        String button = link == null ? "" : """
                <p style="margin:24px 0 0"><a href="%s" style="background:#8c6a52;color:#fff;padding:10px 18px;border-radius:8px;\
                text-decoration:none;display:inline-block">Theo dõi đơn hàng</a></p>""".formatted(HtmlUtils.htmlEscape(link));
        return """
                <div style="font-family:Arial,Helvetica,sans-serif;background:#f6f1ec;padding:24px">
                  <div style="max-width:520px;margin:0 auto;background:#fff;border-radius:12px;padding:24px;color:#3b2a1f">
                    <div style="font-size:20px;font-weight:bold;color:#8c6a52;margin-bottom:4px">Coffeeholic</div>
                    <div style="font-size:13px;color:#8a7a6e;margin-bottom:16px">%s</div>
                    <div style="font-size:15px;line-height:1.6">%s</div>%s
                    <p style="font-size:12px;color:#8a7a6e;margin-top:24px">Email tự động về đơn hàng của bạn tại Coffeeholic, vui lòng không trả lời.</p>
                  </div>
                </div>""".formatted(HtmlUtils.htmlEscape(subject), text, button);
    }
}
