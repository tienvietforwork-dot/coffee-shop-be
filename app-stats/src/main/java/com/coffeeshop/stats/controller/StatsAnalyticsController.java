package com.coffeeshop.stats.controller;

import com.coffeeshop.stats.service.StatsAnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class StatsAnalyticsController {
    private final StatsAnalyticsService service;

    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestParam LocalDate from, @RequestParam LocalDate to,
                                       @RequestParam(required = false) String channel,
                                       @RequestParam(required = false) String orderType) {
        return service.summary(from, to, channel, orderType);
    }

    @GetMapping("/revenue")
    public List<Map<String, Object>> revenue(@RequestParam LocalDate from, @RequestParam LocalDate to,
                                              @RequestParam(required = false) String granularity,
                                              @RequestParam(required = false) String channel,
                                              @RequestParam(required = false) String orderType) {
        return service.revenue(from, to, granularity, channel, orderType);
    }

    @GetMapping("/top-coffees")
    public List<Map<String, Object>> topCoffees(@RequestParam LocalDate from, @RequestParam LocalDate to,
                                                 @RequestParam(required = false) Long categoryId,
                                                 @RequestParam(defaultValue = "20") int limit,
                                                 @RequestParam(required = false) String channel,
                                                 @RequestParam(required = false) String orderType) {
        return service.topCoffees(from, to, categoryId, limit, channel, orderType);
    }

    @GetMapping("/channels")
    public List<Map<String, Object>> channels(@RequestParam LocalDate from, @RequestParam LocalDate to,
                                              @RequestParam(required = false) String channel,
                                              @RequestParam(required = false) String orderType) {
        return service.channels(from, to, channel, orderType);
    }

    @GetMapping("/hours")
    public List<Map<String, Object>> hours(@RequestParam LocalDate from, @RequestParam LocalDate to,
                                            @RequestParam(required = false) String channel,
                                            @RequestParam(required = false) String orderType) {
        return service.hours(from, to, channel, orderType);
    }

    @GetMapping("/coffee-categories")
    public List<Map<String, Object>> categories() {
        return service.categories();
    }
}
