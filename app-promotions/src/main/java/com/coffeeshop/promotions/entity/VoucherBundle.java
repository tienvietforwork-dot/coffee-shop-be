package com.coffeeshop.promotions.entity;

import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Builder
@Table(name = "voucher_bundles")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE voucher_bundles SET del_flag = true WHERE id = ?")
public class VoucherBundle extends BaseEntity{

    // Thông tin cơ bản

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "name",nullable = false, length = 150)
    private String name;

    // Định giá & quy đổi
    @Column(name = "price", nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "bundle_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal bundleValue;

    // Hạn dùng & số lượng

    @Column(name = "valid_days", nullable = false)
    private Integer validDays;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "max_quantity", nullable = false)
    private Integer maxQuantity;

    // Đối tượng áp dụng

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_groups_status", nullable = false)
    private CustomerGroupStatus customerGroupStatus;

    @Column(name = "customer_group_id")
    private Long customerGroupId;

    // Trạng thái

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PromotionStatus status;

    // Quan hệ
    @JsonIgnore
    @OneToMany(mappedBy = "voucherBundle", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<VoucherBundleItem> voucherBundleItems = new ArrayList<>();



}
