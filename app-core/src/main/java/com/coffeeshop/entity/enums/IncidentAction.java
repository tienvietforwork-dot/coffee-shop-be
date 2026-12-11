package com.coffeeshop.entity.enums;

/**
 * Hành động khi xử lý sự cố (ngoài phát voucher đền bù):
 * NONE – chỉ ghi phương án; REMAKE – làm lại món (trừ thêm nguyên liệu, ghi hao hụt); REFUND – hoàn tiền một phần;
 * NO_SHOW – khách bùng (không nhận / không trả tiền đồ đã pha).
 */
public enum IncidentAction {
    NONE, REMAKE, REFUND, NO_SHOW
}
