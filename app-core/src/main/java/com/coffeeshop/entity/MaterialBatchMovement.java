package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;

/** Một lần lô thay đổi số còn lại: CONSUME (đơn bắt đầu pha), RESTORE (đơn hủy trả lại), DISPOSE (xuất hủy). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "material_batch_movements")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE material_batch_movements SET del_flag = true WHERE id = ?")
public class MaterialBatchMovement extends BaseEntity {
    public static final String CONSUME = "CONSUME";
    public static final String RESTORE = "RESTORE";
    public static final String DISPOSE = "DISPOSE";
    /** hao hụt do sự cố: đồ đã pha mà khách bùng, làm đổ / làm sai phải làm lại */
    public static final String WASTE = "WASTE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false)
    private MaterialBatch batch;
    @Column(name = "order_id")
    private Long orderId;
    @Column(nullable = false, length = 20)
    private String kind;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal quantity;
    @Column(length = 255)
    private String note;
}
