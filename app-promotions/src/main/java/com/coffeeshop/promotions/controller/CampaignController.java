package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.CampaignRequest;
import com.coffeeshop.promotions.dto.response.ActiveCampaignResponse;
import com.coffeeshop.promotions.dto.response.CampaignResponse;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.service.CampaignService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/campaigns")
@RequiredArgsConstructor
public class CampaignController {

    private final CampaignService campaignService;

    @GetMapping
    public ResponseEntity<List<CampaignResponse>> getAll() {
        return ResponseEntity.ok(campaignService.getAll());
    }

    /** Trang chủ của khách: chỉ chiến dịch đang chạy. */
    @GetMapping("/active")
    public ResponseEntity<List<ActiveCampaignResponse>> getActive() {
        return ResponseEntity.ok(campaignService.getActive());
    }

    @GetMapping("/{id}")
    public ResponseEntity<CampaignResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(campaignService.findById(id));
    }

    @PostMapping
    public ResponseEntity<CampaignResponse> create(@Valid @RequestBody CampaignRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(campaignService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CampaignResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody CampaignRequest request) {
        return ResponseEntity.ok(campaignService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        campaignService.deleteDraft(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/activate")
    public ResponseEntity<CampaignResponse> activate(@PathVariable Long id) {
        return ResponseEntity.ok(campaignService.activate(id));
    }

    @PatchMapping("/{id}/pause")
    public ResponseEntity<CampaignResponse> pause(@PathVariable Long id) {
        return ResponseEntity.ok(campaignService.pause(id));
    }

    @PatchMapping("/{id}/end")
    public ResponseEntity<CampaignResponse> end(@PathVariable Long id) {
        return ResponseEntity.ok(campaignService.end(id));
    }

    @PatchMapping("/{id}/auto-activation")
    public ResponseEntity<CampaignResponse> setAutoActivation(
            @PathVariable Long id,
            @RequestParam boolean enabled) {
        return ResponseEntity.ok(campaignService.setAutoActivation(id, enabled));
    }

    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) PromotionStatus status
    ) {
        return campaignService.exportExcel(fromDate, toDate, status);
    }

}
