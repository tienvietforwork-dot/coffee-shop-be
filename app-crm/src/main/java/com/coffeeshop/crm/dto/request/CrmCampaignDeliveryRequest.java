package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CrmCampaignDeliveryRequest(
        @NotBlank @Pattern(regexp = "SENT|FAILED") String status,
        @Size(max = 1000) String error) { }
