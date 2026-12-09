package com.coffeeshop.crm.service;

import com.coffeeshop.crm.repository.CustomerAdvancedInsightRepository;
import com.coffeeshop.crm.repository.CustomerAnalyticsRepository;
import com.coffeeshop.crm.repository.CustomerInsightRepository;
import com.coffeeshop.crm.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerInsightServiceTest {
    @Mock CustomerInsightRepository insightRepository;
    @Mock CustomerAnalyticsRepository analyticsRepository;
    @Mock CustomerRepository customerRepository;
    @Mock CustomerAdvancedInsightRepository advancedInsightRepository;
    @InjectMocks CustomerInsightService insightService;

    @Test
    void repurchaseCohortsNormalizesToFirstDayOfMonth() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 3, 1);
        when(advancedInsightRepository.repurchaseCohorts(from, to, 6)).thenReturn(List.of());

        insightService.repurchaseCohorts(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 3, 31), 6);

        verify(advancedInsightRepository).repurchaseCohorts(from, to, 6);
    }

    @Test
    void repurchaseCohortsRejectsInvalidRangeBeforeQuerying() {
        assertThrows(IllegalArgumentException.class, () -> insightService.repurchaseCohorts(null, LocalDate.of(2026, 1, 1), 6));
        assertThrows(IllegalArgumentException.class, () -> insightService.repurchaseCohorts(
                LocalDate.of(2026, 10, 1), LocalDate.of(2026, 9, 1), 6));
        assertThrows(IllegalArgumentException.class, () -> insightService.repurchaseCohorts(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1), 0));
        assertThrows(IllegalArgumentException.class, () -> insightService.repurchaseCohorts(
                LocalDate.of(2020, 1, 1), LocalDate.of(2026, 1, 1), 6));

        verify(advancedInsightRepository, never()).repurchaseCohorts(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), anyInt());
    }

    @Test
    void boundedInsightOptionsRejectUnsupportedValues() {
        assertThrows(IllegalArgumentException.class, () -> insightService.topCustomers(null, null, 0, "spend"));
        assertThrows(IllegalArgumentException.class, () -> insightService.topCustomers(null, null, 10, "unknown"));
        assertThrows(IllegalArgumentException.class, () -> insightService.inactiveCustomers(0, 10));
        assertThrows(IllegalArgumentException.class, () -> insightService.monthlySales(null, null, "year"));
        assertThrows(IllegalArgumentException.class, () -> insightService.feedbackTrends(null, null, "quarter"));
        assertThrows(IllegalArgumentException.class, () -> insightService.productAffinity("invalid", null, null, 10));
    }
}
