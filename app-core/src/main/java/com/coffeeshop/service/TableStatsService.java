package com.coffeeshop.service;

import com.coffeeshop.entity.DiningTable;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.repository.DiningTableRepository;
import com.coffeeshop.repository.OrderRepository;
import com.coffeeshop.repository.OrderStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Thống kê lượt khách theo bàn. Hệ thống không lưu "lượt ngồi" riêng nên lượt được suy ra từ đơn tại bàn:
 * các đơn của cùng một bàn nối tiếp nhau (đơn sau đặt trước khi lượt trước xong quá {@link #GAP}) là một lượt — khách gọi
 * thêm món. Lượt bắt đầu lúc đặt đơn đầu, kết thúc lúc muộn nhất trong các mốc: đơn hoàn tất (đã phục vụ) / thu tiền.
 * Chỉ lượt đã xong mọi đơn mới tính thời gian; lượt dài bất thường (quên thanh toán bàn) không tính vào trung bình.
 */
@Service
@RequiredArgsConstructor
public class TableStatsService {

    private static final Duration GAP = Duration.ofMinutes(15);
    private static final long MAX_MINUTES = 6 * 60;
    /** giới hạn số id mỗi câu IN (tránh câu SQL quá dài) */
    private static final int CHUNK = 2000;

    private final DiningTableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;

    public record TableStat(Long tableId, String tableNo, String floor, String area, Integer capacity,
                            int sessions, int timedSessions, Integer avgMinutes, Integer longestMinutes,
                            BigDecimal revenue, BigDecimal avgRevenue, Integer busiestHour) {
    }

    public record Response(LocalDate from, LocalDate to, List<TableStat> tables) {
    }

    /** một đơn tại bàn, đã tính sẵn lúc xong (muộn nhất giữa hoàn tất và thu tiền) */
    private record Row(long tableId, LocalDateTime orderedAt, OrderStatus status, BigDecimal total, LocalDateTime end) {
    }

    private record Session(LocalDateTime start, LocalDateTime end, boolean closed, BigDecimal revenue) {
    }

    @Transactional(readOnly = true)
    public Response stats(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new BadRequestException("Khoảng ngày không hợp lệ");
        if (from.plusDays(366).isBefore(to)) throw new BadRequestException("Chỉ thống kê tối đa 1 năm");
        List<Object[]> raw = orderRepository.tableOrderRowsBetween(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        Map<Long, LocalDateTime> completed = new HashMap<>();
        List<Long> ids = raw.stream().map(r -> (Long) r[0]).toList();
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (Object[] row : historyRepository.completedAt(ids.subList(i, Math.min(ids.size(), i + CHUNK)))) {
                completed.put((Long) row[0], (LocalDateTime) row[1]);
            }
        }
        Map<Long, List<Row>> byTable = new HashMap<>();
        for (Object[] r : raw) {
            LocalDateTime done = completed.get((Long) r[0]);
            LocalDateTime paid = (LocalDateTime) r[5];
            LocalDateTime end = done == null ? paid : paid == null || done.isAfter(paid) ? done : paid;
            Row row = new Row((Long) r[1], (LocalDateTime) r[2], (OrderStatus) r[3], (BigDecimal) r[4], end);
            byTable.computeIfAbsent(row.tableId(), k -> new ArrayList<>()).add(row);
        }

        List<TableStat> out = new ArrayList<>();
        for (DiningTable t : tableRepository.findAllByOrderByTableNoAsc()) {
            List<Session> sessions = sessions(byTable.getOrDefault(t.getId(), List.of()));
            List<Long> minutes = sessions.stream().filter(Session::closed)
                    .map(s -> Duration.between(s.start(), s.end()).toMinutes())
                    .filter(m -> m >= 0 && m <= MAX_MINUTES).toList();
            BigDecimal revenue = sessions.stream().map(Session::revenue).reduce(BigDecimal.ZERO, BigDecimal::add);
            int[] hours = new int[24];
            sessions.forEach(s -> hours[s.start().getHour()]++);
            int busiest = -1;
            for (int h = 0; h < 24; h++) if (hours[h] > 0 && (busiest < 0 || hours[h] > hours[busiest])) busiest = h;
            out.add(new TableStat(t.getId(), t.getTableNo(), t.getFloor(), t.getArea(), t.getCapacity(),
                    sessions.size(), minutes.size(),
                    minutes.isEmpty() ? null : (int) Math.round(minutes.stream().mapToLong(Long::longValue).average().orElse(0)),
                    minutes.isEmpty() ? null : Collections.max(minutes).intValue(),
                    revenue,
                    sessions.isEmpty() ? BigDecimal.ZERO : revenue.divide(BigDecimal.valueOf(sessions.size()), 0, RoundingMode.HALF_UP),
                    busiest < 0 ? null : busiest));
        }
        return new Response(from, to, out);
    }

    /** gom đơn của một bàn (đã xếp theo giờ đặt) thành các lượt */
    private static List<Session> sessions(List<Row> orders) {
        List<Session> out = new ArrayList<>();
        LocalDateTime start = null, end = null;
        boolean closed = true;
        BigDecimal revenue = BigDecimal.ZERO;
        for (Row o : orders) {
            boolean oClosed = o.status() == OrderStatus.COMPLETED && o.end() != null;
            if (start != null && (end == null || !o.orderedAt().isAfter(end.plus(GAP)))) {
                // khách gọi thêm trong cùng lượt
                if (o.end() != null && (end == null || o.end().isAfter(end))) end = o.end();
                closed &= oClosed;
            } else {
                if (start != null) out.add(new Session(start, end, closed && end != null, revenue));
                start = o.orderedAt();
                end = o.end();
                closed = oClosed;
                revenue = BigDecimal.ZERO;
            }
            // doanh thu thực thu: đơn hoàn tất / khách bùng, phần đã thu trừ phần đã hoàn
            if (o.status() == OrderStatus.COMPLETED || o.status() == OrderStatus.NO_SHOW) revenue = revenue.add(o.total());
        }
        if (start != null) out.add(new Session(start, end, closed && end != null, revenue));
        return out;
    }
}
