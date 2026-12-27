package com.coffeeshop.stats.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.coffeeshop.stats.entity.ProductBundle;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BundlePricePolicyTest {
    @Test void freePeriodIsInclusiveAtStartAndExclusiveAtEnd() {
        ProductBundle bundle = new ProductBundle();
        LocalDateTime start = LocalDateTime.of(2026, 12, 31, 8, 0);
        LocalDateTime end = start.plusDays(1);
        bundle.setBundlePrice(new BigDecimal("90000"));
        bundle.setFreeStartsAt(start);
        bundle.setFreeEndsAt(end);
        assertEquals(new BigDecimal("90000"), bundle.effectivePrice(start.minusSeconds(1)));
        assertEquals(BigDecimal.ZERO, bundle.effectivePrice(start));
        assertEquals(BigDecimal.ZERO, bundle.effectivePrice(end.minusSeconds(1)));
        assertEquals(new BigDecimal("90000"), bundle.effectivePrice(end));
    }
    @Test void appliesEachTierAtItsBoundary() {
        assertPrice("99999", 5, "94999");
        assertPrice("100000", 10, "90000");
        assertPrice("199999", 10, "179999");
        assertPrice("200000", 15, "170000");
        assertPrice("299999", 15, "254999");
        assertPrice("300000", 20, "240000");
        assertPrice("450000", 20, "360000");
    }

    @Test void handlesMissingOrZeroTotal() {
        assertEquals(0, BundlePricePolicy.discountPercent(null));
        assertEquals(BigDecimal.ZERO, BundlePricePolicy.calculate(BigDecimal.ZERO));
    }

    private void assertPrice(String total, int percent, String expected) {
        BigDecimal retail = new BigDecimal(total);
        assertEquals(percent, BundlePricePolicy.discountPercent(retail));
        assertEquals(new BigDecimal(expected), BundlePricePolicy.calculate(retail));
    }
}
