package com.coffeeshop.stats.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record StatsSavedViewRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull LocalDate from,
        @NotNull LocalDate to,
        @NotBlank String granularity,
        String channel,
        String orderType,
        Long categoryId,
        @NotNull Integer topN) {
}
