package com.coffeeshop.entity.enums;

/**
 * UNISSUED / ENDED are written by app-promotions: UNISSUED = đã gán cho khách nhưng loại voucher còn nháp hoặc đang
 * tạm dừng (chưa dùng được); ENDED = loại voucher đã kết thúc. Phải khớp enum cùng tên bên app-promotions.
 */
public enum VoucherStatus {
    UNISSUED, ISSUED, USED, EXPIRED, REVOKED, ENDED
}
