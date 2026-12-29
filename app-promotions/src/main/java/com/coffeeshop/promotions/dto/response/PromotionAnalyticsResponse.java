package com.coffeeshop.promotions.dto.response;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
public class PromotionAnalyticsResponse {
    private String fromDate;
    private String toDate;
    private Summary summary;
    private PeriodComparison comparison;
    private FeedbackStats feedback;
    private List<CampaignMetric> campaigns;
    private ReportSummary report;

    @Data
    @Builder
    public static class Summary {
        private long usageCount;          // 1. Lượt sử dụng (tổng quantity đã dùng)
        private BigDecimal revenue;         // 2. Doanh thu có promotion
        private long orderCount;            // 3. Số đơn có promotion
        private BigDecimal avgOrderValue;   // 4. AOV đơn có promotion
        private BigDecimal nonPromoAov;     // 4. AOV đơn không promotion (tham chiếu)
        private double conversionRate;      // 6. Tỷ lệ chuyển đổi (%)
        private BigDecimal discountCost;    // 8. Chi phí khuyến mãi
        private BigDecimal roi;             // 9. ROI (%)
    }

    @Data
    @Builder
    public static class PeriodComparison {
        private long baselineOrders;
        private double orderGrowthPercent;          // 3. % tăng số lượng đơn
        private BigDecimal baselineRevenue;
        private double revenueGrowthPercent;        // 2. % tăng doanh thu
        private BigDecimal aovDiff;                 // 4. Chênh lệch AOV
    }

    @Data
    @Builder
    public static class FeedbackStats {
        private long participatingCustomers;        // 5. Khách tham gia
        private long repeatCustomers;               // Khách quay lại
        private double repeatRate;                  // % khách quay lại
        private String note;                        // Ghi chú nếu chưa có bảng rating riêng
    }

    @Data
    @Builder
    public static class CampaignMetric {
        private Long id;
        private String code;
        private String name;
        private String status;
        private long usageCount;
        private long orders;
        private BigDecimal revenue;
        private BigDecimal discountCost;
        private BigDecimal avgOrderValue;
        private BigDecimal roi;
    }

    @Data
    @Builder
    public static class ReportSummary {
        private String title;
        private int totalCampaigns;
        private int activeCampaigns;
        private BigDecimal netContribution;         // Doanh thu - Chi phí khuyến mãi
        private String highlight;
    }
}
