package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.Promotion;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PromotionRepository extends JpaRepository<Promotion, Long> {

    @EntityGraph(attributePaths = {"promotionItems", "promotionItems.coffee"})
    List<Promotion> findAll();

    long countByNameStartingWith(String namePrefix);

    List<Promotion> findByStatusIn(List<PromotionStatus> statuses);

    boolean existsByCodeIgnoreCase(String code);

    List<Promotion> findByCodeStartingWithIgnoreCase(String prefix);


    @Query("""
        SELECT COUNT(o.id)
        FROM Order o
        WHERE o.promotionId = :promotionId
          AND o.orderedAt BETWEEN :fromDate AND :toDate
        """)
    Long countOrdersByPromotion(
            @Param("promotionId") Long promotionId,
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate
    );

    @Query("""
        SELECT COALESCE(SUM(o.totalAmount), 0)
        FROM Order o
        WHERE o.promotionId = :promotionId
          AND o.orderedAt BETWEEN :fromDate AND :toDate
        """)
    BigDecimal sumRevenueByPromotion(
            @Param("promotionId") Long promotionId,
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate
    );

    @Query("""
        SELECT COALESCE(SUM(o.discountAmount), 0)
        FROM Order o
        WHERE o.promotionId = :promotionId
          AND o.orderedAt BETWEEN :fromDate AND :toDate
        """)
    BigDecimal sumDiscountAmountByPromotion(
            @Param("promotionId") Long promotionId,
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate
    );

    @Query("""
        SELECT COALESCE(AVG(o.totalAmount), 0)
        FROM Order o
        WHERE o.promotionId IS NULL
          AND o.orderedAt BETWEEN :fromDate AND :toDate
        """)
    BigDecimal avgOrderValueWithoutPromotion(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate
    );


}