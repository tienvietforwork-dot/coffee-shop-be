package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.VoucherBundleRegisterRequest;
import com.coffeeshop.promotions.dto.request.VoucherBundleRequest;
import com.coffeeshop.promotions.dto.response.VoucherBundleResponse;
import com.coffeeshop.promotions.service.VoucherBundleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/vouchers/voucher-bundles")
@RequiredArgsConstructor
public class VoucherBundleController {

    private final VoucherBundleService voucherBundleService;

    @GetMapping
    public ResponseEntity<List<VoucherBundleResponse>> getAll() {
        return ResponseEntity.ok(voucherBundleService.getAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<VoucherBundleResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(voucherBundleService.getById(id));
    }

    @PostMapping
    public ResponseEntity<VoucherBundleResponse> create(@Valid @RequestBody VoucherBundleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(voucherBundleService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<VoucherBundleResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody VoucherBundleRequest request
    ) {
        return ResponseEntity.ok(voucherBundleService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        voucherBundleService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/activate")
    public ResponseEntity<VoucherBundleResponse> activate(@PathVariable Long id) {
        return ResponseEntity.ok(voucherBundleService.activate(id));
    }

    @PatchMapping("/{id}/pause")
    public ResponseEntity<VoucherBundleResponse> pause(@PathVariable Long id) {
        return ResponseEntity.ok(voucherBundleService.pause(id));
    }

    @PatchMapping("/{id}/end")
    public ResponseEntity<VoucherBundleResponse> end(@PathVariable Long id) {
        return ResponseEntity.ok(voucherBundleService.end(id));
    }

    @PostMapping("/{id}/clone")
    public ResponseEntity<VoucherBundleResponse> cloneBundle(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(voucherBundleService.cloneBundle(id));
    }
    @GetMapping("/available")
    public ResponseEntity<List<VoucherBundleResponse>> getAvailableForCustomer() {
        return ResponseEntity.ok(voucherBundleService.getAvailableForCustomer());
    }

    @PostMapping("/{id}/register")
    public ResponseEntity<VoucherBundleResponse> registerBundle(
            @PathVariable Long id,
            @RequestBody(required = false) VoucherBundleRegisterRequest request
    ) {
        return ResponseEntity.ok(voucherBundleService.registerBundle(id, request));
    }


}

