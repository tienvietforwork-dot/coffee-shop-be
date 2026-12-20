package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CrmMessageTemplateRequest(
        @NotBlank @Size(max = 160) String name,
        @NotBlank @Pattern(regexp = "EMAIL|SMS|ZALO|IN_APP") String channel,
        @Size(max = 200) String subject,
        @NotBlank @Size(max = 10000) String content,
        @Size(max = 500) String description,
        boolean active) { }
