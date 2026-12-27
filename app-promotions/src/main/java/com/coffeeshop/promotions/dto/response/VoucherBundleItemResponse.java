package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.VoucherBundleItem;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
public class VoucherBundleItemResponse {

    private Long id;
    private Long voucherId;
    private String voucherCode;
    private String voucherName;
    private BigDecimal voucherDiscountValue;
    private BigDecimal voucherMaxOrderValue;
    private Long voucherBundleId;
    private String voucherBundleCode;
    private String voucherBundleName;
    private Long quantityPerBundle;
    private BigDecimal bundleItemValue;

    public VoucherBundleItemResponse(VoucherBundleItem voucherBundleItem) {
        this.id = voucherBundleItem.getId();
        if (voucherBundleItem.getVoucher() != null){
            this.voucherId = voucherBundleItem.getVoucher().getId();
            this.voucherCode = voucherBundleItem.getVoucher().getCode();
            this.voucherName = voucherBundleItem.getVoucher().getName();
            this.voucherDiscountValue = voucherBundleItem.getVoucher().getDiscountValue();
            this.voucherMaxOrderValue = voucherBundleItem.getVoucher().getMaxOrderValue();
        }
        if (voucherBundleItem.getVoucherBundle() != null){
            this.voucherBundleId = voucherBundleItem.getVoucherBundle().getId();
            this.voucherBundleCode = voucherBundleItem.getVoucherBundle().getCode();
            this.voucherBundleName = voucherBundleItem.getVoucherBundle().getName();
        }

        this.quantityPerBundle = voucherBundleItem.getQuantityPerBundle();
        this.bundleItemValue = voucherBundleItem.getBundleItemValue();

    }
}
