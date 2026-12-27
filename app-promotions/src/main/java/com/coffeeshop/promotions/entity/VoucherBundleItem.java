package com.coffeeshop.promotions.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Builder
@Table(name = "voucher_bundle_items")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE voucher_bundle_items SET del_flag = true WHERE id = ?")
public class VoucherBundleItem extends BaseEntity{

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "quantity_per_bundle", nullable = false)
    private Long quantityPerBundle;

    @Column(name = "bundle_item_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal bundleItemValue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voucher_id", nullable = false)
    private Voucher voucher;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voucher_bundle_id", nullable = false)
    private VoucherBundle voucherBundle;
}
