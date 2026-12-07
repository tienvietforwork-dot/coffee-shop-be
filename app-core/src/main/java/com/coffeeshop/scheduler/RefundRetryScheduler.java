package com.coffeeshop.scheduler;

import com.coffeeshop.entity.enums.PaymentStatus;
import com.coffeeshop.service.OnlinePaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hủy đơn & hoàn tiền: khoản đã trả online mà VNPAY chưa hoàn được vì lỗi tạm thời (không phản hồi, yêu cầu đang xử lý)
 * được tự thử hoàn lại, cách nhau ít nhất {@code gap-minutes} phút, tối đa {@code max-attempts} lần hoàn kể cả lần đầu.
 * Hết lượt hoặc lỗi hẳn thì khoản vẫn nằm ở "Chờ hoàn tiền thủ công" cho nhân viên chuyển khoản tay.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundRetryScheduler {

    private final OnlinePaymentService onlinePaymentService;

    @Value("${app.payment.refund-retry.max-attempts:3}")
    private int maxAttempts;
    @Value("${app.payment.refund-retry.gap-minutes:10}")
    private int gapMinutes;

    @Scheduled(fixedDelayString = "${app.payment.refund-retry.scan-ms:300000}", initialDelay = 60_000)
    public void retryRefunds() {
        for (Long paymentId : onlinePaymentService.refundsToRetry(maxAttempts, gapMinutes)) {
            try {
                var p = onlinePaymentService.retryRefund(paymentId);
                if (p.getStatus() == PaymentStatus.REFUND_PENDING) {
                    log.info("Hoàn lại khoản thanh toán #{} chưa được: {}", paymentId, p.getRefundNote());
                } else {
                    log.info("Đã tự hoàn lại khoản thanh toán #{} qua VNPAY", paymentId);
                }
            } catch (RuntimeException e) {
                log.warn("Không thử hoàn lại được khoản #{}: {}", paymentId, e.getMessage());
            }
        }
    }
}
