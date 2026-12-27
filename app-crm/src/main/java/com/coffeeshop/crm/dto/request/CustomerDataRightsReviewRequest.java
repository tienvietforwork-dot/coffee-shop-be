package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerDataRightsReviewRequest(@NotBlank @Pattern(regexp = "IN_REVIEW|NEED_INFO|WAITING_ACCOUNT_CLOSURE|COMPLETED|PARTIALLY_REJECTED|REJECTED") String status,
        @Size(max = 2000) String resolutionNote) { }
