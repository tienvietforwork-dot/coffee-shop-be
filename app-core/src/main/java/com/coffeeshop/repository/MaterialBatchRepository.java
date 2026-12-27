package com.coffeeshop.repository;

import com.coffeeshop.entity.MaterialBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;

public interface MaterialBatchRepository extends JpaRepository<MaterialBatch, Long> {

    /** lô còn hàng của mọi nguyên liệu, hạn gần nhất trước (lô chưa có hạn ở cuối) */
    @Query("select b from MaterialBatch b join fetch b.material where b.remaining > 0 order by b.expiryDate asc nulls last, b.id asc")
    List<MaterialBatch> findAllInStock();

    /** lô còn hàng của một nguyên liệu, thứ tự tiêu hao khi lô đang tiêu hao không đủ: hạn gần nhất trước */
    @Query("select b from MaterialBatch b where b.material.id = :materialId and b.remaining > 0 order by b.expiryDate asc nulls last, b.id asc")
    List<MaterialBatch> findInStock(Long materialId);

    /** lô còn hàng có hạn ≤ hôm nay + số ngày cảnh báo của nguyên liệu (gồm cả lô đã quá hạn) */
    @Query("""
            select b from MaterialBatch b join fetch b.material m
            where b.remaining > 0 and b.expiryDate is not null
              and b.expiryDate <= :lastDay order by b.expiryDate asc, b.id asc""")
    List<MaterialBatch> findInStockExpiringBy(LocalDate lastDay);

    boolean existsByMaterialId(Long materialId);

    long countByCodeStartingWith(String prefix);

    long countByReceiptCodeStartingWith(String prefix);
}
