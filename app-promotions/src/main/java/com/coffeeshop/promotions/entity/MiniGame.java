package com.coffeeshop.promotions.entity;

import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.GameType;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "mini_games")
@SQLRestriction("del_flag = false")
@SQLDelete(sql = "UPDATE mini_games SET del_flag = true WHERE id = ?")
public class MiniGame extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "game_type", nullable = false)
    private GameType gameType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PromotionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_type", nullable = false)
    private CustomerGroupStatus customerGroupStatus;

    @Column(name = "customer_group_id")
    private Long customerGroupId;

    @Column(name = "max_plays_per_user", nullable = false)
    private Long maxPlaysPerUser;

    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private Long quantity = 0L;

    @Column(name = "max_quantity", nullable = false)
    private Long maxQuantity;

    @Column(name = "start_date", nullable = false)
    private LocalDateTime startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDateTime endDate;

    @OneToMany(mappedBy = "miniGame", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @Builder.Default
    private List<MiniGameItem> miniGameItems = new ArrayList<>();
}
