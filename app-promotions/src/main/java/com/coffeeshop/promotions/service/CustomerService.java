package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.response.CustomerGroupResponse;
import com.coffeeshop.promotions.repository.CustomerGroupRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerGroupRepository customerGroupRepository;

    @Transactional(readOnly = true)
    public List<CustomerGroupResponse> getAllCustomers() {
        return customerGroupRepository.findAll().stream()
                .map(CustomerGroupResponse::new)
                .toList();
    }
}
