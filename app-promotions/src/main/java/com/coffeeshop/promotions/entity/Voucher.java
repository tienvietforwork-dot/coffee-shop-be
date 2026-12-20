package com.coffeeshop.promotions.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.coffeeshop.promotions.entity.enums.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "vouchers")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE vouchers SET del_flag = true WHERE id = ?")
public class Voucher extends BaseEntity {

    // --- Định danh & thông tin cơ bản ---
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;


    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    // --- Cấu hình giảm giá & số lượng ---
    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type")
    private PromotionType discountType;

    @Column(name = "discount_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "min_order_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal minOrderValue;


    @Column(name = "max_order_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal maxOrderValue;

    @Builder.Default
    @Column(name = "quantity", nullable = false)
    private Integer quantity = 0;

    @Column(name = "max_quantity", nullable = false)
    private Integer maxQuantity;

    @Column(name = "valid_days", nullable = false)
    private Integer validDays;



    // --- Nhóm khách hàng áp dụng ---
    @Enumerated(EnumType.STRING)
    @Column(name = "customer_group_status")
    private CustomerGroupStatus customerGroupStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_group_id")
    private CustomerGroup customerGroup;

    @Enumerated(EnumType.STRING)
    @Column(name = "voucher_scope", nullable = false)
    private VoucherScope voucherScope;

    // --- Nhóm sản phẩm áp dụng ---
    @Enumerated(EnumType.STRING)
    @Column(name = "coffee_scope_type")
    private CoffeeScopeType coffeeScopeType;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "coffee_id")
    private Long coffeeId;

    // --- Nhóm thanh toán áp dụng ---
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_scope_type")
    private PaymentScopeType paymentScopeType;


    // --- Thời gian hiệu lực & trạng thái vận hành ---
    @Column(name = "start_date", nullable = false)
    private LocalDateTime startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDateTime endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PromotionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "auto_activation_status", nullable = false)
    private AutoActivationStatus autoActivationStatus;

    @Builder.Default
    @Column(name = "auto_issue_enabled", nullable = false)
    private Boolean autoIssueEnabled = false;

    @Column(name = "auto_issue_enabled_before_pause")
    private Boolean autoIssueEnabledBeforePause;

    @Column(name = "auto_issue_interval_hours", precision = 15, scale = 9)
    private BigDecimal autoIssueIntervalHours;

    @Column(name = "auto_issue_next_at")
    private LocalDateTime autoIssueNextAt;

    @Column(name = "auto_issue_last_customer_id")
    private Long autoIssueLastCustomerId;

    // --- Quan hệ ---
    @JsonIgnore
    @OneToMany(mappedBy = "voucher", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<VoucherDetail> voucherDetails = new ArrayList<>();

    // --- Helper & Lifecycle ---
    public void addVoucherDetail(VoucherDetail item) {
        voucherDetails.add(item);
        item.setVoucher(this);
    }

    @PreUpdate
    public void onUpdate() {
        if (status == null) {
            status = PromotionStatus.DRAFT;
        }
    }
}