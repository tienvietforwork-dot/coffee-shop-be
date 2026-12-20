package com.coffeeshop.stats.controller;

import com.coffeeshop.stats.service.StatsDailySnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/daily-snapshots")
public class StatsDailySnapshotController {
    private final StatsDailySnapshotService service;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return service.list(from, to);
    }

    @PostMapping("/rebuild")
    public Map<String, Object> rebuild(@RequestParam LocalDate date) {
        return service.rebuild(date);
    }
}
