package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VoucherBundleRequest {

    @Size(max = 50)
    private String code;

    @NotBlank
    @Size(max = 150)
    private String name;

    @NotNull
    @DecimalMin(value = "0.0", inclusive = true)
    private BigDecimal price;

    @NotNull
    @Min(1)
    private Integer validDays;

    @NotNull
    @Min(1)
    private Integer maxQuantity;

    @NotNull
    private CustomerGroupStatus customerGroupStatus;

    private Long customerGroupId;

    @Valid
    @NotEmpty
    @Builder.Default
    @JsonAlias("voucherBundleItems")
    private List<VoucherBundleItemRequest> items = new ArrayList<>();
}
