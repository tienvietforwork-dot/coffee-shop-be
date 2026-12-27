package com.coffeeshop.stats.service;

import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.repository.CoffeeRepository;
import com.coffeeshop.stats.entity.repository.RecommendationEventRepository;
import com.coffeeshop.stats.entity.repository.RecommendationRuleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class RecommendationTargetsTest {
    @Test void rejectsAnchorAndDuplicateTargets() {
        CoffeeRepository coffees = mock(CoffeeRepository.class);
        Coffee anchor = new Coffee();
        anchor.setId(1L);
        anchor.setStatus(CoffeeStatus.AVAILABLE);
        when(coffees.findById(1L)).thenReturn(Optional.of(anchor));
        RecommendationService service = new RecommendationService(mock(RecommendationRuleRepository.class),
                mock(RecommendationEventRepository.class), coffees, mock(JdbcTemplate.class),
                mock(MerchandisingChangeHistoryService.class));
        for (List<Long> targets : List.of(List.of(1L, 2L), List.of(2L, 2L), List.<Long>of())) {
            var input = new RecommendationService.Input("Gợi ý", "PRODUCT", 1L, null, 0,
                    "MANUAL", false, "MANUAL", null, 3, 24, List.of(), targets);
            assertThrows(ResponseStatusException.class, () -> service.create(input));
        }
    }
}
