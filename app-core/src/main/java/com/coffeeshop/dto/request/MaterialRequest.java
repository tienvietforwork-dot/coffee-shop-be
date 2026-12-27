package com.coffeeshop.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * unit: tên một đơn vị tính trong danh mục dùng chung. Số lượng không sửa tay — nhập kho theo lô.
 * unitCost: giá vốn một đơn vị nguyên liệu (để trống khi sửa = giữ nguyên).
 * expiryWarningDays: lô còn hạn ≤ số ngày này thì cảnh báo (để trống = 7 khi thêm, giữ nguyên khi sửa).
 */
public record MaterialRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 20) String unit,
        @Min(0) @Max(365) Integer expiryWarningDays,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal unitCost) {
}
