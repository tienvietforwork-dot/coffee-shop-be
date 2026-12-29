package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.CampaignItem;
import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.CampaignScopeStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import lombok.Data;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@RequiredArgsConstructor
public class CampaignItemResponse {

    private Long id;
    private Long campaignId;
    private String campaignCode;
    private String campaignName;
    private CampaignScopeStatus campaignScopeStatus;
    private Long promotionId;
    private String promotionCode;
    private String promotionName;
    private Long voucherId;
    private String voucherCode;
    private String voucherName;
    private PromotionType discountType;
    private BigDecimal discountPercent;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private PromotionStatus status;
    private AutoActivationStatus autoActivationStatus;
    private Integer sortOrder;
    private Boolean isFeatured;
    private String note;

    public CampaignItemResponse (CampaignItem item){
        this.id = item.getId();
        if (item.getCampaign() != null){
            this.campaignId = item.getCampaign().getId();
            this.campaignCode = item.getCampaign().getCode();
            this.campaignName = item.getCampaign().getName();
        }
        this.campaignScopeStatus = item.getCampaignScopeStatus();
        if (item.getPromotion() != null){
            this.promotionId = item.getPromotion().getId();
            this.promotionCode = item.getPromotion().getCode();
            this.promotionName = item.getPromotion().getName();
            this.discountType = item.getPromotion().getDiscountType();
            this.discountPercent = item.getPromotion().getDiscountPercent();
            this.startDate = item.getPromotion().getStartDate();
            this.endDate = item.getPromotion().getEndDate();
            this.status = item.getPromotion().getStatus();
            this.autoActivationStatus = item.getPromotion().getAutoActivationStatus();
        }
        if (item.getVoucher() != null){
            this.voucherId = item.getVoucher().getId();
            this.voucherCode = item.getVoucher().getCode();
            this.voucherName = item.getVoucher().getName();
            this.discountType = item.getVoucher().getDiscountType();
            this.discountPercent = item.getVoucher().getDiscountValue();
            this.startDate = item.getVoucher().getStartDate();
            this.endDate = item.getVoucher().getEndDate();
            this.status = item.getVoucher().getStatus();
            this.autoActivationStatus = item.getVoucher().getAutoActivationStatus();
        }
        this.sortOrder = item.getSortOrder();
        this.isFeatured = item.getIsFeatured();
        this.note = item.getNote();
    }
}
