package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.response.PromotionAnalyticsResponse;
import com.coffeeshop.promotions.service.PromotionAnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/promotions")
public class PromotionAnalyticsController {

    private final PromotionAnalyticsService promotionAnalyticsService;

    @GetMapping("/analytics")
    public ResponseEntity<PromotionAnalyticsResponse> getPromotionAnalyticsOverview(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Long promotionId) {
        return ResponseEntity.ok(promotionAnalyticsService.getPromotionAnalytics(from, to, promotionId));
    }
}
