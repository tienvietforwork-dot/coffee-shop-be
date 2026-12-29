package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.MiniGame;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MiniGameRepository extends JpaRepository<MiniGame, Long> {

    boolean existsByCodeIgnoreCase(String code);

    List<MiniGame> findAllByStatusOrderByIdDesc(PromotionStatus status);

    @Query("SELECT DISTINCT g FROM MiniGame g LEFT JOIN FETCH g.miniGameItems ORDER BY g.id DESC")
    List<MiniGame> findAllWithItemsOrderByIdDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM MiniGame g WHERE g.id = :id")
    Optional<MiniGame> findByIdForUpdate(@Param("id") Long id);



}
