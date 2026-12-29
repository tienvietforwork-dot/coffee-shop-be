package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.PromotionScope;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class PromotionRequest {
    private String code;
    private String name;
    private String description;
    private PromotionScope applyScope;
    private PromotionType discountType;
    private BigDecimal discountPercent;
    private int quantity;
    private int maxQuantity;
    private BigDecimal minOrderAmount;
    private BigDecimal maxOrderAmount;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private PromotionStatus status;
    private AutoActivationStatus autoActivationStatus;
    private List<PromotionItemRequest> items;
}
