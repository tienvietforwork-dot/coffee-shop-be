package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherScope;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class CampaignAnalyticsResponse {

    private Summary summary;
    private Report report;
    private List<CampaignMetricRow> campaigns;
    private PromotionOverview promotions;
    private VoucherOverview vouchers;

    @Data
    @Builder
    public static class Summary {
        private long totalCampaigns;
        private long activeCampaigns;
        private long pausedCampaigns;
        private long draftCampaigns;
        private long endedCampaigns;
        private long autoActivationEnabledCount;
        private double activeRatePct;
        private double autoActivationRatePct;
        private long totalItems;
        private long promotionItems;
        private long voucherItems;
        private long featuredItems;
    }

    @Data
    @Builder
    public static class Report {
        private String title;
        private LocalDate fromDate;
        private LocalDate toDate;
        private long activeCampaigns;
        private long totalCampaigns;
        private String highlight;
    }

    @Data
    @Builder
    public static class CampaignMetricRow {
        private Long id;
        private String code;
        private String name;
        private PromotionStatus status;
        private AutoActivationStatus autoActivationStatus;
        private LocalDateTime startDate;
        private LocalDateTime endDate;
        private long promotionCount;
        private long voucherCount;
        private long featuredCount;
        private long totalItems;
    }

    @Data
    @Builder
    public static class PromotionOverview {
        private long totalLinkedPromotions;
        private long distinctPromotions;
        private long featuredPromotionItems;
        private long activePromotions;
        private long pausedPromotions;
        private long draftPromotions;
        private long endedPromotions;
        private long usageCount;
        private long orderCount;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
        private List<PromotionMetricRow> items;
    }

    @Data
    @Builder
    public static class PromotionMetricRow {
        private Long promotionId;
        private String code;
        private String name;
        private PromotionStatus status;
        private AutoActivationStatus autoActivationStatus;
        private PromotionType discountType;
        private BigDecimal discountValue;
        private LocalDateTime startDate;
        private LocalDateTime endDate;
        private long campaignCount;
        private boolean featured;
        private long usageCount;
        private long orderCount;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
    }

    @Data
    @Builder
    public static class VoucherOverview {
        private long totalLinkedVouchers;
        private long distinctVouchers;
        private long featuredVoucherItems;
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
        private BigDecimal estimatedMaxExposure;
        private List<VoucherMetricRow> items;
    }

    @Data
    @Builder
    public static class VoucherMetricRow {
        private Long voucherId;
        private String code;
        private String name;
        private PromotionStatus status;
        private AutoActivationStatus autoActivationStatus;
        private VoucherScope voucherScope;
        private PromotionType discountType;
        private BigDecimal discountValue;
        private LocalDateTime startDate;
        private LocalDateTime endDate;
        private long campaignCount;
        private boolean featured;
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
        private BigDecimal estimatedMaxExposure;
    }
}
