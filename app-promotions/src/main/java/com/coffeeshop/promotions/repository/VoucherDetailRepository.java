package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.VoucherDetail;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface VoucherDetailRepository extends JpaRepository<VoucherDetail, Long> {

    // --- Kiểm tra & đếm ---
    boolean existsByCode(String code);

    long countByStatus(VoucherStatus status);

    long countByCustomerIdAndVoucher_Id(Long customerId, Long voucherId);

    @Query("""
        select count(d) from VoucherDetail d where d.voucher.id = :voucherId
          and (d.status = com.coffeeshop.promotions.entity.enums.VoucherStatus.UNISSUED
            or d.status = com.coffeeshop.promotions.entity.enums.VoucherStatus.USED
            or (d.status = com.coffeeshop.promotions.entity.enums.VoucherStatus.ISSUED
                and (d.expiresAt is null or d.expiresAt > :now)))
        """)
    long countTakenSlots(@Param("voucherId") Long voucherId, @Param("now") LocalDateTime now);

    // --- Truy vấn danh sách (List) ---
    List<VoucherDetail> findByStatus(VoucherStatus status);

    List<VoucherDetail> findByVoucher_IdAndStatus(Long voucherId, VoucherStatus status);

    List<VoucherDetail> findByVoucher_IdAndStatusIn(Long voucherId, List<VoucherStatus> statuses);

    @EntityGraph(attributePaths = {"voucher", "voucher.customerGroup", "customer"})
    List<VoucherDetail> findAllByOrderByIssuedAtDesc();

    @EntityGraph(attributePaths = {"voucher", "voucher.customerGroup", "customer"})
    List<VoucherDetail> findByVoucher_IdOrderByIssuedAtDesc(Long voucherId);

    // --- Truy vấn phân trang (Page) ---
    @EntityGraph(attributePaths = {"voucher", "customer", "order"})
    Page<VoucherDetail> findAllByOrderByIssuedAtDesc(Pageable pageable);

    Page<VoucherDetail> findByVoucher_IdOrderByIssuedAtDesc(Long voucherId, Pageable pageable);

    @Query("""
        SELECT COUNT(vd)
        FROM VoucherDetail vd
        WHERE vd.customer.id = :customerId
          AND vd.voucherSourceType = com.coffeeshop.promotions.entity.enums.VoucherSourceType.MINI_GAME
          AND vd.voucher.id IN (
              SELECT DISTINCT item.voucher.id
              FROM MiniGameItem item
              WHERE item.miniGame.id = :miniGameId
                AND item.voucher IS NOT NULL
          )
        """)
    long countIssuedMiniGameVouchersByCustomer(
            @Param("miniGameId") Long miniGameId,
            @Param("customerId") Long customerId
    );
}
