package com.coffeeshop.service;

import com.coffeeshop.dto.response.MenuResponse;
import com.coffeeshop.entity.ChatMessage;
import com.coffeeshop.entity.ChatbotFaq;
import com.coffeeshop.integration.chatbot.ClaudeChatGateway;
import com.coffeeshop.repository.ChatMessageRepository;
import com.coffeeshop.repository.ChatbotFaqRepository;
import com.coffeeshop.repository.ChatbotFaqSuggestionRepository;
import com.coffeeshop.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** câu hỏi khớp chắc câu hỏi thường gặp được trả lời bằng câu đã soạn, kể cả khi đang bật AI */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatbotServiceTest {

    @Mock ClaudeChatGateway ai;
    @Mock ChatMessageRepository messageRepository;
    @Mock ChatbotFaqRepository faqRepository;
    @Mock ChatbotFaqSuggestionRepository suggestionRepository;
    @Mock CustomerRepository customerRepository;
    @Mock CoffeeService coffeeService;
    @Mock OrderService orderService;
    @Mock DeliveryFeeService deliveryFeeService;

    private ChatbotService service;
    private final ChatbotFaq wifi = ChatbotFaq.builder().id(5L).question("Quán có wifi không?")
            .answer("Có bạn nhé, mật khẩu in trên bàn.").keywords("wifi,mật khẩu wifi").build();

    @BeforeEach
    void setUp() {
        service = new ChatbotService(ai, messageRepository, faqRepository, suggestionRepository, customerRepository,
                coffeeService, orderService, deliveryFeeService);
        when(ai.props()).thenReturn(new ClaudeChatGateway.Props());
        when(ai.enabled()).thenReturn(true);
        when(coffeeService.menu()).thenReturn(new MenuResponse(List.of(), List.of()));
        when(faqRepository.findByActiveTrueOrderBySortOrderAscIdAsc()).thenReturn(List.of(wifi));
        when(messageRepository.findBySessionCodeOrderByIdAsc(anyString())).thenReturn(List.of());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void faqMatchAnswersWithoutCallingAi() {
        var reply = service.chat("session-0001", "Quán có wifi không?");

        assertThat(reply.reply().source()).isEqualTo("FAQ");
        assertThat(reply.reply().content()).isEqualTo(wifi.getAnswer());
        assertThat(reply.mode()).isEqualTo("AI");
        verify(ai, never()).chat(anyString(), anyList(), anyString(), anyList(), any());
        verify(faqRepository).hit(5L);
    }

    @Test
    void unmatchedQuestionGoesToAi() {
        when(deliveryFeeService.settings()).thenReturn(new DeliveryFeeService.Settings(null, null, null, null, null, null, null, List.of(), List.of(), null, 2));
        when(ai.chat(anyString(), anyList(), anyString(), anyList(), any()))
                .thenReturn(new ClaudeChatGateway.Reply("Bạn thử Bạc xỉu nhé.", 100, 20, false));

        var reply = service.chat("session-0001", "Hôm nay nên uống gì cho tỉnh táo?");

        assertThat(reply.reply().source()).isEqualTo("AI");
        verify(faqRepository, never()).hit(any());
    }

    @Test
    void faqScoreNeedsKeywordAndQuestionWord() {
        assertThat(service.matchFaq("Quán có wifi không?").score()).isGreaterThanOrEqualTo(ChatbotService.FAQ_FIRST_SCORE);
        var weak = service.matchFaq("Không gian quán thế nào?");
        assertThat(weak == null || weak.score() < ChatbotService.FAQ_FIRST_SCORE).isTrue();
    }
}
