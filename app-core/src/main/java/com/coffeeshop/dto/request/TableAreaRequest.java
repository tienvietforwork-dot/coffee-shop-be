package com.coffeeshop.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Thêm / sửa khu vực. Đổi {@code floorId} = chuyển khu vực (cùng các bàn trong đó) sang tầng khác.
 * {@code sortOrder} null = giữ nguyên (thêm mới: xếp cuối tầng).
 */
public record TableAreaRequest(
        @NotNull Long floorId,
        @NotBlank @Size(max = 50) String name,
        Integer sortOrder) {
}
