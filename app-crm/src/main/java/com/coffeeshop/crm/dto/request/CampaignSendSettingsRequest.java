package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CampaignSendSettingsRequest(
        @NotNull @Min(1) @Max(50) Integer maxSends,
        @NotNull @Min(1) @Max(365) Integer windowDays) { }
