package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.response.CustomerGroupResponse;
import com.coffeeshop.promotions.entity.CustomerGroup;
import com.coffeeshop.promotions.service.CustomerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/vouchers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;

    @GetMapping("/customer-group")
    public ResponseEntity<List<CustomerGroupResponse>> getCustomerGroup(){
        List<CustomerGroupResponse> responses = customerService.getAllCustomers();
        return ResponseEntity.ok(responses);
    }
}
