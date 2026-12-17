package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record NotificationConsentRequest(
        @NotBlank @Pattern(regexp = "EMAIL|SMS|ZALO|IN_APP") String channel,
        boolean consent) { }
