package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.MiniGameItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MiniGameItemRepository extends JpaRepository<MiniGameItem, Long> {

    @Query("""
            SELECT i FROM MiniGameItem i
            LEFT JOIN FETCH i.voucher
            WHERE i.miniGame.id = :miniGameId
            ORDER BY i.displayOrder ASC, i.id ASC
            """)
    List<MiniGameItem> findAllByMiniGameIdOrdered(@Param("miniGameId") Long miniGameId);

    @Query("""
            SELECT i FROM MiniGameItem i
            LEFT JOIN FETCH i.voucher
            WHERE i.miniGame.id = :miniGameId
              AND i.isActive = true
              AND i.quantity > 0
            ORDER BY i.displayOrder ASC, i.id ASC
            """)
    List<MiniGameItem> findEligibleItems(@Param("miniGameId") Long miniGameId);

    Optional<MiniGameItem> findByIdAndMiniGame_Id(Long id, Long miniGameId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM MiniGameItem i WHERE i.id = :id")
    Optional<MiniGameItem> findByIdForUpdate(@Param("id") Long id);
}
