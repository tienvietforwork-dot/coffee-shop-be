package com.coffeeshop.entity.enums;

/**
 * Only ACTIVE types are issued. INACTIVE = ngừng phát: voucher đã phát vẫn dùng được đến hạn.
 * PAUSED = tạm dừng: voucher đã phát chuyển UNISSUED, chưa dùng được cho tới khi mở lại.
 * DRAFT / ENDED are written by app-promotions; app-core treats them like inactive types.
 */
public enum VoucherTypeStatus {
    DRAFT, ACTIVE, INACTIVE, PAUSED, ENDED
}
