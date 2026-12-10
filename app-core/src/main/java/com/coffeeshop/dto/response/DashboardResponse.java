package com.coffeeshop.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Tổng quan vận hành (trang chủ quản trị): so sánh hôm nay với hôm qua, đơn theo kênh / giờ / trạng thái, đơn chờ lâu,
 * bàn, giao hàng, ca thu ngân, nhân viên trong ca và các cảnh báo cần xử lý. Phân tích sâu nằm ở app-stats.
 */
public record DashboardResponse(
        long todayOrders, BigDecimal todayRevenue, long activeOrders, List<TopCoffee> topCoffeesThisWeek,
        Kpi today, Kpi yesterday,
        List<ChannelStat> channels,
        Map<String, Long> activeByStatus,
        List<HourStat> hours,
        List<LateOrder> lateOrders,
        Tables tables,
        Delivery delivery,
        CashShiftResponse cashShift,
        Staffing staffing,
        Alerts alerts,
        List<TopCoffee> topCoffeesToday,
        LocalDateTime generatedAt) {

    public record TopCoffee(Long coffeeId, String name, long quantity) {
    }

    /** {@code revenue}: đơn hoàn tất; {@code cancelled}: hủy + từ chối */
    public record Kpi(long orders, long completed, long cancelled, BigDecimal revenue, BigDecimal avgOrderValue) {
    }

    public record ChannelStat(String channel, long orders, BigDecimal revenue) {
    }

    public record HourStat(int hour, long today, long yesterday) {
    }

    /** đơn chờ lâu (chưa pha xong) — cần xử lý gấp */
    public record LateOrder(Long id, String orderCode, String status, String channel, String tableNo, long waitingMinutes) {
    }

    public record Tables(long total, long occupied) {
    }

    public record Delivery(long waiting, long delivering, long deliveredToday) {
    }

    /** nhân viên theo lịch hôm nay */
    public record Staffing(long scheduled, long working, long late, long absent, List<String> workingNames) {
    }

    /** expiringBatches / expiredBatches: lô nguyên liệu còn hàng sắp hết hạn (theo số ngày cảnh báo từng nguyên liệu) / đã quá hạn */
    public record Alerts(List<String> soldOutCoffees, long openIncidents, long refundPending, long failedNotifications,
                         long failedInvoices, long expiringBatches, long expiredBatches) {
    }
}
