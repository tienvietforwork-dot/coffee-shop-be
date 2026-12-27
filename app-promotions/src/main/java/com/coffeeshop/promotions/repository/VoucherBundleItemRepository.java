package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.VoucherBundleItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface VoucherBundleItemRepository extends JpaRepository<VoucherBundleItem, Long> {

    boolean existsByVoucher_Id(Long voucherId);

    // Nếu entity VoucherBundleItem có delFlag (soft-delete):
    boolean existsByVoucher_IdAndDelFlagFalse(Long voucherId);

}
