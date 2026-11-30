package com.coffeeshop.integration.chatbot;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Gọi Claude (Messages API, Java SDK chính thức) cho chatbot của quán. Không có ANTHROPIC_API_KEY thì {@link #enabled()}
 * = false và chatbot dùng chế độ FAQ. Phần hướng dẫn + thực đơn + FAQ ít đổi nên đặt trong system có cache_control;
 * bot tự gọi tool (tra đơn, gợi ý món) — vòng lặp tool tối đa {@link #MAX_ROUNDS} lượt.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClaudeChatGateway {

    private static final int MAX_ROUNDS = 4;

    private final Props props;
    private volatile AnthropicClient client;

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.chatbot")
    public static class Props {
        private String apiKey = "";
        /** model rẻ, nhanh cho chat */
        private String model = "claude-haiku-5-5";
        /** số tin khách gửi tối đa / phiên / giờ (chống spam, giới hạn chi phí) */
        private int maxMessagesPerHour = 40;
        /** số tin gần nhất gửi kèm làm ngữ cảnh */
        private int historyMessages = 10;
        /** số ngày giữ lịch sử chat (job đêm dọn tin cũ hơn) */
        private int retentionDays = 90;
    }

    public record Turn(boolean user, String text) {
    }

    /** bot gọi tool: trả về chuỗi kết quả (JSON / văn bản) đưa lại cho model */
    public interface ToolHandler {
        String handle(String name, Map<String, Object> input);
    }

    public record Reply(String text, long inputTokens, long outputTokens, boolean refused) {
    }

    public Props props() {
        return props;
    }

    public boolean enabled() {
        return props.getApiKey() != null && !props.getApiKey().isBlank();
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder().apiKey(props.getApiKey())
                            .timeout(Duration.ofSeconds(40)).maxRetries(1).build();
                }
            }
        }
        return client;
    }

    /**
     * @param system   hướng dẫn + dữ liệu của quán (ổn định giữa các tin → được cache)
     * @param history  các tin trước trong phiên (cũ → mới)
     */
    public Reply chat(String system, List<Turn> history, String userMessage, List<Tool> tools, ToolHandler handler) {
        List<MessageParam> messages = new ArrayList<>();
        for (Turn t : history) messages.add(t.user() ? MessageParam.ofUser(t.text()) : MessageParam.ofAssistant(t.text()));
        messages.add(MessageParam.ofUser(userMessage));

        long in = 0, out = 0;
        StringBuilder text = new StringBuilder();
        for (int round = 0; round < MAX_ROUNDS; round++) {
            MessageCreateParams.Builder b = MessageCreateParams.builder()
                    .model(props.getModel())
                    .maxTokens(1024L)
                    // chat ngắn: effort thấp cho nhanh, rẻ
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                    .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(system)
                            .cacheControl(CacheControlEphemeral.builder().build()).build()))
                    .messages(messages);
            tools.forEach(b::addTool);
            Message res = client().messages().create(b.build());
            in += res.usage().inputTokens() + res.usage().cacheReadInputTokens().orElse(0L)
                    + res.usage().cacheCreationInputTokens().orElse(0L);
            out += res.usage().outputTokens();

            StopReason stop = res.stopReason().orElse(null);
            if (StopReason.REFUSAL.equals(stop)) return new Reply(null, in, out, true);

            text.setLength(0);
            List<ContentBlockParam> results = new ArrayList<>();
            for (ContentBlock block : res.content()) {
                block.text().ifPresent(t -> text.append(t.text()));
                block.toolUse().ifPresent(tu -> results.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                        .toolUseId(tu.id()).content(runTool(tu, handler)).build())));
            }
            if (!StopReason.TOOL_USE.equals(stop) || results.isEmpty()) break;
            // gửi lại nguyên câu trả lời (kể cả khối thinking) rồi kết quả tool
            messages.add(res.toParam());
            messages.add(MessageParam.ofUserOfContentBlockParams(results));
        }
        return new Reply(text.toString().trim(), in, out, false);
    }

    private static String runTool(ToolUseBlock tu, ToolHandler handler) {
        try {
            Map<String, Object> input = tu._input().convert(new TypeReference<Map<String, Object>>() { });
            return handler.handle(tu.name(), input == null ? Map.of() : input);
        } catch (Exception e) {
            log.warn("Chatbot tool {} lỗi: {}", tu.name(), e.getMessage());
            return "Lỗi khi chạy công cụ: " + e.getMessage();
        }
    }

    /** dựng tool với input schema JSON đơn giản */
    public static Tool tool(String name, String description, Map<String, Object> properties, List<String> required) {
        Tool.InputSchema.Properties.Builder p = Tool.InputSchema.Properties.builder();
        properties.forEach((k, v) -> p.putAdditionalProperty(k, JsonValue.from(v)));
        return Tool.builder().name(name).description(description)
                .inputSchema(Tool.InputSchema.builder().properties(p.build()).required(required).build())
                .build();
    }
}
