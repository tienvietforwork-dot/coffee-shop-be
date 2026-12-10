package com.coffeeshop.repository;

import com.coffeeshop.entity.MaterialBatchMovement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MaterialBatchMovementRepository extends JpaRepository<MaterialBatchMovement, Long> {

    @Query("select mv from MaterialBatchMovement mv join fetch mv.batch b join fetch b.material where mv.orderId = :orderId order by mv.id")
    List<MaterialBatchMovement> findByOrder(Long orderId);

    @Query("select mv from MaterialBatchMovement mv where mv.batch.id = :batchId order by mv.id desc")
    List<MaterialBatchMovement> findByBatch(Long batchId);
}
