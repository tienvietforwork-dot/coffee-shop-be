package com.coffeeshop.crm.dto.response;

import java.time.LocalDate;
import java.util.List;

public record CustomerQualityResponse(
        List<CustomerQualityItem> content,
        long totalElements,
        int page,
        int size
) {
    public record CustomerQualityItem(
            Long id,
            String fullName,
            String phone,
            String email,
            LocalDate dateOfBirth,
            String gender,
            int qualityScore,
            List<String> issues
    ) { }
}
