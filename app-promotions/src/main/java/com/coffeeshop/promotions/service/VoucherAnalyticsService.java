package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.response.VoucherAnalyticsResponse;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherScope;
import com.coffeeshop.promotions.exception.BadRequestException;
import com.coffeeshop.promotions.export.ExcelSheet;
import com.coffeeshop.promotions.export.WordSheet;
import com.coffeeshop.promotions.repository.VoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Date;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class VoucherAnalyticsService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_COMPARE_DAYS = 30;
    private static final int MIN_EXPORT_DAYS = 30;
    private static final int MAX_EXPORT_DAYS = 90;
    private static final DateTimeFormatter EXPORT_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Set<PromotionStatus> ALLOWED_STATUSES = Set.of(
            PromotionStatus.ACTIVE,
            PromotionStatus.PAUSED,
            PromotionStatus.ENDED
    );

    private final EntityManager entityManager;
    private final VoucherRepository voucherRepository;

    @Transactional(readOnly = true)
    public VoucherAnalyticsResponse getAnalytics(
            LocalDate fromDate,
            LocalDate toDate,
            VoucherScope voucherScope,
            PromotionType discountType,
            Long customerGroupId
    ) {
        LocalDate end = toDate != null ? toDate : LocalDate.now(VN_ZONE);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(29);
        if (end.isBefore(start)) {
            throw new BadRequestException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
        }

        LocalDateTime startDt = start.atStartOfDay();
        LocalDateTime endDt = end.atTime(LocalTime.MAX);

        List<Voucher> vouchers = voucherRepository.findAll().stream()
                .filter(v -> v.getStatus() != null && ALLOWED_STATUSES.contains(v.getStatus()))
                .filter(v -> voucherScope == null || voucherScope.equals(v.getVoucherScope()))
                .filter(v -> discountType == null || discountType.equals(v.getDiscountType()))
                .filter(v -> customerGroupId == null || (v.getCustomerGroup() != null && customerGroupId.equals(v.getCustomerGroup().getId())))
                .toList();

        List<Long> voucherIds = vouchers.stream().map(Voucher::getId).filter(Objects::nonNull).toList();

        Map<Long, DetailAgg> detailByVoucher = loadDetailAgg(voucherIds, startDt, endDt);
        Map<Long, OrderAgg> orderByVoucher = loadOrderAggByVoucher(voucherIds, startDt, endDt);
        OrderAgg withoutVoucherOrders = loadOrdersWithoutVoucher(startDt, endDt);
        BundleAgg bundleAgg = loadBundleRevenue(startDt, endDt);

        Map<LocalDate, TimeSeriesAcc> seriesMap = initSeriesMap(start, end);
        mergeSeriesDetails(seriesMap, voucherIds, startDt, endDt);
        mergeSeriesOrders(seriesMap, voucherIds, startDt, endDt);
        mergeSeriesBundles(seriesMap, startDt, endDt);

        Map<Long, Map<LocalDate, TimeSeriesAcc>> perVoucherSeries = initPerVoucherSeries(voucherIds, start, end);
        mergePerVoucherSeriesDetails(perVoucherSeries, voucherIds, startDt, endDt);
        mergePerVoucherSeriesOrders(perVoucherSeries, voucherIds, startDt, endDt);

        long totalIssued = 0;
        long totalRedeemed = 0;
        long totalOrdersWithVoucher = 0;
        BigDecimal grossWithVoucher = BigDecimal.ZERO;
        BigDecimal discountCost = BigDecimal.ZERO;
        BigDecimal estimatedExposure = BigDecimal.ZERO;

        List<VoucherAnalyticsResponse.CampaignRow> rows = new ArrayList<>(vouchers.size());
        for (Voucher v : vouchers) {
            DetailAgg d = detailByVoucher.getOrDefault(v.getId(), DetailAgg.EMPTY);
            OrderAgg o = orderByVoucher.getOrDefault(v.getId(), OrderAgg.EMPTY);

            long issued = d.issuedCount > 0 ? d.issuedCount : (v.getQuantity() == null ? 0 : v.getQuantity());
            long redeemed = d.redeemedCount;
            double convPct = pct(redeemed, issued);

            BigDecimal vDiscount = o.discountCost;
            BigDecimal vNet = o.grossRevenue.subtract(vDiscount);
            BigDecimal vAov = o.orderCount > 0
                    ? o.grossRevenue.divide(BigDecimal.valueOf(o.orderCount), MathContext.DECIMAL64)
                    : BigDecimal.ZERO;
            BigDecimal maxExp = estimateMaxExposure(v);

            totalIssued += issued;
            totalRedeemed += redeemed;
            totalOrdersWithVoucher += o.orderCount;
            grossWithVoucher = grossWithVoucher.add(o.grossRevenue);
            discountCost = discountCost.add(vDiscount);
            estimatedExposure = estimatedExposure.add(maxExp);

            List<VoucherAnalyticsResponse.TimeSeriesPoint> dailySeries = buildTimeSeriesPoints(
                    perVoucherSeries.getOrDefault(v.getId(), Map.of()),
                    false
            );

            rows.add(VoucherAnalyticsResponse.CampaignRow.builder()
                    .voucherId(v.getId())
                    .code(v.getCode())
                    .name(v.getName())
                    .status(v.getStatus())
                    .voucherScope(v.getVoucherScope())
                    .discountType(v.getDiscountType())
                    .discountValue(v.getDiscountValue())
                    .customerGroupName(v.getCustomerGroup() != null ? v.getCustomerGroup().getName() : null)
                    .issuedCount(issued)
                    .redeemedCount(redeemed)
                    .conversionRatePct(convPct)
                    .discountCost(vDiscount)
                    .netRevenue(vNet)
                    .avgOrderValue(vAov)
                    .estimatedMaxExposure(maxExp)
                    .dailySeries(dailySeries)
                    .build());
        }

        rows.sort(Comparator.comparing(
                VoucherAnalyticsResponse.CampaignRow::getNetRevenue,
                Comparator.nullsLast(Comparator.naturalOrder())
        ).reversed());

        BigDecimal netWithVoucher = grossWithVoucher.subtract(discountCost);
        BigDecimal grossWithoutVoucher = withoutVoucherOrders.grossRevenue != null
                ? withoutVoucherOrders.grossRevenue
                : BigDecimal.ZERO;
        BigDecimal bundleRevenue = bundleAgg.revenue != null ? bundleAgg.revenue : BigDecimal.ZERO;
        BigDecimal totalRevenue = netWithVoucher.add(bundleRevenue);

        BigDecimal aovWith = totalOrdersWithVoucher > 0 
                ? grossWithVoucher.divide(BigDecimal.valueOf(totalOrdersWithVoucher), MathContext.DECIMAL64)
                : BigDecimal.ZERO;
        BigDecimal aovWithout = withoutVoucherOrders.orderCount > 0
                ? grossWithoutVoucher.divide(BigDecimal.valueOf(withoutVoucherOrders.orderCount), MathContext.DECIMAL64)
                : BigDecimal.ZERO;

        double aovLiftPct = aovWithout.compareTo(BigDecimal.ZERO) > 0
                ? aovWith.subtract(aovWithout)
                .multiply(BigDecimal.valueOf(100))
                .divide(aovWithout, MathContext.DECIMAL64)
                .doubleValue()
                : 0.0;

        VoucherAnalyticsResponse.Summary summary = VoucherAnalyticsResponse.Summary.builder()
                .issuedCount(totalIssued)
                .redeemedCount(totalRedeemed)
                .conversionRatePct(pct(totalRedeemed, totalIssued))
                .ordersWithoutVoucher(withoutVoucherOrders.orderCount)
                .grossRevenueWithoutVoucher(grossWithoutVoucher)
                .discountCost(discountCost)
                .netRevenueWithVoucher(netWithVoucher)
                .bundleSoldCount(bundleAgg.soldCount)
                .bundleRevenue(bundleRevenue)
                .totalRevenue(totalRevenue)
                .avgOrderValueWithVoucher(aovWith)
                .avgOrderValueWithoutVoucher(aovWithout)
                .aovLiftPct(aovLiftPct)
                .estimatedMaxExposure(estimatedExposure)
                .build();

        return VoucherAnalyticsResponse.builder()
                .summary(summary)
                .campaigns(rows)
                .timeSeries(buildTimeSeriesPoints(seriesMap, true))
                .build();
    }

    @Transactional(readOnly = true)
    public VoucherAnalyticsResponse.CompareResponse compareVouchersByDay(
            List<Long> voucherIds,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        if (voucherIds == null || voucherIds.isEmpty()) {
            throw new BadRequestException("Vui lòng chọn ít nhất 1 voucher để so sánh");
        }

        LocalDate end = toDate != null ? toDate : LocalDate.now(VN_ZONE);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(MAX_COMPARE_DAYS - 1);
        if (end.isBefore(start)) {
            throw new BadRequestException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
        }

        long days = end.toEpochDay() - start.toEpochDay() + 1;
        if (days > MAX_COMPARE_DAYS) {
            throw new BadRequestException("Khoảng thời gian so sánh tối đa là " + MAX_COMPARE_DAYS + " ngày");
        }

        List<Voucher> vouchers = voucherRepository.findAllById(voucherIds).stream()
                .filter(v -> v.getStatus() != null && ALLOWED_STATUSES.contains(v.getStatus()))
                .toList();

        List<Long> validIds = vouchers.stream().map(Voucher::getId).filter(Objects::nonNull).toList();
        LocalDateTime startDt = start.atStartOfDay();
        LocalDateTime endDt = end.atTime(LocalTime.MAX);

        Map<Long, Map<LocalDate, TimeSeriesAcc>> perVoucherSeries = initPerVoucherSeries(validIds, start, end);
        mergePerVoucherSeriesDetails(perVoucherSeries, validIds, startDt, endDt);
        mergePerVoucherSeriesOrders(perVoucherSeries, validIds, startDt, endDt);

        List<String> dayLabels = new ArrayList<>((int) days);
        for (int i = 1; i <= days; i++) {
            dayLabels.add("Ngày " + i);
        }

        List<VoucherAnalyticsResponse.VoucherDailyCompare> compares = new ArrayList<>(vouchers.size());
        for (Voucher v : vouchers) {
            Map<LocalDate, TimeSeriesAcc> dailyMap = perVoucherSeries.getOrDefault(v.getId(), Map.of());
            List<VoucherAnalyticsResponse.CompareDayPoint> dailyPoints = new ArrayList<>((int) days);

            BigDecimal totalNet = BigDecimal.ZERO;
            BigDecimal totalDiscount = BigDecimal.ZERO;
            long totalIssued = 0;
            long totalRedeemed = 0;

            int dayIndex = 1;
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                TimeSeriesAcc acc = dailyMap.getOrDefault(d, new TimeSeriesAcc());
                BigDecimal net = acc.gross.subtract(acc.discount);
                totalNet = totalNet.add(net);
                totalDiscount = totalDiscount.add(acc.discount);
                totalIssued += acc.issued;
                totalRedeemed += acc.redeemed;

                dailyPoints.add(VoucherAnalyticsResponse.CompareDayPoint.builder()
                        .dayIndex(dayIndex)
                        .dayLabel("Ngày " + dayIndex)
                        .date(d)
                        .issuedCount(acc.issued)
                        .redeemedCount(acc.redeemed)
                        .conversionRatePct(pct(acc.redeemed, acc.issued))
                        .discountCost(acc.discount)
                        .netRevenue(net)
                        .build());
                dayIndex++;
            }

            compares.add(VoucherAnalyticsResponse.VoucherDailyCompare.builder()
                    .voucherId(v.getId())
                    .code(v.getCode())
                    .name(v.getName())
                    .status(v.getStatus())
                    .totalNetRevenue(totalNet)
                    .totalDiscountCost(totalDiscount)
                    .avgConversionRatePct(pct(totalRedeemed, totalIssued))
                    .dailyPoints(dailyPoints)
                    .build());
        }

        return VoucherAnalyticsResponse.CompareResponse.builder()
                .fromDate(start)
                .toDate(end)
                .totalDays((int) days)
                .dayLabels(dayLabels)
                .vouchers(compares)
                .build();
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportExcel(
            LocalDate fromDate,
            LocalDate toDate,
            VoucherScope voucherScope,
            PromotionType discountType,
            Long customerGroupId
    ) {
        LocalDate[] range = validateExportRange(fromDate, toDate);
        LocalDate start = range[0];
        LocalDate end = range[1];
        long days = end.toEpochDay() - start.toEpochDay() + 1;

        VoucherAnalyticsResponse data = getAnalytics(start, end, voucherScope, discountType, customerGroupId);
        VoucherAnalyticsResponse.Summary s = data.getSummary();

        ExcelSheet sheet = new ExcelSheet("ThongKeVoucher")
                .title("BÁO CÁO THỐNG KÊ VOUCHER")
                .line("Khoảng thời gian: " + start.format(EXPORT_DATE_FMT) + " - " + end.format(EXPORT_DATE_FMT) + " (" + days + " ngày)")
                .line("Phát / Dùng: " + s.getIssuedCount() + " / " + s.getRedeemedCount()
                        + " | Tỷ lệ: " + String.format("%.1f%%", s.getConversionRatePct())
                        + " | Doanh thu thuần: " + formatVnMoney(s.getNetRevenueWithVoucher())
                        + " | Doanh thu gói: " + formatVnMoney(s.getBundleRevenue())
                        + " | Tổng doanh thu: " + formatVnMoney(s.getTotalRevenue())
                        + " | Chi phí giảm: " + formatVnMoney(s.getDiscountCost()))
                .header(
                        "Mã voucher",
                        "Tên voucher",
                        "Trạng thái",
                        "Phạm vi",
                        "Loại giảm",
                        "Nhóm khách hàng",
                        "Đã phát",
                        "Đã dùng",
                        "Tỷ lệ sử dụng (%)",
                        "Doanh thu thuần",
                        "Chi phí giảm",
                        "AOV",
                        "Trần rủi ro ước tính"
                );

        for (VoucherAnalyticsResponse.CampaignRow r : data.getCampaigns()) {
            sheet.row(
                    r.getCode(),
                    r.getName(),
                    r.getStatus() != null ? r.getStatus().name() : "",
                    r.getVoucherScope() != null ? r.getVoucherScope().name() : "",
                    r.getDiscountType() != null ? r.getDiscountType().name() : "",
                    r.getCustomerGroupName() != null ? r.getCustomerGroupName() : "Tất cả",
                    r.getIssuedCount(),
                    r.getRedeemedCount(),
                    Math.round(r.getConversionRatePct() * 10.0) / 10.0,
                    r.getNetRevenue() != null ? r.getNetRevenue() : BigDecimal.ZERO,
                    r.getDiscountCost() != null ? r.getDiscountCost() : BigDecimal.ZERO,
                    r.getAvgOrderValue() != null ? r.getAvgOrderValue() : BigDecimal.ZERO,
                    r.getEstimatedMaxExposure() != null ? r.getEstimatedMaxExposure() : BigDecimal.ZERO
            );
        }

        sheet.mergeTitle();
        return sheet.download("thong-ke-voucher-" + start + "-den-" + end);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportWord(
            LocalDate fromDate,
            LocalDate toDate,
            VoucherScope voucherScope,
            PromotionType discountType,
            Long customerGroupId
    ) {
        LocalDate[] range = validateExportRange(fromDate, toDate);
        LocalDate start = range[0];
        LocalDate end = range[1];
        long days = end.toEpochDay() - start.toEpochDay() + 1;

        VoucherAnalyticsResponse data = getAnalytics(start, end, voucherScope, discountType, customerGroupId);
        VoucherAnalyticsResponse.Summary s = data.getSummary();

        List<String[]> kpis = List.of(
                new String[]{"Đã phát / Đã dùng", s.getIssuedCount() + " / " + s.getRedeemedCount()},
                new String[]{"Tỷ lệ sử dụng", String.format("%.1f%%", s.getConversionRatePct())},
                new String[]{"Doanh thu thuần Voucher", formatVnMoney(s.getNetRevenueWithVoucher())},
                new String[]{"Doanh thu gói voucher (" + s.getBundleSoldCount() + " gói)", formatVnMoney(s.getBundleRevenue())},
                new String[]{"Tổng doanh thu", formatVnMoney(s.getTotalRevenue())},
                new String[]{"Chi phí giảm voucher", formatVnMoney(s.getDiscountCost())},
                new String[]{"AOV có voucher", formatVnMoney(s.getAvgOrderValueWithVoucher())},
                new String[]{"AOV không voucher", formatVnMoney(s.getAvgOrderValueWithoutVoucher())},
                new String[]{"Chênh lệch AOV (Lift)", String.format("%.1f%%", s.getAovLiftPct())},
                new String[]{"Trần rủi ro ước tính", formatVnMoney(s.getEstimatedMaxExposure())}
        );

        List<String[]> chartItems = data.getCampaigns().stream()
                .limit(10)
                .map(r -> new String[]{
                        r.getCode() + " - " + r.getName(),
                        formatVnMoney(r.getNetRevenue())
                })
                .toList();
        List<Double> chartValues = data.getCampaigns().stream()
                .limit(10)
                .map(r -> r.getNetRevenue() != null ? r.getNetRevenue().doubleValue() : 0.0)
                .toList();

        String[] headers = {"Mã", "Tên voucher", "Trạng thái", "Nhóm KH", "Phát/Dùng", "Tỷ lệ (%)", "Doanh thu thuần", "Chi phí giảm"};
        List<Object[]> rows = data.getCampaigns().stream()
                .map(r -> new Object[]{
                        r.getCode(),
                        r.getName(),
                        r.getStatus() != null ? r.getStatus().name() : "",
                        r.getCustomerGroupName() != null ? r.getCustomerGroupName() : "Tất cả",
                        r.getIssuedCount() + " / " + r.getRedeemedCount(),
                        String.format("%.1f%%", r.getConversionRatePct()),
                        r.getNetRevenue() != null ? r.getNetRevenue() : BigDecimal.ZERO,
                        r.getDiscountCost() != null ? r.getDiscountCost() : BigDecimal.ZERO
                })
                .toList();

        return new WordSheet()
                .title("BÁO CÁO THỐNG KÊ VOUCHER")
                .subtitle("Khoảng thời gian: " + start.format(EXPORT_DATE_FMT) + " - " + end.format(EXPORT_DATE_FMT) + " (" + days + " ngày)")
                .section("I. Tổng quan chỉ số")
                .keyValueTable(kpis)
                .section("II. Biểu đồ doanh thu thuần theo chiến dịch")
                .barChartTable("Doanh thu thuần", chartItems, chartValues)
                .section("III. Hiệu quả từng chiến dịch voucher")
                .table(headers, rows)
                .download("thong-ke-voucher-" + start + "-den-" + end);
    }

    private String formatVnMoney(BigDecimal val) {
        if (val == null) return "0đ";
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.forLanguageTag("vi-VN"));
        sym.setGroupingSeparator('.');
        DecimalFormat df = new DecimalFormat("#,##0", sym);
        return df.format(val) + "đ";
    }

    private LocalDate[] validateExportRange(LocalDate fromDate, LocalDate toDate) {
        LocalDate end = toDate != null ? toDate : LocalDate.now(VN_ZONE);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(MIN_EXPORT_DAYS - 1L);
        if (end.isBefore(start)) {
            throw new BadRequestException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
        }
        long days = end.toEpochDay() - start.toEpochDay() + 1;
        if (days < MIN_EXPORT_DAYS || days > MAX_EXPORT_DAYS) {
            throw new BadRequestException(
                    "Khoảng thời gian xuất báo cáo phải từ " + MIN_EXPORT_DAYS + " đến " + MAX_EXPORT_DAYS + " ngày (hiện tại: " + days + " ngày)"
            );
        }
        return new LocalDate[]{start, end};
    }

    private List<VoucherAnalyticsResponse.TimeSeriesPoint> buildTimeSeriesPoints(
            Map<LocalDate, TimeSeriesAcc> seriesMap,
            boolean includeBundleInTotal
    ) {
        return seriesMap.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    TimeSeriesAcc acc = e.getValue();
                    BigDecimal net = acc.gross.subtract(acc.discount);
                    BigDecimal bundle = includeBundleInTotal ? acc.bundleRevenue : BigDecimal.ZERO;
                    return VoucherAnalyticsResponse.TimeSeriesPoint.builder()
                            .date(e.getKey())
                            .issuedCount(acc.issued)
                            .redeemedCount(acc.redeemed)
                            .conversionRatePct(pct(acc.redeemed, acc.issued))
                            .discountCost(acc.discount)
                            .netRevenue(net)
                            .bundleRevenue(bundle)
                            .totalRevenue(net.add(bundle))
                            .build();
                })
                .toList();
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

    private BundleAgg loadBundleRevenue(LocalDateTime from, LocalDateTime to) {
        Query q = entityManager.createNativeQuery("""
                SELECT COALESCE(SUM(COALESCE(vb.quantity, 0)), 0) AS sold_cnt,
                       COALESCE(SUM(COALESCE(vb.price, 0) * COALESCE(vb.quantity, 0)), 0) AS bundle_rev
                FROM voucher_bundles vb
                WHERE COALESCE(vb.del_flag, false) = false
                  AND vb.status IN ('ACTIVE', 'PAUSED', 'ENDED')
                  AND vb.updated_at BETWEEN :fromDt AND :toDt
                """);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        Object[] r = (Object[]) q.getSingleResult();
        return new BundleAgg(((Number) r[0]).longValue(), toBigDecimal(r[1]));
    }

    private void mergeSeriesBundles(Map<LocalDate, TimeSeriesAcc> map, LocalDateTime from, LocalDateTime to) {
        Query q = entityManager.createNativeQuery("""
                SELECT DATE(vb.updated_at) AS d,
                       COALESCE(SUM(COALESCE(vb.price, 0) * COALESCE(vb.quantity, 0)), 0) AS bundle_rev
                FROM voucher_bundles vb
                WHERE COALESCE(vb.del_flag, false) = false
                  AND vb.status IN ('ACTIVE', 'PAUSED', 'ENDED')
                  AND vb.updated_at BETWEEN :fromDt AND :toDt
                GROUP BY DATE(vb.updated_at)
                """);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            LocalDate d = toLocalDate(r[0]);
            TimeSeriesAcc acc = map.get(d);
            if (acc != null) {
                acc.bundleRevenue = acc.bundleRevenue.add(toBigDecimal(r[1]));
            }
        }
    }

    private Map<Long, DetailAgg> loadDetailAgg(List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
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

        Map<Long, DetailAgg> map = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            long issued = ((Number) r[1]).longValue();
            long redeemed = r[2] == null ? 0L : ((Number) r[2]).longValue();
            map.put(vid, new DetailAgg(issued, redeemed));
        }
        return map;
    }

    private Map<Long, OrderAgg> loadOrderAggByVoucher(List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
        if (voucherIds.isEmpty()) return Map.of();
        Query q = entityManager.createNativeQuery("""
                SELECT vd.voucher_id,
                       COUNT(DISTINCT o.id) AS order_cnt,
                       COALESCE(SUM(o.total_amount), 0) AS gross_rev,
                       COALESCE(SUM(COALESCE(o.voucher_discount, o.discount_amount, 0)), 0) AS disc_cost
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

        Map<Long, OrderAgg> map = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            long cnt = ((Number) r[1]).longValue();
            BigDecimal gross = toBigDecimal(r[2]);
            BigDecimal disc = toBigDecimal(r[3]);
            map.put(vid, new OrderAgg(cnt, gross, disc));
        }
        return map;
    }

    private OrderAgg loadOrdersWithoutVoucher(LocalDateTime from, LocalDateTime to) {
        Query q = entityManager.createNativeQuery("""
                SELECT COUNT(*), COALESCE(SUM(o.total_amount), 0)
                FROM orders o
                WHERE o.del_flag = false
                  AND COALESCE(o.status, '') <> 'CANCELLED'
                  AND o.ordered_at BETWEEN :fromDt AND :toDt
                  AND NOT EXISTS (
                      SELECT 1 FROM voucher_details vd
                      WHERE vd.order_id = o.id AND vd.del_flag = false
                  )
                """);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        Object[] r = (Object[]) q.getSingleResult();
        return new OrderAgg(((Number) r[0]).longValue(), toBigDecimal(r[1]), BigDecimal.ZERO);
    }

    private void mergeSeriesDetails(Map<LocalDate, TimeSeriesAcc> map, List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
        if (voucherIds.isEmpty()) return;
        Query q = entityManager.createNativeQuery("""
                SELECT DATE(vd.issued_at) AS d,
                       COUNT(*) AS issued_cnt,
                       SUM(CASE WHEN vd.order_id IS NOT NULL OR vd.status = 'USED' THEN 1 ELSE 0 END) AS redeemed_cnt
                FROM voucher_details vd
                WHERE vd.del_flag = false
                  AND vd.voucher_id IN (:ids)
                  AND vd.issued_at BETWEEN :fromDt AND :toDt
                GROUP BY DATE(vd.issued_at)
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            LocalDate d = toLocalDate(r[0]);
            TimeSeriesAcc acc = map.get(d);
            if (acc != null) {
                acc.issued += ((Number) r[1]).longValue();
                acc.redeemed += r[2] == null ? 0L : ((Number) r[2]).longValue();
            }
        }
    }

    private void mergeSeriesOrders(Map<LocalDate, TimeSeriesAcc> map, List<Long> voucherIds, LocalDateTime from, LocalDateTime to) {
        if (voucherIds.isEmpty()) return;
        Query q = entityManager.createNativeQuery("""
                SELECT DATE(o.ordered_at) AS d,
                       COUNT(DISTINCT o.id) AS cnt,
                       COALESCE(SUM(o.total_amount), 0) AS gross,
                       COALESCE(SUM(COALESCE(o.voucher_discount, o.discount_amount, 0)), 0) AS disc
                FROM voucher_details vd
                JOIN orders o ON o.id = vd.order_id
                WHERE vd.del_flag = false
                  AND o.del_flag = false
                  AND COALESCE(o.status, '') <> 'CANCELLED'
                  AND vd.voucher_id IN (:ids)
                  AND o.ordered_at BETWEEN :fromDt AND :toDt
                GROUP BY DATE(o.ordered_at)
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            LocalDate d = toLocalDate(r[0]);
            TimeSeriesAcc acc = map.get(d);
            if (acc != null) {
                acc.orders += ((Number) r[1]).longValue();
                acc.gross = acc.gross.add(toBigDecimal(r[2]));
                acc.discount = acc.discount.add(toBigDecimal(r[3]));
            }
        }
    }

    private void mergePerVoucherSeriesDetails(
            Map<Long, Map<LocalDate, TimeSeriesAcc>> perVoucherMap,
            List<Long> voucherIds,
            LocalDateTime from,
            LocalDateTime to
    ) {
        if (voucherIds.isEmpty()) return;
        Query q = entityManager.createNativeQuery("""
                SELECT vd.voucher_id,
                       DATE(vd.issued_at) AS d,
                       COUNT(*) AS issued_cnt,
                       SUM(CASE WHEN vd.order_id IS NOT NULL OR vd.status = 'USED' THEN 1 ELSE 0 END) AS redeemed_cnt
                FROM voucher_details vd
                WHERE vd.del_flag = false
                  AND vd.voucher_id IN (:ids)
                  AND vd.issued_at BETWEEN :fromDt AND :toDt
                GROUP BY vd.voucher_id, DATE(vd.issued_at)
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            LocalDate d = toLocalDate(r[1]);
            Map<LocalDate, TimeSeriesAcc> daily = perVoucherMap.get(vid);
            if (daily != null) {
                TimeSeriesAcc acc = daily.get(d);
                if (acc != null) {
                    acc.issued += ((Number) r[2]).longValue();
                    acc.redeemed += r[3] == null ? 0L : ((Number) r[3]).longValue();
                }
            }
        }
    }

    private void mergePerVoucherSeriesOrders(
            Map<Long, Map<LocalDate, TimeSeriesAcc>> perVoucherMap,
            List<Long> voucherIds,
            LocalDateTime from,
            LocalDateTime to
    ) {
        if (voucherIds.isEmpty()) return;
        Query q = entityManager.createNativeQuery("""
                SELECT vd.voucher_id,
                       DATE(o.ordered_at) AS d,
                       COUNT(DISTINCT o.id) AS cnt,
                       COALESCE(SUM(o.total_amount), 0) AS gross,
                       COALESCE(SUM(COALESCE(o.voucher_discount, o.discount_amount, 0)), 0) AS disc
                FROM voucher_details vd
                JOIN orders o ON o.id = vd.order_id
                WHERE vd.del_flag = false
                  AND o.del_flag = false
                  AND COALESCE(o.status, '') <> 'CANCELLED'
                  AND vd.voucher_id IN (:ids)
                  AND o.ordered_at BETWEEN :fromDt AND :toDt
                GROUP BY vd.voucher_id, DATE(o.ordered_at)
                """);
        q.setParameter("ids", voucherIds);
        q.setParameter("fromDt", from);
        q.setParameter("toDt", to);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        for (Object[] r : rows) {
            Long vid = ((Number) r[0]).longValue();
            LocalDate d = toLocalDate(r[1]);
            Map<LocalDate, TimeSeriesAcc> daily = perVoucherMap.get(vid);
            if (daily != null) {
                TimeSeriesAcc acc = daily.get(d);
                if (acc != null) {
                    acc.orders += ((Number) r[2]).longValue();
                    acc.gross = acc.gross.add(toBigDecimal(r[3]));
                    acc.discount = acc.discount.add(toBigDecimal(r[4]));
                }
            }
        }
    }

    private Map<LocalDate, TimeSeriesAcc> initSeriesMap(LocalDate start, LocalDate end) {
        Map<LocalDate, TimeSeriesAcc> map = new LinkedHashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            map.put(d, new TimeSeriesAcc());
        }
        return map;
    }

    private Map<Long, Map<LocalDate, TimeSeriesAcc>> initPerVoucherSeries(List<Long> voucherIds, LocalDate start, LocalDate end) {
        Map<Long, Map<LocalDate, TimeSeriesAcc>> map = new LinkedHashMap<>();
        for (Long id : voucherIds) {
            map.put(id, initSeriesMap(start, end));
        }
        return map;
    }

    private double pct(long num, long den) {
        if (den <= 0) return 0.0;
        return BigDecimal.valueOf(num)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(den), MathContext.DECIMAL64)
                .doubleValue();
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal) return (BigDecimal) val;
        return new BigDecimal(val.toString());
    }

    private LocalDate toLocalDate(Object val) {
        if (val instanceof LocalDate) return (LocalDate) val;
        if (val instanceof Date) return ((Date) val).toLocalDate();
        return LocalDate.parse(val.toString());
    }

    private static final class BundleAgg {
        static final BundleAgg EMPTY = new BundleAgg(0L, BigDecimal.ZERO);
        final long soldCount;
        final BigDecimal revenue;

        BundleAgg(long soldCount, BigDecimal revenue) {
            this.soldCount = soldCount;
            this.revenue = revenue;
        }
    }

    private static final class DetailAgg {
        static final DetailAgg EMPTY = new DetailAgg(0, 0);
        final long issuedCount;
        final long redeemedCount;

        DetailAgg(long issuedCount, long redeemedCount) {
            this.issuedCount = issuedCount;
            this.redeemedCount = redeemedCount;
        }
    }

    private static final class OrderAgg {
        static final OrderAgg EMPTY = new OrderAgg(0, BigDecimal.ZERO, BigDecimal.ZERO);
        final long orderCount;
        final BigDecimal grossRevenue;
        final BigDecimal discountCost;

        OrderAgg(long orderCount, BigDecimal grossRevenue, BigDecimal discountCost) {
            this.orderCount = orderCount;
            this.grossRevenue = grossRevenue;
            this.discountCost = discountCost;
        }
    }

    private static final class TimeSeriesAcc {
        long issued;
        long redeemed;
        long orders;
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        BigDecimal bundleRevenue = BigDecimal.ZERO;
    }
}
