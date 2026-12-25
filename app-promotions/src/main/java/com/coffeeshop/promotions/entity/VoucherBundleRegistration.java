package com.coffeeshop.promotions.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Một lượt khách đăng ký / mua gói voucher: giá và thời điểm lúc bán, dùng cho doanh thu gói theo ngày. */
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Builder
@Table(name = "voucher_bundle_registrations")
@SQLRestriction("del_flag = false")
public class VoucherBundleRegistration extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "voucher_bundle_id", nullable = false)
    private Long voucherBundleId;

    /** null = lượt bán cũ, trước khi có bảng này. */
    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "price", nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;
}
