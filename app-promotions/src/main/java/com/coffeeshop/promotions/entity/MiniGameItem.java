package com.coffeeshop.promotions.entity;

import com.coffeeshop.promotions.entity.enums.RewardType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "mini_game_items")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE mini_game_items SET del_flag = true WHERE id = ?")
public class MiniGameItem extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mini_game_id", nullable = false)
    private MiniGame miniGame;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "reward_type", nullable = false, length = 30)
    private RewardType rewardType;

    @Column(name = "points_amount")
    private Long pointsAmount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voucher_id")
    private Voucher voucher;

    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private Long quantity = 0L;

    @Column(name = "weight", nullable = false)
    @Builder.Default
    private Long weight = 1L;

    @Column(name = "display_order", nullable = false)
    @Builder.Default
    private Long displayOrder = 0L;

    @Column(name = "color_hex", nullable = false, length = 20)
    @Builder.Default
    private String colorHex = "#d97706";

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean isActive = true;
}
