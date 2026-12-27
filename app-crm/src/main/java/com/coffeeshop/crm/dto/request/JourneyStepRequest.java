package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JourneyStepRequest(
        @Min(1) @Max(8760) Integer delayHours,
        @Size(max = 200) String subject,
        @NotBlank @Size(max = 10000) String content) { }
