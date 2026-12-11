package com.coffeeshop.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Nhập kho: mỗi dòng thành 1 lô = quy cách × số gói, một hạn sử dụng chung.
 * receivedDate để trống = hôm nay.
 */
public record MaterialReceiptRequest(
        LocalDate receivedDate,
        @Size(max = 255) String note,
        @NotEmpty @Valid List<Line> lines) {

    public record Line(
            @NotNull Long materialId,
            @NotNull Long packageId,
            @NotNull @DecimalMin("0.01") BigDecimal packageCount,
            @NotNull LocalDate expiryDate,
            @Size(max = 255) String note) {
    }
}
