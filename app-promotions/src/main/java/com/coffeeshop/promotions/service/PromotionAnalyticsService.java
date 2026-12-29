package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.response.PromotionAnalyticsResponse;
import com.coffeeshop.promotions.entity.Promotion;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.repository.PromotionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PromotionAnalyticsService {

    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<PromotionStatus> REPORT_STATUSES = Set.of(
            PromotionStatus.ACTIVE,
            PromotionStatus.PAUSED,
            PromotionStatus.ENDED
    );

    private final PromotionRepository promotionRepository;

    @Transactional(readOnly = true)
    public PromotionAnalyticsResponse getAnalytics(String fromStr, String toStr) {
        return getPromotionAnalytics(fromStr, toStr, null);
    }

    @Transactional(readOnly = true)
    public PromotionAnalyticsResponse getPromotionAnalytics(String fromStr, String toStr, Long promotionId) {
        LocalDateTime fromDate = parseFromDate(fromStr);
        LocalDateTime toDate = parseToDate(toStr);

        long days = Math.max(1, Duration.between(fromDate, toDate).toDays());
        LocalDateTime prevTo = fromDate.minusSeconds(1);
        LocalDateTime prevFrom = prevTo.minusDays(days);

        List<Promotion> targets = promotionRepository.findAll().stream()
                .filter(p -> REPORT_STATUSES.contains(p.getStatus()))
                .filter(p -> promotionId == null || promotionId.equals(p.getId()))
                .sorted(Comparator.comparingInt((Promotion p) -> statusPriority(p.getStatus())))
                .collect(Collectors.toList());

        List<PromotionAnalyticsResponse.CampaignMetric> promotions = new ArrayList<>();
        long totalUsage = 0;
        long totalOrders = 0;
        long prevOrders = 0;
        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalDiscountCost = BigDecimal.ZERO;
        BigDecimal prevRevenue = BigDecimal.ZERO;

        for (Promotion promo : targets) {
            Long promoId = promo.getId();
            long orders = safeLong(promotionRepository.countOrdersByPromotion(promoId, fromDate, toDate));
            BigDecimal revenue = safeMoney(promotionRepository.sumRevenueByPromotion(promoId, fromDate, toDate));
            BigDecimal discountCost = safeMoney(promotionRepository.sumDiscountAmountByPromotion(promoId, fromDate, toDate));
            long usage = Math.max(orders, safeInt(promo.getQuantity()));

            promotions.add(PromotionAnalyticsResponse.CampaignMetric.builder()
                    .id(promoId)
                    .code(promo.getCode())
                    .name(promo.getName())
                    .status(promo.getStatus().name())
                    .usageCount(usage)
                    .orders(orders)
                    .revenue(revenue)
                    .discountCost(discountCost)
                    .avgOrderValue(divideMoney(revenue, orders))
                    .roi(calcRoi(revenue, discountCost))
                    .build());

            totalUsage += usage;
            totalOrders += orders;
            totalRevenue = totalRevenue.add(revenue);
            totalDiscountCost = totalDiscountCost.add(discountCost);

            prevOrders += safeLong(promotionRepository.countOrdersByPromotion(promoId, prevFrom, prevTo));
            prevRevenue = prevRevenue.add(safeMoney(promotionRepository.sumRevenueByPromotion(promoId, prevFrom, prevTo)));
        }

        BigDecimal avgOrderValue = divideMoney(totalRevenue, totalOrders);
        BigDecimal nonPromoAov = safeMoney(promotionRepository.avgOrderValueWithoutPromotion(fromDate, toDate));
        BigDecimal totalRoi = calcRoi(totalRevenue, totalDiscountCost);

        long quotaPool = targets.stream()
                .mapToLong(p -> Math.max(0, safeInt(p.getMaxQuantity())))
                .sum();
        double conversionRate = quotaPool > 0
                ? Math.min(100.0, Math.round((totalOrders * 1000.0) / quotaPool) / 10.0)
                : 0.0;

        double orderGrowth = calcGrowthPercent(prevOrders, totalOrders);
        double revenueGrowth = calcMoneyGrowthPercent(prevRevenue, totalRevenue);

        int activeCount = (int) targets.stream()
                .filter(p -> p.getStatus() == PromotionStatus.ACTIVE)
                .count();

        return PromotionAnalyticsResponse.builder()
                .fromDate(fromDate.toLocalDate().toString())
                .toDate(toDate.toLocalDate().toString())
                .summary(PromotionAnalyticsResponse.Summary.builder()
                        .usageCount(totalUsage)
                        .revenue(totalRevenue)
                        .orderCount(totalOrders)
                        .avgOrderValue(avgOrderValue)
                        .nonPromoAov(nonPromoAov)
                        .conversionRate(conversionRate)
                        .discountCost(totalDiscountCost)
                        .roi(totalRoi)
                        .build())
                .comparison(PromotionAnalyticsResponse.PeriodComparison.builder()
                        .baselineOrders(prevOrders)
                        .orderGrowthPercent(orderGrowth)
                        .baselineRevenue(prevRevenue)
                        .revenueGrowthPercent(revenueGrowth)
                        .aovDiff(avgOrderValue.subtract(nonPromoAov))
                        .build())
                .feedback(PromotionAnalyticsResponse.FeedbackStats.builder()
                        .participatingCustomers(totalOrders)
                        .repeatCustomers(0)
                        .repeatRate(0.0)
                        .note("Thống kê theo đợt giảm giá")
                        .build())
                .campaigns(promotions)
                .report(PromotionAnalyticsResponse.ReportSummary.builder()
                        .title("Báo cáo hiệu quả đợt giảm giá")
                        .totalCampaigns(promotions.size())
                        .activeCampaigns(activeCount)
                        .netContribution(totalRevenue.subtract(totalDiscountCost))
                        .highlight(promotions.isEmpty()
                                ? "Chưa có dữ liệu đợt giảm giá"
                                : "ROI tổng: " + totalRoi + "%")
                        .build())
                .build();
    }

    private LocalDateTime parseFromDate(String fromStr) {
        return (fromStr != null && !fromStr.isBlank())
                ? LocalDate.parse(fromStr).atStartOfDay()
                : LocalDateTime.now(APP_ZONE).minusDays(30);
    }

    private LocalDateTime parseToDate(String toStr) {
        return (toStr != null && !toStr.isBlank())
                ? LocalDate.parse(toStr).atTime(23, 59, 59)
                : LocalDateTime.now(APP_ZONE);
    }

    private int statusPriority(PromotionStatus status) {
        if (status == null) return 5;
        return switch (status) {
            case ACTIVE -> 1;
            case PAUSED -> 2;
            case DRAFT -> 3;
            case ENDED -> 4;
        };
    }

    private BigDecimal divideMoney(BigDecimal amount, long count) {
        if (count <= 0) return BigDecimal.ZERO;
        return safeMoney(amount).divide(BigDecimal.valueOf(count), 2);
    }

    private BigDecimal calcRoi(BigDecimal revenue, BigDecimal cost) {
        if (cost == null || cost.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        return safeMoney(revenue)
                .subtract(cost)
                .multiply(BigDecimal.valueOf(100))
                .divide(cost, 2);
    }

    private double calcGrowthPercent(long previous, long current) {
        if (previous > 0) {
            return Math.round(((double) (current - previous) / previous) * 1000.0) / 10.0;
        }
        return current > 0 ? 100.0 : 0.0;
    }

    private double calcMoneyGrowthPercent(BigDecimal previous, BigDecimal current) {
        BigDecimal prev = safeMoney(previous);
        BigDecimal curr = safeMoney(current);
        if (prev.compareTo(BigDecimal.ZERO) > 0) {
            return curr.subtract(prev)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(prev, 1)
                    .doubleValue();
        }
        return curr.compareTo(BigDecimal.ZERO) > 0 ? 100.0 : 0.0;
    }

    private int safeInt(Integer value) {
        return value != null ? value : 0;
    }

    private long safeLong(Long value) {
        return value != null ? value : 0L;
    }

    private BigDecimal safeMoney(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
