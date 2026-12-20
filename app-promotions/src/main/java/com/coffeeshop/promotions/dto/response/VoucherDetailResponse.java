package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.VoucherDetail;
import com.coffeeshop.promotions.entity.enums.IncidentType;
import com.coffeeshop.promotions.entity.enums.IndentSeverity;
import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class VoucherDetailResponse {

    private Long id;
    private Long voucherId;
    private String voucherName;
    private String voucherCode;
    private Long orderId;
    private String orderCode;
    private Long customerId;
    private String customerName;
    private String customerPhone;
    private String code;
    private VoucherStatus status;
    private LocalDateTime issuedAt;
    private LocalDateTime expiresAt;

    private VoucherSourceType voucherSourceType;
    private Long giftedBy;
    private Long voucherTemplateId;

    public VoucherDetailResponse(VoucherDetail voucherDetail) {

        this.id = voucherDetail.getId();
        if (voucherDetail.getVoucher() != null) {
            this.voucherId = voucherDetail.getVoucher().getId();
            this.voucherName = voucherDetail.getVoucher().getName();
            this.voucherCode = voucherDetail.getVoucher().getCode();
        }
        if (voucherDetail.getOrder() != null){
            this.orderId = voucherDetail.getOrder().getId();
            this.orderCode = voucherDetail.getOrder().getCode();
        }
        if (voucherDetail.getCustomer() != null) {
            this.customerId = voucherDetail.getCustomer().getId();
            this.customerName = voucherDetail.getCustomer().getFullName();
            this.customerPhone = voucherDetail.getCustomer().getPhone();
        }

        this.code = voucherDetail.getCode();
        this.status = voucherDetail.getStatus();
        this.issuedAt = voucherDetail.getIssuedAt();
        this.expiresAt = voucherDetail.getExpiresAt();
        this.voucherSourceType = voucherDetail.getVoucherSourceType();
        this.giftedBy = voucherDetail.getGiftedBy();
        this.voucherTemplateId = voucherDetail.getVoucherTemplateId();

    }
}