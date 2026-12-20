package com.coffeeshop.promotions.dto.response;

import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.enums.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherResponse {

    // --- Định danh & thông tin cơ bản ---
    private Long id;
    private String code;
    private String name;

    // --- Cấu hình giảm giá & số lượng ---
    private PromotionType discountType;
    private BigDecimal discountValue;
    private BigDecimal minOrderValue;
    private BigDecimal maxOrderValue;
    private Integer quantity;
    private Integer maxQuantity;
    private Integer validDays;

    // --- Nhóm khách hàng áp dụng ---
    private CustomerGroupStatus customerGroupStatus;
    private Long customerGroupId;

    // --- Phạm vi & nhóm áp dụng ---
    private VoucherScope voucherScope;

    private CoffeeScopeType coffeeScopeType;
    private Long category;
    private Long coffee;

    private PaymentScopeType paymentScopeType;

    // --- Thời gian hiệu lực & trạng thái vận hành ---
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private PromotionStatus status;
    private AutoActivationStatus autoActivationStatus;
    private Boolean autoIssueEnabled;
    private BigDecimal autoIssueIntervalHours;

    // --- Quan hệ ---
    @Builder.Default
    private List<VoucherDetailResponse> voucherDetails = new ArrayList<>();

    public VoucherResponse(Voucher voucher) {
        this(voucher, true);
    }

    private VoucherResponse(Voucher voucher, boolean includeDetails) {
        if (voucher == null) {
            return;
        }
        this.id = voucher.getId();
        this.code = voucher.getCode();
        this.name = voucher.getName();
        this.discountType = voucher.getDiscountType();
        this.discountValue = voucher.getDiscountValue();
        this.minOrderValue = voucher.getMinOrderValue();
        this.maxOrderValue = voucher.getMaxOrderValue();
        this.quantity = voucher.getQuantity();
        this.maxQuantity = voucher.getMaxQuantity();
        this.validDays = voucher.getValidDays();
        this.customerGroupStatus = voucher.getCustomerGroupStatus();
        this.customerGroupId = voucher.getCustomerGroup() != null ? voucher.getCustomerGroup().getId() : null;
        this.voucherScope = voucher.getVoucherScope();
        this.coffeeScopeType = voucher.getCoffeeScopeType();
        this.category = voucher.getCategoryId();
        this.coffee = voucher.getCoffeeId();
        this.paymentScopeType = voucher.getPaymentScopeType();
        this.startDate = voucher.getStartDate();
        this.endDate = voucher.getEndDate();
        this.status = voucher.getStatus();
        this.autoActivationStatus = voucher.getAutoActivationStatus();
        this.autoIssueEnabled = voucher.getAutoIssueEnabled();
        this.autoIssueIntervalHours = voucher.getAutoIssueIntervalHours();
        this.voucherDetails = includeDetails && voucher.getVoucherDetails() != null
                ? voucher.getVoucherDetails().stream()
                        .map(VoucherDetailResponse::new)
                        .collect(Collectors.toList())
                : new ArrayList<>();
    }

    public static VoucherResponse from(Voucher voucher) {
        return new VoucherResponse(voucher, false);
    }
}