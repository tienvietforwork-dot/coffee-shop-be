package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/** Đơn vị tính dùng chung cho mọi nguyên liệu; {@link Material#getUnit()} giữ tên đơn vị. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "units")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE units SET del_flag = true WHERE id = ?")
public class Unit extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 20)
    private String name;
}
