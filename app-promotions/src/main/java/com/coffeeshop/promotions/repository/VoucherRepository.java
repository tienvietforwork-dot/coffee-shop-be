package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.Voucher;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;

@Repository
public interface VoucherRepository extends JpaRepository<Voucher, Long> {

    long countByNameStartingWith(String name);

    List<Voucher> findByStatusIn(List<PromotionStatus> statuses);

    @EntityGraph(attributePaths = {"customerGroup", "voucherDetails"})
    @Query("SELECT v FROM Voucher v")
    List<Voucher> findAllWithDetails();

    boolean existsByCodeIgnoreCase(String code);

    @Query("SELECT v.code FROM Voucher v WHERE UPPER(SUBSTRING(v.code, 1, 3)) = 'VC_'")
    List<String> findVoucherCodesWithDefaultPrefix();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE v.id = :id")
    Optional<Voucher> findByIdForUpdate(@Param("id") Long id);

    @Query("""
        SELECT CASE WHEN COUNT(vbi) > 0 THEN true ELSE false END
        FROM VoucherBundleItem vbi
        WHERE vbi.voucher.id = :voucherId
          AND COALESCE(vbi.delFlag, false) = false
        """)
    boolean existsActiveByVoucherId(@Param("voucherId") Long voucherId);



}
