package com.coffeeshop.stats.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Doanh thu = tiền thực thu, giống app-core: các khoản thanh toán đã thu (PAID / REFUNDED) trừ phần đã hoàn.
 * Đơn tính doanh thu: hoàn tất (COMPLETED) và khách bùng đã trả trước (NO_SHOW — khoản chưa thu là 0đ).
 *
 * <p>Trong SQL viết {@code net_paid(o)} (o = bí danh bảng orders), rồi gọi {@link #expand(String)} trước khi chạy.
 */
final class RevenueSql {

    /** trạng thái đơn được tính doanh thu */
    static final String REVENUE_STATUSES = "('COMPLETED', 'NO_SHOW')";

    private static final Pattern NET_PAID = Pattern.compile("net_paid\\((\\w+)\\)");

    private RevenueSql() {
    }

    static String expand(String sql) {
        Matcher m = NET_PAID.matcher(sql);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String o = m.group(1);
            m.appendReplacement(out, Matcher.quoteReplacement(
                    "(CASE WHEN " + o + ".id IS NULL THEN NULL ELSE (SELECT COALESCE(SUM(p.amount - p.refund_amount), 0)"
                            + " FROM public.payments p WHERE p.order_id = " + o + ".id AND p.del_flag = false"
                            + " AND p.status IN ('PAID', 'REFUNDED')) END)"));
        }
        m.appendTail(out);
        return out.toString();
    }
}
