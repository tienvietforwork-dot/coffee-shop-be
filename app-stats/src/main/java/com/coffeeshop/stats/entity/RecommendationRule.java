package com.coffeeshop.stats.entity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;
@Getter
@Setter
@Entity
@Table(name="recommendation_rules")
public class RecommendationRule {

    @Id
    @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;

    @Column(nullable=false,length=150)
    private String name;

    @Column(nullable=false,length=24)
    private String type="PRODUCT";

    @Column(nullable=false,length=24)
    private String strategy="MANUAL";

    @Column(name="ab_test_enabled",nullable=false)
    private boolean abTestEnabled;

    @Column(name="variant_b_strategy",nullable=false,length=24)
    private String variantBStrategy="MANUAL";

    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="anchor_coffee_id")
    private Coffee anchorCoffee;

    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="target_coffee_id")
    private Coffee targetCoffee;

    /** Additional manually selected targets; the first target remains in target_coffee_id. */
    @ElementCollection(fetch=FetchType.EAGER)
    @CollectionTable(name="recommendation_rule_targets", joinColumns=@JoinColumn(name="rule_id"))
    @Column(name="coffee_id", nullable=false)
    private Set<Long> additionalTargetCoffeeIds = new LinkedHashSet<>();

    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="variant_b_coffee_id")
    private Coffee variantBCoffee;

    @Column(nullable=false)
    private int priority=0;

    @Column(name="max_impressions_per_visitor", nullable=false)
    private int maxImpressionsPerVisitor=3;

    @Column(name="exposure_window_hours", nullable=false)
    private int exposureWindowHours=24;

    @ElementCollection(fetch=FetchType.EAGER)
    @CollectionTable(name="recommendation_rule_excluded_coffees", joinColumns=@JoinColumn(name="rule_id"))
    @Column(name="coffee_id")
    private Set<Long> excludedCoffeeIds = new LinkedHashSet<>();

    @Column(nullable=false,length=16)
    private String status="DRAFT";

    @Column(name="created_at",nullable=false)
    private LocalDateTime createdAt=LocalDateTime.now();

    @Column(name="updated_at")
    private LocalDateTime updatedAt;
}
