package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import lombok.Data;
import org.springframework.cglib.core.Local;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class CampaignRequest {

    private String code;
    private String name;
    private String description;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private AutoActivationStatus status;
    private List<CampaignItemRequest> campaignItems;

}
