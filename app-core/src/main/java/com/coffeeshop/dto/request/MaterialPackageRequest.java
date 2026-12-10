package com.coffeeshop.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Quy cách: 1 gói {@code name} = {@code size} đơn vị tính của nguyên liệu. */
public record MaterialPackageRequest(
        @NotBlank @Size(max = 50) String name,
        @NotNull @DecimalMin("0.01") BigDecimal size) {
}
