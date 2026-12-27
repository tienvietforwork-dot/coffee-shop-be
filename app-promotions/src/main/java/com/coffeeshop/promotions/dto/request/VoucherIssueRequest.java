package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.VoucherRecipientType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class VoucherIssueRequest {

    @NotNull(message = "Loại người nhận không được để trống")
    private VoucherRecipientType recipientType;

    private List<Long> customerIds;
    private Long customerGroupId;

    @NotNull(message = "Số voucher mỗi khách nhận không được để trống")
    @Min(value = 1, message = "Số voucher mỗi khách nhận phải lớn hơn 0")
    private Integer quantityPerCustomer;
}
