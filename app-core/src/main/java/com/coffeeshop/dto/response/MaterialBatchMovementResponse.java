package com.coffeeshop.dto.response;

import com.coffeeshop.entity.MaterialBatchMovement;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** kind: CONSUME (đơn bắt đầu pha), RESTORE (đơn hủy trả lại), DISPOSE (xuất hủy) */
public record MaterialBatchMovementResponse(Long id, String kind, BigDecimal quantity, Long orderId, String note,
                                            String createdBy, LocalDateTime createdAt) {
    public static MaterialBatchMovementResponse from(MaterialBatchMovement mv) {
        return new MaterialBatchMovementResponse(mv.getId(), mv.getKind(), mv.getQuantity(), mv.getOrderId(), mv.getNote(),
                mv.getCreatedBy(), mv.getCreatedAt());
    }
}
