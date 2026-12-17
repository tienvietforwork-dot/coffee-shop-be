package com.coffeeshop.stats.dto.response;

import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.enums.CategoryProductType;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CoffeePlacementResponse(Long id, Long categoryId, String categoryName, CategoryProductType categoryType, String name, Long imageId,
                                      String imageUrl, BigDecimal price, String description, CoffeeStatus status,
                                      boolean autoSoldOut, String visibilityReason, LocalDateTime restoreAt) {

    public static CoffeePlacementResponse from(Coffee coffee) {
        return new CoffeePlacementResponse(coffee.getId(), coffee.getCategory().getId(), coffee.getCategory().getName(), coffee.getCategory().getProductType(),
                coffee.getName(), coffee.getImageId(), coffee.imageSrc(), coffee.getPrice(), coffee.getDescription(),
                coffee.getStatus(), coffee.isAutoSoldOut(), coffee.getVisibilityReason(), coffee.getVisibleAt());
    }
}
