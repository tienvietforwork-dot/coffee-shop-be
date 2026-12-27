package com.coffeeshop.entity;

import com.coffeeshop.entity.enums.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "orders")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE orders SET del_flag = true WHERE id = ?")
public class Order extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_code", nullable = false, unique = true, length = 30)
    private String orderCode;
    /** số thứ tự trong ngày: đơn đầu tiên của ngày là 1 (gọi số, in phiếu / tem / hóa đơn) */
    @Column(name = "daily_no")
    private Integer dailyNo;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;
    /** Employee who last handled the order (taken from the logged-in account, no assignment). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "staff_id")
    private Staff staff;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "table_id")
    private DiningTable table;
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", unique = true)
    private Cart cart;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "promotion_id")
    private Promotion promotion;
    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 20)
    private OrderType orderType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderChannel channel;
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status = OrderStatus.PENDING;
    @Builder.Default
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;
    @Builder.Default
    @Column(name = "discount_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;
    /** Voucher đã dùng trên đơn (giữ lại cả khi đơn hủy và voucher được trả lại). */
    @Column(name = "voucher_code", length = 30)
    private String voucherCode;
    /** Phần voucher giảm; {@link #discountAmount} là tổng giảm (đợt giảm giá theo đơn + voucher). */
    @Builder.Default
    @Column(name = "voucher_discount", nullable = false, precision = 12, scale = 2)
    private BigDecimal voucherDiscount = BigDecimal.ZERO;
    @Builder.Default
    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;
    @Column(columnDefinition = "TEXT")
    private String note;
    @Column(name = "cancel_reason", columnDefinition = "TEXT")
    private String cancelReason;
    @Column(name = "pickup_time")
    private LocalDateTime pickupTime;
    /** đã trừ nguyên liệu (lúc bắt đầu pha) — hủy / từ chối sau đó thì cộng lại */
    @Builder.Default
    @Column(name = "stock_deducted", nullable = false)
    private boolean stockDeducted = false;
    /** đơn tự tạo từ gói giao định kỳ (delivery_subscriptions.id) */
    @Column(name = "subscription_id")
    private Long subscriptionId;
    @Builder.Default
    @Column(name = "ordered_at", nullable = false)
    private LocalDateTime orderedAt = LocalDateTime.now();
    @Builder.Default
    @OrderBy("id ASC")
    @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
    private List<OrderItem> items = new ArrayList<>();
    @Builder.Default
    @OrderBy("id ASC")
    @OneToMany(mappedBy = "order")
    private List<Payment> payments = new ArrayList<>();
    @OneToOne(mappedBy = "order", fetch = FetchType.LAZY)
    private Shipment shipment;
}
