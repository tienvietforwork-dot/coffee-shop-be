package com.coffeeshop.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BundleEffectivePriceTest {
    private final BigDecimal price = new BigDecimal("70300");
    // Hibernate's UTC JDBC timezone stores the 00:00–23:59 Vietnam promotion on Dec 27
    // as a pair of UTC timestamps in timestamp-without-time-zone columns.
    private final LocalDateTime start = LocalDateTime.of(2026, 12, 26, 17, 0);
    private final LocalDateTime end = LocalDateTime.of(2026, 12, 27, 16, 59);

    @Test
    void freeOnlyDuringPromotion() {
        assertEquals(price, BundleCartService.effectiveBundlePrice(price, start, end, start.minusSeconds(1)));
        assertEquals(BigDecimal.ZERO, BundleCartService.effectiveBundlePrice(price, start, end, start));
        assertEquals(BigDecimal.ZERO, BundleCartService.effectiveBundlePrice(price, start, end, end.minusSeconds(1)));
        assertEquals(price, BundleCartService.effectiveBundlePrice(price, start, end, end));
        assertEquals(price, BundleCartService.effectiveBundlePrice(price, null, null, start));
    }
}
