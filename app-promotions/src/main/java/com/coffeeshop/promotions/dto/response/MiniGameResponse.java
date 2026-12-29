package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.MiniGame;
import com.coffeeshop.promotions.entity.MiniGameItem;
import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.GameType;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

@Data
@Builder
public class MiniGameResponse {

    private Long id;
    private String code;
    private String name;
    private GameType gameType;
    private PromotionStatus status;
    private CustomerGroupStatus customerGroupStatus;
    private Long customerGroupId;
    private Long maxPlaysPerUser;
    private Long quantity;
    private Long maxQuantity;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private List<MiniGameItemResponse> items;

    public static MiniGameResponse from(MiniGame game, List<MiniGameItem> items) {
        List<MiniGameItemResponse> mapped = items == null
                ? Collections.emptyList()
                : items.stream().map(MiniGameItemResponse::from).toList();

        return MiniGameResponse.builder()
                .id(game.getId())
                .code(game.getCode())
                .name(game.getName())
                .gameType(game.getGameType())
                .status(game.getStatus())
                .customerGroupStatus(game.getCustomerGroupStatus())
                .customerGroupId(game.getCustomerGroupId())
                .maxPlaysPerUser(game.getMaxPlaysPerUser())
                .quantity(game.getQuantity())
                .maxQuantity(game.getMaxQuantity())
                .startDate(game.getStartDate())
                .endDate(game.getEndDate())
                .items(mapped)
                .build();
    }
}
