package com.coffeeshop.stats.service;

import com.coffeeshop.stats.util.ShopTime;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StatsDailySnapshotJob {
    private static final Logger log = LoggerFactory.getLogger(StatsDailySnapshotJob.class);
    private final StatsDailySnapshotService snapshots;

    @Scheduled(cron = "0 10 0 * * *", zone = "Asia/Ho_Chi_Minh")
    public void capturePreviousDay() {
        var date = ShopTime.today().minusDays(1);
        try {
            snapshots.rebuild(date);
            log.info("Saved daily stats snapshot for {}", date);
        } catch (RuntimeException error) {
            log.error("Could not save daily stats snapshot for {}", date, error);
        }
    }
}
