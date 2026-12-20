package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.response.CustomerQualityResponse;
import com.coffeeshop.crm.repository.CustomerQualityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomerQualityService {
    private static final List<String> FIELDS = List.of("ALL", "EMAIL", "DATE_OF_BIRTH", "GENDER");
    private final CustomerQualityRepository repository;

    @Transactional(readOnly = true)
    public CustomerQualityResponse report(String field, int page, int size) {
        String normalizedField = field == null || field.isBlank() ? "ALL" : field.trim().toUpperCase();
        if (!FIELDS.contains(normalizedField)) {
            throw new IllegalArgumentException("field chỉ nhận ALL, EMAIL, DATE_OF_BIRTH hoặc GENDER");
        }
        if (page < 0) throw new IllegalArgumentException("page phải >= 0");
        if (size < 1 || size > 100) throw new IllegalArgumentException("size phải từ 1 đến 100");
        return new CustomerQualityResponse(repository.findCustomers(normalizedField, page, size),
                repository.countCustomers(normalizedField), page, size);
    }
}
