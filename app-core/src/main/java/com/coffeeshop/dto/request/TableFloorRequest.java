package com.coffeeshop.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Thêm / sửa tầng. {@code sortOrder} null = giữ nguyên (thêm mới: xếp cuối). */
public record TableFloorRequest(
        @NotBlank @Size(max = 50) String name,
        Integer sortOrder) {
}
