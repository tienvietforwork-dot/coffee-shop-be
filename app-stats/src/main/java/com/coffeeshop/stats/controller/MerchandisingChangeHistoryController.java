package com.coffeeshop.stats.controller;

import com.coffeeshop.stats.service.MerchandisingChangeHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/merchandising/history")
public class MerchandisingChangeHistoryController {
    private final MerchandisingChangeHistoryService history;

    @GetMapping("/{entityType}/{entityId}")
    public List<Map<String, Object>> history(@PathVariable String entityType, @PathVariable Long entityId) {
        if (!List.of("PLACEMENT", "SCHEDULE", "BUNDLE", "RECOMMENDATION").contains(entityType)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Loại lịch sử không hợp lệ");
        }
        return history.history(entityType, entityId);
    }
}
