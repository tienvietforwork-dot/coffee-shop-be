package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.CustomerRetentionPolicyRequest;
import com.coffeeshop.crm.service.CustomerRetentionService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/customers/retention")
@RequiredArgsConstructor
public class CustomerRetentionController {
    private final CustomerRetentionService service;

    @GetMapping("/policy")
    public Map<String, Object> policy() { return service.policy(); }

    @PutMapping("/policy")
    public Map<String, Object> savePolicy(@Valid @RequestBody CustomerRetentionPolicyRequest request, Authentication authentication) {
        return service.savePolicy(request, authentication.getName());
    }

    @GetMapping("/preview")
    public Map<String, Object> preview() { return service.preview(); }

    @GetMapping("/runs")
    public List<Map<String, Object>> runs() { return service.runs(); }

    @PostMapping("/run")
    public Map<String, Object> run(Authentication authentication) { return service.runNow(authentication.getName()); }
}
