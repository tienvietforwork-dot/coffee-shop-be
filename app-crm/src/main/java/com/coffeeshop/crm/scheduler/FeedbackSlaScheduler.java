package com.coffeeshop.crm.scheduler;

import com.coffeeshop.crm.service.FeedbackService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackSlaScheduler {
    private final FeedbackService feedbackService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void escalateOverdueFeedback() {
        try {
            int count = feedbackService.escalateOverdueBySla();
            if (count > 0) log.info("Automatically escalated {} overdue CRM feedback item(s)", count);
        } catch (Exception e) {
            log.warn("Could not process CRM feedback SLA escalation", e);
        }
    }
}
