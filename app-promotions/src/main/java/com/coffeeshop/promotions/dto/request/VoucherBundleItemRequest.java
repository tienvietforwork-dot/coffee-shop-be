package com.coffeeshop.promotions.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class VoucherBundleItemRequest {

    private Long id;

    @NotNull
    private Long voucherId;

    @NotNull
    @Min(1)
    private Long quantityPerBundle;
}
