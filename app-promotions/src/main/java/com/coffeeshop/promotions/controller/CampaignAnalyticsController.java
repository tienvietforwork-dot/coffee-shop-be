package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.response.CampaignAnalyticsResponse;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.service.CampaignAnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/campaigns/analytics")
@RequiredArgsConstructor
public class CampaignAnalyticsController {

    private final CampaignAnalyticsService campaignAnalyticsService;

    @GetMapping
    public CampaignAnalyticsResponse overview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) Long campaignId,
            @RequestParam(required = false) PromotionStatus status
    ) {
        LocalDate resolvedFrom = from != null ? from : fromDate;
        LocalDate resolvedTo = to != null ? to : toDate;
        return campaignAnalyticsService.getAnalytics(resolvedFrom, resolvedTo, campaignId, status);
    }

    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) Long campaignId,
            @RequestParam(required = false) PromotionStatus status
    ) {
        LocalDate resolvedFrom = from != null ? from : fromDate;
        LocalDate resolvedTo = to != null ? to : toDate;
        return campaignAnalyticsService.exportExcel(resolvedFrom, resolvedTo, campaignId, status);
    }
}
