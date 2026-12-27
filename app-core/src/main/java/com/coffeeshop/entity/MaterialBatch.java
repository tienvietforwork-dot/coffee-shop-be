package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lô nguyên liệu = một dòng nhập kho: quy cách (chụp lại tên + dung tích lúc nhập) × số gói, một hạn sử dụng chung.
 * {@link #remaining} theo đơn vị tính; tổng remaining các lô = {@link Material#getQuantity()}.
 * Lô "tồn đầu" chuyển từ số lượng cũ không có quy cách / hạn.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "material_batches")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE material_batches SET del_flag = true WHERE id = ?")
public class MaterialBatch extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 20)
    private String code;
    @Column(name = "receipt_code", length = 20)
    private String receiptCode;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "material_id", nullable = false)
    private Material material;
    @Column(name = "package_id")
    private Long packageId;
    @Column(name = "package_name", length = 50)
    private String packageName;
    @Column(name = "package_size", precision = 12, scale = 2)
    private BigDecimal packageSize;
    @Column(name = "package_count", precision = 12, scale = 2)
    private BigDecimal packageCount;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal quantity;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal remaining;
    @Column(name = "expiry_date")
    private LocalDate expiryDate;
    @Column(name = "received_date", nullable = false)
    private LocalDate receivedDate;
    @Column(length = 255)
    private String note;
}
