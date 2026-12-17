package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CrmMessagePreviewRequest(
        @NotNull @Size(max = 200) String subject,
        @NotNull @Size(max = 10000) String content,
        @Size(max = 100) String fullName,
        @Size(max = 100) String brandName,
        @Size(max = 300) String offer) { }
