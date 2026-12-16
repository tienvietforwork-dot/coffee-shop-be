package com.coffeeshop.dto.request;

import com.coffeeshop.entity.enums.OrderType;
import com.coffeeshop.entity.enums.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** Customer checkout of a QR / online cart. */
public record CheckoutRequest(
        @NotBlank String sessionCode,
        @NotNull OrderType orderType,
        @Size(max = 100) String customerName,
        @Pattern(regexp = "^0\\d{9,10}$", message = "invalid phone number") String customerPhone,
        Long addressId,
        @Valid DeliveryAddressRequest delivery,
        LocalDateTime pickupTime,
        @NotNull PaymentMethod paymentMethod,
        @Size(max = 30) String voucherCode,
        String note,
        /** nhận thông báo đơn qua email (không bắt buộc) */
        @Email(message = "Email không hợp lệ") @Size(max = 100) String customerEmail,
        /** IDs from recommendation impressions that led to items in this cart. */
        @Size(max = 100) @Valid List<RecommendationAttributionRequest> recommendationAttributions,
        @Size(max = 100) @Valid List<ProductPlacementAttributionRequest> placementAttributions,
        @Size(max = 100) String recommendationVisitorId) {

    public record RecommendationAttributionRequest(
            @NotNull @jakarta.validation.constraints.Positive Long ruleId,
            @NotNull @jakarta.validation.constraints.Positive Long coffeeId,
            @NotBlank @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
            String impressionId) {
    }

    public record ProductPlacementAttributionRequest(
            @NotNull @jakarta.validation.constraints.Positive Long placementId,
            @NotNull @jakarta.validation.constraints.Positive Long coffeeId,
            @NotBlank @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
            String impressionId) {
    }
}
