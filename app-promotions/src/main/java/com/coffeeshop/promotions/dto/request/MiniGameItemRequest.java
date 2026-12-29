package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.RewardType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MiniGameItemRequest {

    private Long id;

    private Long miniGameId;

    @NotBlank(message = "Tên ô thưởng không được để trống")
    @Size(max = 150)
    private String name;

    @NotNull(message = "Loại thưởng không được để trống")
    private RewardType rewardType;

    @Min(value = 1, message = "Điểm thưởng phải >= 1")
    private Long pointsAmount;

    private Long voucherId;

    @NotNull
    @Min(value = 0, message = "Số lượng phải >= 0")
    private Long quantity;

    @NotNull
    @Min(value = 1, message = "Trọng số phải >= 1")
    private Long weight;

    @NotNull
    @Min(value = 0, message = "Thứ tự hiển thị phải >= 0")
    private Long displayOrder;

    @NotBlank
    @Size(max = 20)
    private String colorHex = "#d97706";

    private boolean active = true;
}
