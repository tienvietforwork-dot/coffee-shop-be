package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/** Khu vực trong một tầng (Trong nhà, Sân vườn, Ban công…). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "table_areas")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE table_areas SET del_flag = true WHERE id = ?")
public class TableArea extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "floor_id", nullable = false)
    private TableFloor floor;
    @Column(nullable = false, length = 50)
    private String name;
    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;
}
