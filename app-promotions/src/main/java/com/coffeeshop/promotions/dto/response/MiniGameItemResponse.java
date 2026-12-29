package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.MiniGameItem;
import com.coffeeshop.promotions.entity.enums.RewardType;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class MiniGameItemResponse {

    private Long id;
    private Long miniGameId;
    private String name;
    private RewardType rewardType;
    private Long pointsAmount;
    private Long voucherId;
    private String voucherCode;
    private Long quantity;
    private Long weight;
    private Long displayOrder;
    private String colorHex;
    private boolean active;

    public static MiniGameItemResponse from(MiniGameItem item) {
        return MiniGameItemResponse.builder()
                .id(item.getId())
                .miniGameId(item.getMiniGame() != null ? item.getMiniGame().getId() : null)
                .name(item.getName())
                .rewardType(item.getRewardType())
                .pointsAmount(item.getPointsAmount())
                .voucherId(item.getVoucher() != null ? item.getVoucher().getId() : null)
                .voucherCode(item.getVoucher() != null ? item.getVoucher().getCode() : null)
                .quantity(item.getQuantity())
                .weight(item.getWeight())
                .displayOrder(item.getDisplayOrder())
                .colorHex(item.getColorHex())
                .active(item.isActive())
                .build();
    }
}
