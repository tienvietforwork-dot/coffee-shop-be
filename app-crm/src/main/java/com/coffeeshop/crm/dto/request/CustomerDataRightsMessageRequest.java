package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerDataRightsMessageRequest(@NotBlank @Size(max = 2000) String message,
        boolean needsCustomerReply) { }
