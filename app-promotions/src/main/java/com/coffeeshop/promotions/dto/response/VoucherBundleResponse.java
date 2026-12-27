    package com.coffeeshop.promotions.dto.response;

    import com.coffeeshop.promotions.entity.VoucherBundle;
    import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
    import com.coffeeshop.promotions.entity.enums.PromotionStatus;
    import lombok.Data;

    import java.math.BigDecimal;
    import java.util.ArrayList;
    import java.util.List;
    import java.util.stream.Collectors;

    @Data
    public class VoucherBundleResponse {

        private Long id;
        private String code;
        private String name;

        private BigDecimal price;
        private BigDecimal bundleValue;

        private Integer validDays;
        private Integer quantity;
        private Integer maxQuantity;

        private CustomerGroupStatus customerGroupStatus;
        private Long customerGroupId;
        private PromotionStatus status;

        private List<VoucherBundleItemResponse> voucherBundleItem = new ArrayList<>();

        public VoucherBundleResponse(VoucherBundle voucherBundle) {
            this.id = voucherBundle.getId();
            this.code = voucherBundle.getCode();
            this.name = voucherBundle.getName();
            this.price = voucherBundle.getPrice();
            this.bundleValue = voucherBundle.getBundleValue();
            this.validDays = voucherBundle.getValidDays();
            this.quantity = voucherBundle.getQuantity();
            this.maxQuantity = voucherBundle.getMaxQuantity();
            this.customerGroupStatus = voucherBundle.getCustomerGroupStatus();
            this.customerGroupId = voucherBundle.getCustomerGroupId();
            this.status = voucherBundle.getStatus();
            this.voucherBundleItem = voucherBundle.getVoucherBundleItems() != null
                    ? voucherBundle.getVoucherBundleItems().stream()
                    .map(VoucherBundleItemResponse::new)
                    .collect(Collectors.toList())
                    : new ArrayList<>();
        }
    }
