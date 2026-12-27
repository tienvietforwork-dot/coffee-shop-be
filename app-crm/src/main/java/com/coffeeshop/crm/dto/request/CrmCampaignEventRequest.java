package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

public record CrmCampaignEventRequest(
        @NotBlank @Pattern(regexp = "OPEN|CLICK|CONVERSION") String eventType,
        @DecimalMin("0.00") BigDecimal revenue) { }
