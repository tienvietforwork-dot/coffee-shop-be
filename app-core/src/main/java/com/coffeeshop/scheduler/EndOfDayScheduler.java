package com.coffeeshop.scheduler;

import com.coffeeshop.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Chốt ngày (mặc định 23:59 giờ VN, đổi bằng {@code app.orders.end-of-day-cron}): đơn trong ngày chưa pha thì tự hủy,
 * đã pha thì tự hoàn tất, bàn còn khách thì trả bàn. Đơn hẹn nhận / giao sang ngày sau giữ nguyên.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EndOfDayScheduler {

    private final OrderService orderService;
    @org.springframework.beans.factory.annotation.Value("${app.orders.end-of-day-catch-up:true}")
    private boolean catchUpOnStart;

    @Scheduled(cron = "${app.orders.end-of-day-cron:0 59 23 * * *}", zone = "${app.orders.end-of-day-zone:Asia/Ho_Chi_Minh}")
    public void closeDay() {
        run(LocalDate.now().plusDays(1).atStartOfDay());
    }

    /** khởi động: chạy bù cho các ngày trước (server tắt lúc 23:59, bàn / đơn bị treo từ hôm trước) */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @org.springframework.core.annotation.Order(100)
    public void catchUp() {
        if (!catchUpOnStart) return;
        try {
            run(LocalDate.now().atStartOfDay());
        } catch (RuntimeException e) {
            log.warn("Chốt ngày bù lúc khởi động lỗi: {}", e.getMessage());
        }
    }

    /** kết thúc mọi đơn còn mở đặt trước {@code before} (mỗi đơn một giao dịch: đơn lỗi không chặn đơn khác) */
    public void run(LocalDateTime before) {
        int done = 0;
        for (Long id : orderService.openBefore(before)) {
            try {
                orderService.autoCloseAtEndOfDay(id);
                done++;
            } catch (RuntimeException e) {
                log.warn("Chốt ngày: không kết thúc được đơn #{}: {}", id, e.getMessage());
            }
        }
        int tables = orderService.releaseIdleTables();
        log.info("Chốt ngày: kết thúc {} đơn, trả {} bàn", done, tables);
    }
}
