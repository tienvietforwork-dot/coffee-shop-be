package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;

import java.time.LocalDateTime;

/** Chiến dịch đang chạy cho banner trang chủ; không trả mã voucher và cấu hình nội bộ. */
public record ActiveCampaignResponse(Long id, String code, String name, String description, PromotionStatus status,
                                     LocalDateTime startDate, LocalDateTime endDate, long featuredCount) {

    public static ActiveCampaignResponse of(Campaign c) {
        long featured = c.getCampaignItems() == null ? 0
                : c.getCampaignItems().stream().filter(i -> Boolean.TRUE.equals(i.getIsFeatured())).count();
        return new ActiveCampaignResponse(c.getId(), c.getCode(), c.getName(), c.getDescription(), c.getStatus(),
                c.getStartDate(), c.getEndDate(), featured);
    }
}
