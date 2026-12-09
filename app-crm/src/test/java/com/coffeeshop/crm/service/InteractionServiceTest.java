package com.coffeeshop.crm.service;

import com.coffeeshop.crm.repository.CustomerRepository;
import com.coffeeshop.crm.repository.InteractionReminderNotificationRepository;
import com.coffeeshop.crm.repository.InteractionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InteractionServiceTest {
    @Mock InteractionRepository interactionRepository;
    @Mock InteractionReminderNotificationRepository reminderNotificationRepository;
    @Mock CustomerRepository customerRepository;
    @InjectMocks InteractionService interactionService;

    @Test
    void listAllowsAllOptionalFiltersToBeOmitted() {
        when(interactionRepository.search(isNull(), isNull(), isNull(), any(), any(), eq(""), eq("%%"), any(Pageable.class)))
                .thenReturn(Page.empty());

        Page<?> result = interactionService.list(null, null, null, null, null, null, 0, 20);

        assertEquals(0, result.getTotalElements());
    }

    @Test
    void listAcceptsSingleDayRangeAndNormalizesSearch() {
        LocalDate sameDay = LocalDate.of(2026, 10, 28);
        when(customerRepository.existsById(4L)).thenReturn(true);
        when(interactionRepository.search(eq(4L), eq("CLOSED"), eq("CALL"),
                eq(sameDay.atStartOfDay()), eq(sameDay.plusDays(1).atStartOfDay()),
                eq("xác nhận"), eq("%xác nhận%"), any(Pageable.class)))
                .thenReturn(Page.empty());

        interactionService.list(4L, "CLOSED", "CALL", sameDay, sameDay, "  Xác nhận  ", 0, 20);

        verify(interactionRepository).search(eq(4L), eq("CLOSED"), eq("CALL"),
                any(LocalDateTime.class), any(LocalDateTime.class), eq("xác nhận"), eq("%xác nhận%"), any(Pageable.class));
    }

    @Test
    void listRejectsReversedDateRangeBeforeQuerying() {
        assertThrows(IllegalArgumentException.class, () -> interactionService.list(
                null, null, null, LocalDate.of(2026, 10, 29), LocalDate.of(2026, 10, 28), null, 0, 20));

        verify(interactionRepository, never()).search(any(), any(), any(), any(), any(), anyString(), anyString(), any());
    }

    @Test
    void listRejectsUnknownStatusAndChannel() {
        assertThrows(IllegalArgumentException.class,
                () -> interactionService.list(null, "DONE", null, null, null, null, 0, 20));
        assertThrows(IllegalArgumentException.class,
                () -> interactionService.list(null, null, "SMS", null, null, null, 0, 20));
    }
}
