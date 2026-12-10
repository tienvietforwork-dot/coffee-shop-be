package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.CrmReferralProgramRequest;
import com.coffeeshop.crm.dto.request.CrmReferralReviewRequest;
import com.coffeeshop.crm.service.CrmCustomerProgramsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/referrals")
@RequiredArgsConstructor
public class CrmReferralController {
    private final CrmCustomerProgramsService service;

    @GetMapping("/program")
    public Map<String, Object> program() { return service.referralProgram(); }

    @PutMapping("/program")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> saveProgram(@Valid @RequestBody CrmReferralProgramRequest request) { return service.saveReferralProgram(request); }

    @GetMapping("/records")
    public List<Map<String, Object>> referrals() { return service.referrals(); }

    @PatchMapping("/records/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> review(@PathVariable Long id, @Valid @RequestBody CrmReferralReviewRequest request) { return service.reviewReferral(id, request); }

    @GetMapping("/report")
    public Map<String, Object> report() { return service.referralReport(); }
}
