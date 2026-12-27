package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherScope;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherAnalyticsResponse {

    private Summary summary;
    private List<CampaignRow> campaigns;
    private List<TimeSeriesPoint> timeSeries;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Summary {
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private long ordersWithoutVoucher;
        private BigDecimal grossRevenueWithoutVoucher;
        private BigDecimal discountCost;
        private BigDecimal netRevenueWithVoucher;
        private long bundleSoldCount;
        private BigDecimal bundleRevenue;
        private BigDecimal totalRevenue;
        private BigDecimal avgOrderValueWithVoucher;
        private BigDecimal avgOrderValueWithoutVoucher;
        private double aovLiftPct;
        private BigDecimal estimatedMaxExposure;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CampaignRow {
        private Long voucherId;
        private String code;
        private String name;
        private PromotionStatus status;
        private VoucherScope voucherScope;
        private PromotionType discountType;
        private BigDecimal discountValue;
        private String customerGroupName;
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
        private BigDecimal avgOrderValue;
        private BigDecimal estimatedMaxExposure;
        private List<TimeSeriesPoint> dailySeries;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TimeSeriesPoint {
        private LocalDate date;
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
        private BigDecimal bundleRevenue;
        private BigDecimal totalRevenue;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CompareResponse {
        private LocalDate fromDate;
        private LocalDate toDate;
        private int totalDays;
        private List<String> dayLabels;
        private List<VoucherDailyCompare> vouchers;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VoucherDailyCompare {
        private Long voucherId;
        private String code;
        private String name;
        private PromotionStatus status;
        private BigDecimal totalNetRevenue;
        private BigDecimal totalDiscountCost;
        private double avgConversionRatePct;
        private List<CompareDayPoint> dailyPoints;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CompareDayPoint {
        private int dayIndex;
        private String dayLabel;
        private LocalDate date;
        private long issuedCount;
        private long redeemedCount;
        private double conversionRatePct;
        private BigDecimal discountCost;
        private BigDecimal netRevenue;
    }
}
