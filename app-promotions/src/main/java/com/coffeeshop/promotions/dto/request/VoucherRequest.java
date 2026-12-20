package com.coffeeshop.promotions.dto.request;

import com.coffeeshop.promotions.entity.enums.*;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
public class VoucherRequest {

    @Size(max = 50)
    private String code;

    @NotBlank(message = "Tên voucher không được để trống")
    @Size(max = 150)
    private String name;

    // --- Cấu hình giảm giá & số lượng ---
    @NotNull(message = "Loại giảm giá không được để trống")
    private PromotionType discountType;

    @NotNull(message = "Giá trị giảm không được để trống")
    @DecimalMin(value = "0.0", inclusive = true)
    private BigDecimal discountValue;

    @NotNull(message = "Giá trị đơn tối thiểu không được để trống")
    @DecimalMin(value = "0.0", inclusive = true)
    private BigDecimal minOrderValue;

    @NotNull(message = "Giá trị đơn tối đa không được để trống")
    @DecimalMin(value = "0.0", inclusive = true)
    private BigDecimal maxOrderValue;

    @Min(1)
    @NotNull(message = "Số lượng voucher tối đa không được để trống")
    private Integer maxQuantity;

    @Min(1)
    @NotNull(message = "Số ngày hiệu lực voucher không được để trống")
    private Integer validDays;

    // --- Nhóm khách hàng áp dụng ---
    @NotNull(message = "Nhóm khách hàng áp dụng không được để trống")
    private CustomerGroupStatus customerGroupStatus;
    private Long customerGroupId;

    // --- Phạm vi & nhóm áp dụng ---
    @NotNull(message = "Phạm vi voucher không được để trống")
    private VoucherScope voucherScope;

    private CoffeeScopeType coffeeScopeType;
    private Long categoryId;
    private Long coffeeId;

    private PaymentScopeType paymentScopeType;

    // --- Thời gian hiệu lực & trạng thái vận hành ---
    @NotNull(message = "Ngày bắt đầu không được để trống")
    private LocalDateTime startDate;

    @NotNull(message = "Ngày kết thúc không được để trống")
    private LocalDateTime endDate;

    private PromotionStatus status;
    private AutoActivationStatus autoActivationStatus;

    private Boolean autoIssueEnabled;

    @Digits(integer = 6, fraction = 9, message = "Khoảng cách phát tối đa 999999 giờ, độ chính xác tối đa 9 chữ số thập phân")
    @DecimalMin(value = "0", inclusive = false, message = "Khoảng cách giữa các lần phát phải lớn hơn 0 giờ")
    private BigDecimal autoIssueIntervalHours;
}
