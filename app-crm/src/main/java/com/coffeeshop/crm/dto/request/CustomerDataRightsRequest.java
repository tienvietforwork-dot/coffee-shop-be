package com.coffeeshop.crm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CustomerDataRightsRequest(
        @NotBlank @Pattern(regexp = "CORRECT|DELETE") String requestType,
        @Size(max = 2000) String details,
        @Size(max = 6) List<String> scopeCodes,
        @Pattern(regexp = "DATE_OF_BIRTH|GENDER|DESCRIPTION") String requestField,
        @Size(max = 10000) String requestedValue,
        Boolean deleteConfirmed) { }
