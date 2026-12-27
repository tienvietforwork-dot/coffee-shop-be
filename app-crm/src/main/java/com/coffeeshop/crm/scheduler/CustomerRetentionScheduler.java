package com.coffeeshop.crm.scheduler;

import com.coffeeshop.crm.service.CustomerRetentionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class CustomerRetentionScheduler {
    private final CustomerRetentionService service;

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Bangkok")
    public void anonymizeExpiredProfiles() {
        try {
            var result = service.runAutomatically();
            if (!Boolean.TRUE.equals(result.get("skipped"))) {
                log.info("CRM retention job finished: runId={}, customers={}", result.get("id"), result.get("anonymizedCustomers"));
            }
        } catch (Exception e) {
            log.error("CRM retention job failed", e);
        }
    }
}
