package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/** Số thứ tự đơn đã phát trong một ngày; đơn mới lấy {@code lastNo + 1} (khóa dòng của ngày khi tăng). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "order_daily_counters")
public class OrderDailyCounter {
    @Id
    @Column(name = "order_date")
    private LocalDate day;
    @Column(name = "last_no", nullable = false)
    private int lastNo;
}
