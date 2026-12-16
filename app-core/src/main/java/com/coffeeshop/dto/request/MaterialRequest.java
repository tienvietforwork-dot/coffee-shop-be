package com.coffeeshop.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

/** quantity: số lượng hiện có (để trống khi sửa = giữ nguyên); unitCost: giá vốn một đơn vị nguyên liệu. */
public record MaterialRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 20) String unit,
        @PositiveOrZero BigDecimal quantity,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal unitCost) {
}
