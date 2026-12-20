package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.response.VoucherAnalyticsResponse;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherScope;
import com.coffeeshop.promotions.service.VoucherAnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/vouchers/analytics")
@RequiredArgsConstructor
public class VoucherAnalyticsController {

    private final VoucherAnalyticsService voucherAnalyticsService;

    @GetMapping
    public VoucherAnalyticsResponse getAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) VoucherScope voucherScope,
            @RequestParam(required = false) PromotionType discountType,
            @RequestParam(required = false) Long customerGroupId
    ) {
        return voucherAnalyticsService.getAnalytics(from, to, voucherScope, discountType, customerGroupId);
    }

    @GetMapping("/compare")
    public VoucherAnalyticsResponse.CompareResponse compareByDay(
            @RequestParam List<Long> voucherIds,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return voucherAnalyticsService.compareVouchersByDay(voucherIds, fromDate, toDate);
    }

    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) VoucherScope voucherScope,
            @RequestParam(required = false) PromotionType discountType,
            @RequestParam(required = false) Long customerGroupId
    ) {
        return voucherAnalyticsService.exportExcel(from, to, voucherScope, discountType, customerGroupId);
    }

    @GetMapping("/export/word")
    public ResponseEntity<byte[]> exportWord(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) VoucherScope voucherScope,
            @RequestParam(required = false) PromotionType discountType,
            @RequestParam(required = false) Long customerGroupId
    ) {
        return voucherAnalyticsService.exportWord(from, to, voucherScope, discountType, customerGroupId);
    }
}
