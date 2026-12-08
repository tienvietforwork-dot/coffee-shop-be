package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CrmReferralProgramRequest(
        @NotBlank @Size(max = 120) String name,
        @NotNull Boolean active,
        @NotNull @Min(0) @Max(100000) Integer referrerRewardPoints,
        @NotNull @Min(0) @Max(100000) Integer referredRewardPoints) { }
