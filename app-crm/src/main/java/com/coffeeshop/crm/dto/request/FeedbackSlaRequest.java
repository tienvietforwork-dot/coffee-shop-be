package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record FeedbackSlaRequest(
        @NotNull @Min(1) @Max(720) Integer maxResolutionHours
) { }
