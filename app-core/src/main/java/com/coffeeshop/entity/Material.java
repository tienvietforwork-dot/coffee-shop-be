package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * Nguyên liệu dạng thô: tên, đơn vị tính (dùng chung — bảng units), số lượng hiện có = tổng còn lại các lô
 * ({@link MaterialBatch}). Định lượng mỗi ly nằm ở công thức (recipe_materials); bắt đầu pha một đơn thì tự trừ
 * từ lô đang tiêu hao, món thiếu nguyên liệu tự "Hết món" (StockService).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "materials")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE materials SET del_flag = true WHERE id = ?")
public class Material extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(nullable = false, length = 20)
    private String unit;
    /** số lượng hiện có, theo {@link #unit} = tổng còn lại các lô (chỉ StockService / MaterialBatchService đổi) */
    @Builder.Default
    @Column(nullable = false, precision = 12, scale = 2)
    private java.math.BigDecimal quantity = java.math.BigDecimal.ZERO;
    /** lô còn hạn ≤ số ngày này thì cảnh báo sắp hết hạn (riêng từng nguyên liệu) */
    @Builder.Default
    @Column(name = "expiry_warning_days", nullable = false)
    private int expiryWarningDays = 7;
    /** lô đang tiêu hao: đơn bắt đầu pha trừ lô này trước */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consuming_batch_id")
    private MaterialBatch consumingBatch;
    /** Giá vốn cho một đơn vị nguyên liệu (đồng/g, ml, quả, ...); null khi chưa khai báo. */
    @Column(name = "unit_cost", precision = 12, scale = 2)
    private java.math.BigDecimal unitCost;
}
