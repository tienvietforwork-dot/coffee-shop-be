package com.coffeeshop.entity.enums;

/**
 * Only ACTIVE types are issued. INACTIVE / PAUSED = ngừng phát: voucher đã phát vẫn dùng được đến hạn.
 * DRAFT / ENDED are written by app-promotions; app-core treats them like inactive types.
 */
public enum VoucherTypeStatus {
    DRAFT, ACTIVE, INACTIVE, PAUSED, ENDED
}
