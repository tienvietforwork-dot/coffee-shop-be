package com.coffeeshop.dto.response;

import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialBatch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Lô nguyên liệu. {@code daysLeft}: số ngày đến hạn (âm = đã quá hạn, null = chưa có hạn).
 * {@code expiryStatus}: EXPIRED (quá hạn), EXPIRING (còn ≤ số ngày cảnh báo của nguyên liệu), OK, NO_EXPIRY.
 * {@code consuming}: là lô đang tiêu hao của nguyên liệu.
 */
public record MaterialBatchResponse(Long id, String code, String receiptCode,
                                    Long materialId, String materialName, String unit,
                                    String packageName, BigDecimal packageSize, BigDecimal packageCount,
                                    BigDecimal quantity, BigDecimal remaining,
                                    LocalDate expiryDate, LocalDate receivedDate, String note,
                                    Integer daysLeft, String expiryStatus, int warningDays, boolean consuming) {

    public static MaterialBatchResponse from(MaterialBatch b, LocalDate today) {
        Material m = b.getMaterial();
        Integer days = b.getExpiryDate() == null ? null : (int) ChronoUnit.DAYS.between(today, b.getExpiryDate());
        String status = days == null ? "NO_EXPIRY"
                : days < 0 ? "EXPIRED"
                : days <= m.getExpiryWarningDays() ? "EXPIRING" : "OK";
        boolean consuming = m.getConsumingBatch() != null && m.getConsumingBatch().getId().equals(b.getId());
        return new MaterialBatchResponse(b.getId(), b.getCode(), b.getReceiptCode(), m.getId(), m.getName(), m.getUnit(),
                b.getPackageName(), b.getPackageSize(), b.getPackageCount(), b.getQuantity(), b.getRemaining(),
                b.getExpiryDate(), b.getReceivedDate(), b.getNote(), days, status, m.getExpiryWarningDays(), consuming);
    }

    /** lô đáng cảnh báo: quá hạn hoặc sắp hết hạn */
    public boolean warning() {
        return "EXPIRED".equals(expiryStatus) || "EXPIRING".equals(expiryStatus);
    }
}
