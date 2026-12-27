package com.coffeeshop.stats.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Discount is based on the total retail price of the required components, in VND. */
public final class BundlePricePolicy {
    private BundlePricePolicy() {}

    public static int discountPercent(BigDecimal retailTotal) {
        if (retailTotal == null || retailTotal.signum() <= 0) return 0;
        if (retailTotal.compareTo(BigDecimal.valueOf(100_000)) < 0) return 5;
        if (retailTotal.compareTo(BigDecimal.valueOf(200_000)) < 0) return 10;
        if (retailTotal.compareTo(BigDecimal.valueOf(300_000)) < 0) return 15;
        return 20;
    }

    public static BigDecimal calculate(BigDecimal retailTotal) {
        if (retailTotal == null || retailTotal.signum() <= 0) return BigDecimal.ZERO;
        return retailTotal.multiply(BigDecimal.valueOf(100L - discountPercent(retailTotal)))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }
}
