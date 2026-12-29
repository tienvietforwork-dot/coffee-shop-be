package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.response.CampaignAnalyticsResponse;
import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.CampaignItem;
import com.coffeeshop.promotions.entity.Promotion;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.CampaignScopeStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.exception.BadRequestException;
import com.coffeeshop.promotions.export.ExcelSheet;
import com.coffeeshop.promotions.repository.CampaignRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CampaignAnalyticsService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter EXPORT_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CampaignRepository campaignRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public CampaignAnalyticsResponse getAnalytics(
            LocalDate fromDate,
            LocalDate toDate,
            Long campaignId,
            PromotionStatus status
    ) {
        LocalDate end = toDate != null ? toDate : LocalDate.now(VN_ZONE);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(29);
        if (end.isBefore(start)) {
            throw new BadRequestException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
        }

        LocalDateTime filterStart = start.atStartOfDay();
        LocalDateTime filterEnd = end.atTime(LocalTime.MAX);

        List<Campaign> filtered = campaignRepository.findAll().stream()
                .filter(c -> campaignId == null || campaignId.equals(c.getId()))
                .filter(c -> status == null || status == c.getStatus())
                .filter(c -> matchesDateRange(c, filterStart, filterEnd))
                .sorted(Comparator
                        .comparingInt((Campaign c) -> getStatusPriority(c.getStatus()))
                        .thenComparing(Campaign::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        long activeCount = 0;
        long pausedCount = 0;
        long draftCount = 0;
        long endedCount = 0;
        long autoEnabledCount = 0;
        long totalItems = 0;
        long totalPromotions = 0;
        long totalVouchers = 0;
        long totalFeatured = 0;

        List<CampaignAnalyticsResponse.CampaignMetricRow> rows = new ArrayList<>(filtered.size());
        Map<Long, PromotionAcc> promoAccMap = new LinkedHashMap<>();
        Map<Long, VoucherAcc> voucherAccMap = new LinkedHashMap<>();

        for (Campaign c : filtered) {
            PromotionStatus cStatus = c.getStatus();
            if (cStatus == PromotionStatus.ACTIVE) activeCount++;
            else if (cStatus == PromotionStatus.PAUSED) pausedCount++;
            else if (cStatus == PromotionStatus.DRAFT) draftCount++;
            else if (cStatus == PromotionStatus.ENDED) endedCount++;

            if (c.getAutoActivationStatus() == AutoActivationStatus.ENABLED) {
                autoEnabledCount++;
            }

            List<CampaignItem> items = c.getCampaignItems() != null ? c.getCampaignItems() : List.of();
            long promoCnt = 0;
            long voucherCnt = 0;
            long featuredCnt = 0;

            for (CampaignItem item : items) {
                boolean isFeatured = Boolean.TRUE.equals(item.getIsFeatured());
                if (isFeatured) {
                    featuredCnt++;
                }

                boolean isVoucher = item.getCampaignScopeStatus() == CampaignScopeStatus.VOUCHER
                        || (item.getPromotion() == null && item.getVoucher() != null);

                if (isVoucher && item.getVoucher() != null) {
                    voucherCnt++;
                    Voucher v = item.getVoucher();
                    if (v.getId() != null) {
                        VoucherAcc acc = voucherAccMap.computeIfAbsent(v.getId(), id -> new VoucherAcc(v));
                        acc.linkedCount++;
                        if (c.getId() != null) acc.campaignIds.add(c.getId());
                        acc.featured |= isFeatured;
                    }
                } else if (item.getPromotion() != null) {
                    promoCnt++;
                    Promotion p = item.getPromotion();
                    if (p.getId() != null) {
                        PromotionAcc acc = promoAccMap.computeIfAbsent(p.getId(), id -> new PromotionAcc(p));
                        acc.linkedCount++;
                        if (c.getId() != null) acc.campaignIds.add(c.getId());
                        acc.featured |= isFeatured;
                    }
                }
            }

            totalItems += items.size();
            totalPromotions += promoCnt;
            totalVouchers += voucherCnt;
            totalFeatured += featuredCnt;

            rows.add(CampaignAnalyticsResponse.CampaignMetricRow.builder()
                    .id(c.getId())
                    .code(c.getCode())
                    .name(c.getName())
                    .status(cStatus)
                    .autoActivationStatus(c.getAutoActivationStatus())
                    .startDate(c.getStartDate())
                    .endDate(c.getEndDate())
                    .promotionCount(promoCnt)
                    .voucherCount(voucherCnt)
                    .featuredCount(featuredCnt)
                    .totalItems(items.size())
                    .build());
        }

        CampaignAnalyticsResponse.PromotionOverview promotionOverview = buildPromotionOverview(promoAccMap);
        CampaignAnalyticsResponse.VoucherOverview voucherOverview = buildVoucherOverview(voucherAccMap, filterStart, filterEnd);

        long totalCampaigns = filtered.size();
        double activeRatePct = pct(activeCount, totalCampaigns);
        double autoRatePct = pct(autoEnabledCount, totalCampaigns);

        CampaignAnalyticsResponse.Summary summary = CampaignAnalyticsResponse.Summary.builder()
                .totalCampaigns(totalCampaigns)
                .activeCampaigns(activeCount)
                .pausedCampaigns(pausedCount)
                .draftCampaigns(draftCount)
                .endedCampaigns(endedCount)
                .autoActivationEnabledCount(autoEnabledCount)
                .activeRatePct(activeRatePct)
                .autoActivationRatePct(autoRatePct)
                .totalItems(totalItems)
                .promotionItems(totalPromotions)
                .voucherItems(totalVouchers)
                .featuredItems(totalFeatured)
                .build();

        String highlight = totalCampaigns == 0
                ? "Chưa có chiến dịch trong khoảng thời gian này"
                : totalFeatured + " mục nổi bật · " + promotionOverview.getDistinctPromotions() + " KM · " + voucherOverview.getDistinctVouchers() + " voucher";

        CampaignAnalyticsResponse.Report report = CampaignAnalyticsResponse.Report.builder()
                .title("Báo cáo hiệu quả chiến dịch")
                .fromDate(start)
                .toDate(end)
                .activeCampaigns(activeCount)
                .totalCampaigns(totalCampaigns)
                .highlight(highlight)
                .build();

        return CampaignAnalyticsResponse.builder()
                .summary(summary)
                .report(report)
                .campaigns(rows)
                .promotions(promotionOverview)
                .vouchers(voucherOverview)
                .build();
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportExcel(
            LocalDate fromDate,
            LocalDate toDate,
            Long campaignId,
            PromotionStatus status
    ) {
        CampaignAnalyticsResponse data = getAnalytics(fromDate, toDate, campaignId, status);
        CampaignAnalyticsResponse.Summary s = data.getSummary();
        CampaignAnalyticsResponse.Report r = data.getReport();
        CampaignAnalyticsResponse.PromotionOverview p = data.getPromotions();
        CampaignAnalyticsResponse.VoucherOverview v = data.getVouchers();

        long days = r.getToDate().toEpochDay() - r.getFromDate().toEpochDay() + 1;

        ExcelSheet sheet = new ExcelSheet("ThongKeChienDich")
                .title("BÁO CÁO THỐNG KÊ CHIẾN DỊCH")
                .line("Khoảng thời gian: " + r.getFromDate().format(EXPORT_DATE_FMT)
                        + " - " + r.getToDate().format(EXPORT_DATE_FMT) + " (" + days + " ngày)")
                .line("Tổng: " + s.getTotalCampaigns() + " chiến dịch"
                        + " | Đang chạy: " + s.getActiveCampaigns() + " (" + String.format("%.1f%%", s.getActiveRatePct()) + ")"
                        + " | Tạm dừng: " + s.getPausedCampaigns()
                        + " | Nháp: " + s.getDraftCampaigns()
                        + " | Đã kết thúc: " + s.getEndedCampaigns()
                        + " | KM gắn: " + (p != null ? p.getDistinctPromotions() : 0)
                        + " | Voucher gắn: " + (v != null ? v.getDistinctVouchers() : 0))
                .header(
                        "Mã chiến dịch",
                        "Tên chiến dịch",
                        "Trạng thái",
                        "Tự kích hoạt",
                        "Ngày bắt đầu",
                        "Ngày kết thúc",
                        "Đợt giảm giá",
                        "Voucher",
                        "Nổi bật",
                        "Tổng mục gắn"
                );

        for (CampaignAnalyticsResponse.CampaignMetricRow row : data.getCampaigns()) {
            sheet.row(
                    row.getCode(),
                    row.getName(),
                    row.getStatus() != null ? row.getStatus().name() : "",
                    row.getAutoActivationStatus() != null ? row.getAutoActivationStatus().name() : "",
                    row.getStartDate(),
                    row.getEndDate(),
                    row.getPromotionCount(),
                    row.getVoucherCount(),
                    row.getFeaturedCount(),
                    row.getTotalItems()
            );
        }

        sheet.mergeTitle();
        return sheet.download("thong-ke-chien-dich-" + r.getFromDate() + "-den-" + r.getToDate());
    }

    private CampaignAnalyticsResponse.PromotionOverview buildPromotionOverview(Map<Long, PromotionAcc> promoAccMap) {
        long totalLinked = 0;
        long featuredItems = 0;
        long activeCnt = 0;
        long pausedCnt = 0;
        long draftCnt = 0;
        long endedCnt = 0;
        long totalUsage = 0;
        long totalOrders = 0;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        List<CampaignAnalyticsResponse.PromotionMetricRow> items = new ArrayList<>(promoAccMap.size());

        for (PromotionAcc acc : promoAccMap.values()) {
            Promotion p = acc.promotion;
            PromotionStatus st = p.getStatus();
            if (st == PromotionStatus.ACTIVE) activeCnt++;
            else if (st == PromotionStatus.PAUSED) pausedCnt++;
            else if (st == PromotionStatus.DRAFT) draftCnt++;
            else if (st == PromotionStatus.ENDED) endedCnt++;

            totalLinked += acc.linkedCount;
            if (acc.featured) featuredItems++;

            items.add(CampaignAnalyticsResponse.PromotionMetricRow.builder()
                    .promotionId(p.getId())
                    .code(p.getCode())
                    .name(p.getName())
                    .status(st)
                    .autoActivationStatus(p.getAutoActivationStatus())
                    .discountType(p.getDiscountType())
                    .discountValue(p.getDiscountPercent())
                    .startDate(p.getStartDate())
                    .endDate(p.getEndDate())
                    .campaignCount(acc.campaignIds.size())
                    .featured(acc.featured)
                    .usageCount(0L)
                    .orderCount(0L)
                    .discountCost(BigDecimal.ZERO)
                    .netRevenue(BigDecimal.ZERO)
                    .build());
        }

        items.sort(Comparator
                .comparingLong(CampaignAnalyticsResponse.PromotionMetricRow::getCampaignCount)
                .reversed()
                .thenComparing(CampaignAnalyticsResponse.PromotionMetricRow::getCode, Comparator.nullsLast(Comparator.naturalOrder())));

        return CampaignAnalyticsResponse.PromotionOverview.builder()
                .totalLinkedPromotions(totalLinked)
                .distinctPromotions(promoAccMap.size())
                .featuredPromotionItems(featuredItems)
                .activePromotions(activeCnt)
                .pausedPromotions(pausedCnt)
                .draftPromotions(draftCnt)
                .endedPromotions(endedCnt)
                .usageCount(totalUsage)
                .orderCount(totalOrders)
                .discountCost(totalDiscount)
                .netRevenue(totalNet)
                .items(items)
                .build();
    }

    private CampaignAnalyticsResponse.VoucherOverview buildVoucherOverview(
            Map<Long, VoucherAcc> voucherAccMap,
            LocalDateTime filterStart,
            LocalDateTime filterEnd
    ) {
        List<Long> voucherIds = new ArrayList<>(voucherAccMap.keySet());
        Map<Long, long[]> detailAgg = loadVoucherDetailAgg(voucherIds, filterStart, filterEnd);
        Map<Long, BigDecimal[]> orderAgg = loadVoucherOrderAgg(voucherIds, filterStart, filterEnd);

        long totalLinked = 0;
        long featuredItems = 0;
        long totalIssued = 0;
        long totalRedeemed = 0;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;
        BigDecimal totalExposure = BigDecimal.ZERO;

        List<CampaignAnalyticsResponse.VoucherMetricRow> items = new ArrayList<>(voucherAccMap.size());

        for (VoucherAcc acc : voucherAccMap.values()) {
            Voucher v = acc.voucher;
            Long id = v.getId();

            long[] d = detailAgg.getOrDefault(id, new long[]{0L, 0L});
            long issued = d[0];
            long redeemed = d[1];

            BigDecimal[] o = orderAgg.getOrDefault(id, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal discountCost = o[0];
            BigDecimal netRevenue = o[1];

            BigDecimal exposure = estimateMaxExposure(v);
            double convPct = pct(redeemed, issued);

            totalLinked += acc.linkedCount;
            if (acc.featured) featuredItems++;
            totalIssued += issued;
            totalRedeemed += redeemed;
            totalDiscount = totalDiscount.add(discountCost);
            totalNet = totalNet.add(netRevenue);
            totalExposure = totalExposure.add(exposure);

            items.add(CampaignAnalyticsResponse.VoucherMetricRow.builder()
                    .voucherId(id)
                    .code(v.getCode())
                    .name(v.getName())
                    .status(v.getStatus())
                    .autoActivationStatus(v.getAutoActivationStatus())
                    .voucherScope(v.getVoucherScope())
                    .discountType(v.getDiscountType())
                    .discountValue(v.getDiscountValue())
                    .startDate(v.getStartDate())
                    .endDate(v.getEndDate())
                    .campaignCount(acc.campaignIds.size())
                    .featured(acc.featured)
                    .issuedCount(issued)
                    .redeemedCount(redeemed)
                    .conversionRatePct(convPct)
                    .discountCost(discountCost)
                    .netRevenue(netRevenue)
                    .estimatedMaxExposure(exposure)
                    .build());
        }

        items.sort(Comparator
                .comparing(CampaignAnalyticsResponse.VoucherMetricRow::getNetRevenue, Comparator.nullsLast(Comparator.naturalOrder()))
                .reversed());

        return CampaignAnalyticsResponse.VoucherOverview.builder()
                .totalLinkedVouchers(totalLinked)
                .distinctVouchers(voucherAccMap.size())
                .featuredVoucherItems(featuredItems)
                .issuedCount(totalIssued)
                .redeemedCount(totalRedeemed)
                .conversionRatePct(pct(totalRedeemed, totalIssued))
                .discountCost(totalDiscount)
                .netRevenue(totalNet)
                .estimatedMaxExposure(totalExposure)
                .items(items)
                .build();
    }

    private Map<Long, long[]> loadVoucherDetailAgg(List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
        if (voucherIds.isEmpty()) return Map.of();
        Query q = entityManager.createNativeQuery("""
                SELECT vd.voucher_id,
                       COUNT(*) AS issued_cnt,
                       SUM(CASE WHEN vd.order_id IS NOT NULL OR vd.status = 'USED' THEN 1 ELSE 0 END) AS redeemed_cnt
                FROM voucher_details vd
                WHERE vd.del_flag = false
                  AND vd.voucher_id IN (:ids)
                  AND vd.issued_at BETWEEN :fromDt AND :toDt
                GROUP BY vd.voucher_id
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);

        Map<Long, long[]> map = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            long issued = ((Number) r[1]).longValue();
            long redeemed = r[2] == null ? 0L : ((Number) r[2]).longValue();
            map.put(vid, new long[]{issued, redeemed});
        }
        return map;
    }

    private Map<Long, BigDecimal[]> loadVoucherOrderAgg(List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
        if (voucherIds.isEmpty()) return Map.of();
        Query q = entityManager.createNativeQuery("""
                SELECT vd.voucher_id,
                       COALESCE(SUM(COALESCE(o.voucher_discount, o.discount_amount, 0)), 0) AS disc_cost,
                       COALESCE(SUM(o.total_amount), 0) AS net_rev
                FROM voucher_details vd
                JOIN orders o ON o.id = vd.order_id
                WHERE vd.del_flag = false
                  AND o.del_flag = false
                  AND COALESCE(o.status, '') <> 'CANCELLED'
                  AND vd.voucher_id IN (:ids)
                  AND o.ordered_at BETWEEN :fromDt AND :toDt
                GROUP BY vd.voucher_id
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);

        Map<Long, BigDecimal[]> map = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            BigDecimal disc = toBigDecimal(r[1]);
            BigDecimal net = toBigDecimal(r[2]);
            map.put(vid, new BigDecimal[]{disc, net});
        }
        return map;
    }

    private BigDecimal estimateMaxExposure(Voucher v) {
        if (v.getMaxQuantity() == null || v.getDiscountValue() == null) return BigDecimal.ZERO;
        BigDecimal qty = BigDecimal.valueOf(v.getMaxQuantity());
        if (v.getDiscountType() == PromotionType.FIXED_AMOUNT) {
            return v.getDiscountValue().multiply(qty);
        }
        BigDecimal cap = v.getMaxOrderValue() != null ? v.getMaxOrderValue() : BigDecimal.ZERO;
        return cap.multiply(v.getDiscountValue())
                .divide(BigDecimal.valueOf(100), MathContext.DECIMAL64)
                .multiply(qty);
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal) return (BigDecimal) val;
        return new BigDecimal(val.toString());
    }


    private boolean matchesDateRange(Campaign c, LocalDateTime filterStart, LocalDateTime filterEnd) {
        LocalDateTime cStart = c.getStartDate();
        LocalDateTime cEnd = c.getEndDate() != null ? c.getEndDate() : cStart;
        if (cStart == null && cEnd == null) {
            return false;
        }
        LocalDateTime effectiveStart = cStart != null ? cStart : cEnd;
        LocalDateTime effectiveEnd = cEnd != null ? cEnd : cStart;
        return !effectiveEnd.isBefore(filterStart) && !effectiveStart.isAfter(filterEnd);
    }

    private int getStatusPriority(PromotionStatus status) {
        if (status == null) return 5;
        return switch (status) {
            case ACTIVE -> 1;
            case PAUSED -> 2;
            case DRAFT -> 3;
            case ENDED -> 4;
        };
    }

    private double pct(long num, long den) {
        if (den <= 0) return 0.0;
        return Math.round((num * 1000.0) / den) / 10.0;
    }

    private static final class PromotionAcc {
        final Promotion promotion;
        final Set<Long> campaignIds = new LinkedHashSet<>();
        long linkedCount;
        boolean featured;

        PromotionAcc(Promotion promotion) {
            this.promotion = promotion;
        }
    }

    private static final class VoucherAcc {
        final Voucher voucher;
        final Set<Long> campaignIds = new LinkedHashSet<>();
        long linkedCount;
        boolean featured;

        VoucherAcc(Voucher voucher) {
            this.voucher = voucher;
        }
    }
}
