package com.coffeeshop.crm.service;

import com.coffeeshop.crm.exception.CrmNotFoundException;
import com.coffeeshop.crm.repository.CustomerInsightRepository;
import com.coffeeshop.crm.repository.CustomerAnalyticsRepository;
import com.coffeeshop.crm.repository.CustomerRepository;
import com.coffeeshop.crm.repository.CustomerAdvancedInsightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Kiểm tra tham số và phối hợp các truy vấn báo cáo hành vi/giá trị khách hàng. */
@Service
@RequiredArgsConstructor
public class CustomerInsightService {
    private final CustomerInsightRepository insightRepository;
    private final CustomerAnalyticsRepository analyticsRepository;
    private final CustomerRepository customerRepository;
    private final CustomerAdvancedInsightRepository advancedInsightRepository;

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.CustomerMetricRow> topCustomers(LocalDate from, LocalDate to, int limit, String sortBy) {
        validatePeriod(from, to);
        validateLimit(limit);
        if (!List.of("spend", "orders", "average").contains(sortBy)) {
            throw new IllegalArgumentException("sortBy chỉ nhận spend, orders hoặc average");
        }
        return insightRepository.topCustomers(start(from), end(to), limit, sortBy);
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.CustomerMetricRow> inactiveCustomers(int inactiveDays, int limit) {
        if (inactiveDays < 1 || inactiveDays > 3650) throw new IllegalArgumentException("inactiveDays phải từ 1 đến 3650");
        validateLimit(limit);
        return insightRepository.inactiveCustomers(inactiveDays, limit);
    }

    @Transactional(readOnly = true)
    public long countInactiveCustomers(int inactiveDays) {
        if (inactiveDays < 1 || inactiveDays > 3650) throw new IllegalArgumentException("inactiveDays phải từ 1 đến 3650");
        return insightRepository.countInactiveCustomers(inactiveDays);
    }

    @Transactional(readOnly = true)
    public CustomerInsightRepository.GroupMetricRow groupMetrics(Long groupId, LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        CustomerInsightRepository.GroupMetricRow result = insightRepository.groupMetrics(groupId, start(from), end(to));
        if (result == null) throw new CrmNotFoundException("Không tìm thấy nhóm khách hàng ID " + groupId);
        return result;
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.MonthlyMetricRow> monthlySales(LocalDate from, LocalDate to, String period) {
        validatePeriod(from, to);
        if (!List.of("week", "month", "quarter").contains(period)) {
            throw new IllegalArgumentException("period chỉ nhận week, month hoặc quarter");
        }
        return insightRepository.salesTrends(start(from), end(to), period);
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.FeedbackMetricRow> feedbackSummary(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return insightRepository.feedbackMetrics(start(from), end(to));
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.FeedbackTrendRow> feedbackTrends(LocalDate from, LocalDate to, String period) {
        validatePeriod(from, to);
        if (!List.of("day", "week", "month").contains(period)) {
            throw new IllegalArgumentException("period chỉ nhận day, week hoặc month");
        }
        return insightRepository.feedbackTrends(start(from), end(to), period);
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.MonthlyGrowthRow> customerGrowth(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return insightRepository.monthlyCustomerGrowth(start(from), end(to));
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.CustomerValueRow> customerValue(int limit) {
        validateLimit(limit);
        return insightRepository.customerValue(limit);
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.ProductAffinityRow> productAffinity(String dimension, LocalDate from, LocalDate to, int limit) {
        validatePeriod(from, to);
        validateLimit(limit);
        if (!List.of("coffee", "category").contains(dimension)) {
            throw new IllegalArgumentException("dimension chỉ nhận coffee hoặc category");
        }
        return insightRepository.productAffinity(dimension, start(from), end(to), limit);
    }

    @Transactional(readOnly = true)
    public List<CustomerInsightRepository.RepeatedFeedbackRow> repeatedComplaints(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return insightRepository.repeatedComplaints(start(from), end(to));
    }

    @Transactional(readOnly = true)
    public List<CustomerAdvancedInsightRepository.RfmRow> rfm(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return advancedInsightRepository.rfm(start(from), end(to));
    }

    @Transactional(readOnly = true)
    public PurchasePeaks purchasePeaks(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return new PurchasePeaks(advancedInsightRepository.peakDays(start(from), end(to)),
                advancedInsightRepository.peakHours(start(from), end(to)));
    }

    @Transactional(readOnly = true)
    public List<CustomerAdvancedInsightRepository.CohortRow> repurchaseCohorts(LocalDate fromMonth, LocalDate toMonth, int months) {
        if (fromMonth == null || toMonth == null) throw new IllegalArgumentException("fromMonth và toMonth là bắt buộc");
        LocalDate first = fromMonth.withDayOfMonth(1);
        LocalDate last = toMonth.withDayOfMonth(1);
        if (first.isAfter(last)) throw new IllegalArgumentException("fromMonth phải nhỏ hơn hoặc bằng toMonth");
        if (months < 1 || months > 24) throw new IllegalArgumentException("months phải từ 1 đến 24");
        if (java.time.temporal.ChronoUnit.MONTHS.between(first, last) > 35) {
            throw new IllegalArgumentException("Khoảng cohort tối đa là 36 tháng");
        }
        return advancedInsightRepository.repurchaseCohorts(first, last, months);
    }

    @Transactional(readOnly = true)
    public List<CustomerAdvancedInsightRepository.StaffCareRow> staffCare(LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        return advancedInsightRepository.staffCare(start(from), end(to));
    }

    @Transactional(readOnly = true)
    public List<CustomerAdvancedInsightRepository.ClvRow> clv(int limit) {
        validateLimit(limit);
        return advancedInsightRepository.clv(limit);
    }

    @Transactional(readOnly = true)
    public PeriodComparison compareCustomerPeriods(Long customerId, LocalDate firstFrom, LocalDate firstTo,
                                                    LocalDate secondFrom, LocalDate secondTo) {
        validatePeriod(firstFrom, firstTo);
        validatePeriod(secondFrom, secondTo);
        if (!customerRepository.existsById(customerId)) throw new CrmNotFoundException("Không tìm thấy khách hàng ID " + customerId);
        var first = analyticsRepository.metrics(customerId, start(firstFrom), end(firstTo));
        var second = analyticsRepository.metrics(customerId, start(secondFrom), end(secondTo));
        return new PeriodComparison(customerId,
                new PeriodMetrics(first.totalSpend(), first.totalOrders(), first.averageOrderValue(), first.lastOrderAt()),
                new PeriodMetrics(second.totalSpend(), second.totalOrders(), second.averageOrderValue(), second.lastOrderAt()));
    }

    private static LocalDateTime start(LocalDate value) { return value == null ? null : value.atStartOfDay(); }
    private static LocalDateTime end(LocalDate value) { return value == null ? null : value.plusDays(1).atStartOfDay(); }
    private static void validateLimit(int limit) {
        if (limit < 1 || limit > 500) throw new IllegalArgumentException("limit phải từ 1 đến 500");
    }
    private static void validatePeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) throw new IllegalArgumentException("fromDate phải nhỏ hơn hoặc bằng toDate");
    }

    public record PeriodMetrics(java.math.BigDecimal totalSpend, long totalOrders,
                                java.math.BigDecimal averageOrderValue, LocalDateTime lastOrderAt) { }
    public record PeriodComparison(Long customerId, PeriodMetrics firstPeriod, PeriodMetrics secondPeriod) { }
    public record PurchasePeaks(List<CustomerAdvancedInsightRepository.PeakDayRow> days,
                                List<CustomerAdvancedInsightRepository.PeakHourRow> hours) { }
}
