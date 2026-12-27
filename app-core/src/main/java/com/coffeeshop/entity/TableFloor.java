package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/** Tầng (Tầng trệt, Lầu 1…): sơ đồ bàn nhóm theo tầng (theo {@code sortOrder}) rồi theo khu vực. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "table_floors")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE table_floors SET del_flag = true WHERE id = ?")
public class TableFloor extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 50)
    private String name;
    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;
}
