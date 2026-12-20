package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CrmReferralClaimRequest(@NotBlank @Size(max = 24) String code) { }
