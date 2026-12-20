package com.coffeeshop.stats.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class CoffeeVisibilityScheduler {
    private final ProductPlacementService placements;

    @Scheduled(fixedDelayString = "${app.merchandising.visibility-scan-ms:60000}")
    public void restoreDueProducts() {
        int restored = placements.restoreScheduledCoffees();
        if (restored > 0) log.info("Restored {} scheduled hidden product(s)", restored);
    }
}
