package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.GameType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MiniGameRequest {

    @NotBlank(message = "Mã mini game không được để trống")
    @Size(max = 50)
    private String code;

    @NotBlank(message = "Tên mini game không được để trống")
    @Size(max = 150)
    private String name;

    @NotNull(message = "Loại game không được để trống")
    private GameType gameType;

    @NotNull(message = "Đối tượng khách hàng không được để trống")
    private CustomerGroupStatus customerGroupStatus;

    private Long customerGroupId;

    @Min(value = 0)
    private Long maxPlaysPerUser;

    @Min(value = 0)
    private Long quantity;

    @NotNull
    @Min(value = 1)
    private Long maxQuantity;

    @NotNull
    private LocalDateTime startDate;

    @NotNull
    private LocalDateTime endDate;

    @Valid
    private List<MiniGameItemRequest> items;
}
