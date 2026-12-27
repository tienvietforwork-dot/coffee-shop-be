package com.coffeeshop.dto.response;

import com.coffeeshop.entity.DiningTable;
import com.coffeeshop.entity.enums.TableStatus;

import java.math.BigDecimal;

/**
 * Bàn; các trường thống kê chỉ có ở danh sách (màn Bàn & mã QR), null ở chỗ khác:
 * openOrders / openAmount = đơn đang mở tại bàn (chưa xong hoặc chưa thu tiền), todayOrders / todayRevenue = đơn tại bàn hôm nay.
 */
public record DiningTableResponse(Long id, String tableNo, String qrCode, String floor, String area, Long floorId, Long areaId, Integer capacity,
                                  TableStatus status,
                                  Integer openOrders, BigDecimal openAmount, Long todayOrders, BigDecimal todayRevenue) {

    public record Stats(int openOrders, BigDecimal openAmount, long todayOrders, BigDecimal todayRevenue) {
        public static final Stats EMPTY = new Stats(0, BigDecimal.ZERO, 0, BigDecimal.ZERO);
    }

    public static DiningTableResponse from(DiningTable t) {
        return new DiningTableResponse(t.getId(), t.getTableNo(), t.getQrCode(), t.getFloor(), t.getArea(),
                t.getTableFloor() == null ? null : t.getTableFloor().getId(), t.getTableArea() == null ? null : t.getTableArea().getId(),
                t.getCapacity(), t.getStatus(), null, null, null, null);
    }

    public static DiningTableResponse from(DiningTable t, Stats s) {
        return new DiningTableResponse(t.getId(), t.getTableNo(), t.getQrCode(), t.getFloor(), t.getArea(),
                t.getTableFloor() == null ? null : t.getTableFloor().getId(), t.getTableArea() == null ? null : t.getTableArea().getId(),
                t.getCapacity(), t.getStatus(), s.openOrders(), s.openAmount(), s.todayOrders(), s.todayRevenue());
    }
}
