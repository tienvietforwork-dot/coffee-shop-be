package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * Cấu hình giao hàng (1 dòng, id = 1): quán tự giao, phí ship tính theo quãng đường từ quán tới địa chỉ khách
 * (bậc phí ở {@link DeliveryFeeTier}); miễn phí ship từ … đ, đơn tối thiểu để giao.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "delivery_settings")
public class DeliverySetting extends BaseEntity {
    public static final long ID = 1L;

    @Id
    private Long id;
    /** điểm xuất phát của người giao (bản đồ tuyến giao, ước tính giờ tới) */
    @Column(name = "shop_address", nullable = false, length = 255)
    private String shopAddress;
    @Column(name = "shop_lat")
    private Double shopLat;
    @Column(name = "shop_lng")
    private Double shopLng;
    /** giờ mở cửa (giờ Việt Nam); null = mở cả ngày. closeTime &lt; openTime = đóng sau nửa đêm */
    @Convert(converter = HhmmConverter.class)
    @Column(name = "open_time", length = 5)
    private java.time.LocalTime openTime;
    @Convert(converter = HhmmConverter.class)
    @Column(name = "close_time", length = 5)
    private java.time.LocalTime closeTime;
    /** miễn phí ship khi tiền hàng (sau giảm giá) từ mức này; null = không miễn phí */
    @Column(name = "free_ship_threshold", precision = 12, scale = 2)
    private BigDecimal freeShipThreshold;
    /** đơn tối thiểu để giao; null = không giới hạn */
    @Column(name = "min_order_amount", precision = 12, scale = 2)
    private BigDecimal minOrderAmount;
    /** nhóm khách CRM (customer_groups.id, phân cách dấu phẩy) được miễn phí giao hàng — VD "Thân thiết", "VIP"; null = không */
    @Column(name = "free_ship_group_ids", length = 255)
    private String freeShipGroupIds;
    /** khách đã bùng ≥ N đơn thì đặt online / QR phải thanh toán trước; 0 = tắt */
    @Builder.Default
    @Column(name = "no_show_limit", nullable = false)
    private Integer noShowLimit = 2;

    public java.util.List<Long> freeShipGroups() {
        if (freeShipGroupIds == null || freeShipGroupIds.isBlank()) return java.util.List.of();
        return java.util.Arrays.stream(freeShipGroupIds.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList();
    }
}
