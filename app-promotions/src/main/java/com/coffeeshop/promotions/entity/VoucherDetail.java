package com.coffeeshop.promotions.entity;

import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "voucher_details")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE voucher_details SET del_flag = true WHERE id = ?")
public class VoucherDetail extends BaseEntity{

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voucher_id", nullable = false)
    @JsonIgnore
    private Voucher voucher;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;


    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private VoucherStatus status;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "voucher_source_type", nullable = false)
    @Builder.Default
    private VoucherSourceType voucherSourceType = VoucherSourceType.COMPENSATION;


    @Column(name = "gifted_by")
    private Long giftedBy;

    @Column(name = "voucher_template_id")
    private Long voucherTemplateId;



    @PrePersist
    public void onCreate() {
        super.onCreateAudit();

        LocalDateTime now = LocalDateTime.now();
        if (this.issuedAt == null) {
            this.issuedAt = now;
        }

        if (this.expiresAt == null) {
            int validDays = (this.voucher != null && this.voucher.getValidDays() != null) ? this.voucher.getValidDays() : 30;
            this.expiresAt = this.issuedAt.plusDays(validDays);
        }

        if (this.status == null) {
            this.status = VoucherStatus.ISSUED;
        }

        if (this.voucherSourceType == null) {
            this.voucherSourceType = VoucherSourceType.COMPENSATION;
        }
    }



}
