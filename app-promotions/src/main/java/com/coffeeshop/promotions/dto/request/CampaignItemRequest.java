package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.CampaignScopeStatus;
import lombok.Data;

@Data
public class CampaignItemRequest {

    private Long campaign;
    private CampaignScopeStatus campaignScopeStatus;
    private Long promotion;
    private Long voucher;
    private Integer sortOrder;
    private Boolean isFeatured;
    private String note;
}
