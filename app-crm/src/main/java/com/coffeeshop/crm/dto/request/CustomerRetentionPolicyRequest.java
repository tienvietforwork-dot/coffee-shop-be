package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CustomerRetentionPolicyRequest(
        @NotNull Boolean enabled,
        @NotNull @Min(30) @Max(3650) Integer retentionDays) { }
