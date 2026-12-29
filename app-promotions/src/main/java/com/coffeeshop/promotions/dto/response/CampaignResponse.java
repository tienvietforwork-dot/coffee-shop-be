package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.cglib.core.Local;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Data
@RequiredArgsConstructor
public class CampaignResponse {

    private Long id;
    private String code;
    private String name;
    private String description;
    private PromotionStatus status;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private AutoActivationStatus autoActivationStatus;
    private List<CampaignItemResponse> items = new ArrayList<>();

    public CampaignResponse (Campaign campaign){
        this.id = campaign.getId();
        this.code = campaign.getCode();;
        this.name = campaign.getName();
        this.description = campaign.getDescription();
        this.status = campaign.getStatus();
        this.startDate = campaign.getStartDate();
        this.endDate = campaign.getEndDate();
        this.autoActivationStatus = campaign.getAutoActivationStatus();
        this.items = campaign.getCampaignItems() != null ? campaign.getCampaignItems().stream().map(CampaignItemResponse::new).collect(Collectors.toList()) : new ArrayList<>();
    }
}
