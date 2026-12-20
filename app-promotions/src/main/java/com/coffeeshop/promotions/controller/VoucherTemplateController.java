package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.VoucherTemplateRequest;
import com.coffeeshop.promotions.dto.response.VoucherDetailResponse;
import com.coffeeshop.promotions.dto.response.VoucherTemplateResponse;
import com.coffeeshop.promotions.service.VoucherTemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/vouchers/voucher-templates")
@RequiredArgsConstructor
public class VoucherTemplateController {

    private final VoucherTemplateService voucherTemplateService;

    // --- Luồng khách hàng ---

    @GetMapping("/available")
    public ResponseEntity<List<VoucherTemplateResponse>> getAvailableForCustomer() {
        return ResponseEntity.ok(voucherTemplateService.getAvailableVoucherTemplatesForCustomer());
    }

    @PostMapping("/{id}/redeem")
    public ResponseEntity<VoucherDetailResponse> redeem(@PathVariable Long id) {
        return ResponseEntity.ok(voucherTemplateService.redeemVoucherTemplate(id));
    }

    // --- Luồng quản trị ---

    @GetMapping
    public ResponseEntity<List<VoucherTemplateResponse>> getAll() {
        return ResponseEntity.ok(voucherTemplateService.getAll());
    }

    @PostMapping
    public ResponseEntity<VoucherTemplateResponse> create(@Valid @RequestBody VoucherTemplateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(voucherTemplateService.createVoucherTemplate(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<VoucherTemplateResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody VoucherTemplateRequest request
    ) {
        return ResponseEntity.ok(voucherTemplateService.updateVoucherTemplate(id, request));
    }

    @PostMapping("/{id}/activate")
    public ResponseEntity<Void> activate(@PathVariable Long id) {
        voucherTemplateService.activeVoucherTemplate(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/end")
    public ResponseEntity<Void> end(@PathVariable Long id) {
        voucherTemplateService.endVoucherTemplate(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/clone")
    public ResponseEntity<VoucherTemplateResponse> cloneTemplate(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(voucherTemplateService.cloneVoucherTemplate(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        voucherTemplateService.deleteVoucherTemplate(id);
        return ResponseEntity.noContent().build();
    }
}
