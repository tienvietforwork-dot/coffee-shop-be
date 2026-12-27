package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.VoucherBundle;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VoucherBundleRepository extends JpaRepository<VoucherBundle, Long> {

    @EntityGraph(attributePaths = { "voucherBundleItems", "voucherBundleItems.voucher" })
    @Query("SELECT DISTINCT v FROM VoucherBundle v")
    List<VoucherBundle> findAllWithBundleItems();

    @EntityGraph(attributePaths = { "voucherBundleItems", "voucherBundleItems.voucher" })
    @Query("SELECT v FROM VoucherBundle v WHERE v.id = :id")
    Optional<VoucherBundle> findByIdWithItems(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM VoucherBundle v WHERE v.id = :id")
    Optional<VoucherBundle> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT v.code FROM VoucherBundle v WHERE v.code LIKE :prefix")
    List<String> findCodesByPrefix(@Param("prefix") String prefix);
    
    @Query(value = "SELECT code FROM voucher_bundles WHERE code LIKE :prefix", nativeQuery = true)
    List<String> findAllCodesIncludingDeletedByPrefix(@Param("prefix") String prefix);

    @Query(value = "SELECT EXISTS(SELECT 1 FROM voucher_bundles WHERE LOWER(code) = LOWER(:code))", nativeQuery = true)
    boolean existsByCodeIncludingDeleted(@Param("code") String code);



    boolean existsByCodeAndIdNot(String code, Long id);

    boolean existsByCode(String code);
}
