package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CrmReferralReviewRequest(@NotNull Boolean approve, @Size(max = 500) String note) { }
