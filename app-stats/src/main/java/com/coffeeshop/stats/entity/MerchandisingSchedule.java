package com.coffeeshop.stats.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "merchandising_schedules")
public class MerchandisingSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "coffee_id")
    private Coffee coffee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_bundle_id")
    private ProductBundle productBundle;

    @Column(nullable = false, length = 24)
    private String section = "FEATURED";

    @Column(nullable = false, length = 24)
    private String slot = "MORNING";

    @Column(nullable = false)
    private Integer priority = 0;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(name = "ends_at", nullable = false)
    private LocalDateTime endsAt;

    @Column(name = "weekdays", length = 30)
    private String weekdays;

    @Column(name = "months", length = 40)
    private String months;

    @Column(nullable = false, length = 16)
    private String status = "DRAFT";

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
