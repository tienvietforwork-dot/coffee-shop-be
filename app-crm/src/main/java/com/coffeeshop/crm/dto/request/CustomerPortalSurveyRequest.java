package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CustomerPortalSurveyRequest(
        @NotNull @Min(1) @Max(5) Integer satisfactionScore,
        @NotNull @Min(0) @Max(10) Integer recommendationScore,
        @Size(max = 7) List<@Pattern(regexp = "QUALITY|SERVICE|WAIT_TIME|DELIVERY|PRICE|ATMOSPHERE|OTHER") String> surveyChoices,
        @Size(max = 2000) String content
) { }
