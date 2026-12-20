package com.coffeeshop.dto.request;

import com.coffeeshop.entity.enums.TableStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code floorId} / {@code areaId} null = chưa xếp; chỉ chọn khu vực thì tầng lấy theo khu vực. */
public record DiningTableRequest(
        @NotBlank @Size(max = 10) String tableNo,
        Long floorId,
        Long areaId,
        @Min(1) Integer capacity,
        TableStatus status) {
}
