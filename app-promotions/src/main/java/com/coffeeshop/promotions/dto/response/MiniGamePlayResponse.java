package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.enums.RewardType;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class MiniGamePlayResponse {
    private Long itemId;
    private String label;
    private RewardType rewardType;
    private Long pointsAmount;
    private String voucherCode;
    private int remainingPoints;
}
