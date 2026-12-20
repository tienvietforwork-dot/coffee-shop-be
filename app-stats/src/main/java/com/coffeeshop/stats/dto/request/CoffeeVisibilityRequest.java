package com.coffeeshop.stats.dto.request;

import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record CoffeeVisibilityRequest(@NotNull(message = "Chọn trạng thái sản phẩm") CoffeeStatus status,
                                      @Size(max = 255) String reason,
                                      LocalDateTime restoreAt) {
}
