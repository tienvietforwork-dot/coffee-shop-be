package com.coffeeshop.dto.response;

import com.coffeeshop.entity.Category;
import com.coffeeshop.entity.enums.CategoryProductType;
import com.coffeeshop.entity.enums.CoffeeStatus;

import java.util.Map;

/**
 * Danh mục kèm số cà phê theo trạng thái: coffeeCount = 0 là danh mục trống, xóa được.
 * soldOutCount gồm cả món hệ thống tự "Hết món" vì thiếu nguyên liệu.
 */
public record CategoryResponse(Long id, String name, String description, CategoryProductType productType, Integer displayOrder,
                               long coffeeCount, long availableCount, long soldOutCount, long hiddenCount, long discontinuedCount) {

    public static CategoryResponse from(Category c, Map<CoffeeStatus, Long> counts) {
        long available = counts.getOrDefault(CoffeeStatus.AVAILABLE, 0L);
        long soldOut = counts.getOrDefault(CoffeeStatus.SOLD_OUT, 0L);
        long hidden = counts.getOrDefault(CoffeeStatus.HIDDEN, 0L);
        long discontinued = counts.getOrDefault(CoffeeStatus.DISCONTINUED, 0L);
        return new CategoryResponse(c.getId(), c.getName(), c.getDescription(), c.getProductType(), c.getDisplayOrder(),
                available + soldOut + hidden + discontinued, available, soldOut, hidden, discontinued);
    }
}
