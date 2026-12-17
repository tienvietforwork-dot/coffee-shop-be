package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.NotificationConsentRequest;
import com.coffeeshop.crm.service.CrmConsentService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CrmConsentController {
    private final CrmConsentService service;

    @GetMapping("/api/v1/customer-portal/notification-preferences")
    public List<Map<String,Object>> preferences(Authentication auth){return service.preferences(auth.getName());}

    @PutMapping("/api/v1/customer-portal/notification-preferences")
    public Map<String,Object> consent(@Valid @RequestBody NotificationConsentRequest request,Authentication auth){return service.saveConsent(auth.getName(),request);}

    @GetMapping("/api/v1/privacy/consent-history")
    public List<Map<String,Object>> history(@RequestParam(required=false) Long customerId){return service.history(customerId);}
}
