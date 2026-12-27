package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record CrmCampaignRequest(
        @NotBlank @Size(max = 160) String name,
        @NotBlank @Pattern(regexp = "CAMPAIGN|JOURNEY") String campaignType,
        Long groupId,
        @NotBlank @Pattern(regexp = "EMAIL|SMS|ZALO|IN_APP") String channel,
        @NotBlank @Size(max = 200) String subject,
        @NotBlank String content,
        @Size(max = 300) String offerText,
        Boolean abTest,
        String variantAContent,
        String variantBContent,
        @DecimalMin("0.00") BigDecimal budget,
        LocalDateTime scheduledAt,
        @Size(max = 80) String zaloTemplateId,
        @Size(max = 200) String zaloParamOrder,
        @Size(max = 5) List<@Valid JourneyStepRequest> journeySteps) { }
