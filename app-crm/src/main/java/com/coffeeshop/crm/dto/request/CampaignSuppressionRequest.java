package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CampaignSuppressionRequest(
        @NotNull @Positive Long customerId,
        @Pattern(regexp = "ALL|EMAIL|SMS|ZALO|IN_APP") String channel,
        @Size(max = 500) String reason) { }
