package com.coffeeshop.dto.response;

import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialPackage;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@code usedIn}: coffees whose active recipe uses the material, with the quantity per cup (only on the list).
 * {@code cupsLeft}: số ly pha được ít nhất trong các món dùng nguyên liệu này (null khi không món nào dùng).
 * {@code packages}: quy cách đóng gói; {@code batches}: các lô còn hàng (hạn gần nhất trước).
 * {@code expiringBatches} / {@code expiredBatches}: số lô còn hàng sắp hết hạn / đã quá hạn.
 */
public record MaterialResponse(Long id, String name, String unit, BigDecimal quantity, Integer cupsLeft, List<Usage> usedIn,
                               int expiryWarningDays, Long consumingBatchId,
                               List<Package> packages, List<MaterialBatchResponse> batches,
                               long expiringBatches, long expiredBatches, BigDecimal unitCost) {

    /** kind is always "COFFEE" */
    public record Usage(String kind, Long id, String name, BigDecimal quantity) {
    }

    public record Package(Long id, String name, BigDecimal size) {
        public static Package from(MaterialPackage p) {
            return new Package(p.getId(), p.getName(), p.getSize());
        }
    }

    public static MaterialResponse from(Material m) {
        return from(m, null, List.of(), List.of());
    }

    public static MaterialResponse from(Material m, List<Usage> usedIn, List<MaterialPackage> packages, List<MaterialBatchResponse> batches) {
        Integer cups = null;
        if (usedIn != null) {
            for (Usage u : usedIn) {
                if (u.quantity() == null || u.quantity().signum() <= 0) continue;
                int n = m.getQuantity().signum() <= 0 ? 0 : m.getQuantity().divideToIntegralValue(u.quantity()).intValue();
                cups = cups == null ? n : Math.min(cups, n);
            }
        }
        return new MaterialResponse(m.getId(), m.getName(), m.getUnit(), m.getQuantity(), cups, usedIn,
                m.getExpiryWarningDays(), m.getConsumingBatch() == null ? null : m.getConsumingBatch().getId(),
                packages.stream().map(Package::from).toList(), batches,
                batches.stream().filter(b -> "EXPIRING".equals(b.expiryStatus())).count(),
                batches.stream().filter(b -> "EXPIRED".equals(b.expiryStatus())).count(), m.getUnitCost());
    }
}
