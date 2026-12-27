package com.coffeeshop.crm.scheduler;

import com.coffeeshop.crm.service.CrmCampaignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CrmCampaignScheduler {
    private final CrmCampaignService service;

    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    public void launchScheduledCampaigns() {
        try {
            service.launchDueScheduled();
            service.dispatchDue();
            service.attributeCompletedOrders();
        } catch (Exception ex) {
            log.error("Could not launch due CRM campaigns", ex);
        }
    }
}
