package com.coffeeshop.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Xuất hủy một phần / cả lô (hết hạn, hỏng, đổ vỡ…). quantity để trống = hủy hết phần còn lại. */
public record BatchDisposeRequest(
        @DecimalMin("0.01") BigDecimal quantity,
        @NotBlank @Size(max = 255) String reason) {
}
