package com.coffeeshop.dto.response;

import com.coffeeshop.entity.Incident;
import com.coffeeshop.entity.VoucherDetail;
import com.coffeeshop.entity.enums.IncidentSeverity;
import com.coffeeshop.entity.enums.IncidentStatus;
import com.coffeeshop.entity.enums.IncidentType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record IncidentResponse(Long id, Long orderId, String orderCode, String handledByName,
                               IncidentType type, IncidentSeverity severity, String reason, String description,
                               String resolution, IncidentStatus status, LocalDateTime reportedAt, String reportedBy,
                               LocalDateTime resolvedAt, List<VoucherBrief> vouchers,
                               com.coffeeshop.entity.enums.IncidentAction action, BigDecimal refundAmount, String remakeNote) {

    public record VoucherBrief(String code, BigDecimal discountValue, com.coffeeshop.entity.enums.VoucherDiscountType discountType, LocalDateTime expiresAt) {
    }

    public static IncidentResponse from(Incident i, List<VoucherDetail> vouchers) {
        return new IncidentResponse(i.getId(), i.getOrder().getId(), i.getOrder().getOrderCode(),
                i.getHandledBy() == null ? null : i.getHandledBy().getFullName(),
                i.getType(), i.getSeverity(), i.getReason(), i.getDescription(), i.getResolution(), i.getStatus(),
                i.getReportedAt(), i.getCreatedBy(), i.getResolvedAt(),
                vouchers.stream().map(v -> new VoucherBrief(v.getCode(), v.getVoucher().getDiscountValue(), v.getVoucher().getDiscountType(), v.getExpiresAt()))
                        .toList(),
                i.getAction(), i.getRefundAmount(), i.getRemakeNote());
    }
}
