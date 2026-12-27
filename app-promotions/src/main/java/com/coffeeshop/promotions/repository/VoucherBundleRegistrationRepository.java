package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.VoucherBundleRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface VoucherBundleRegistrationRepository extends JpaRepository<VoucherBundleRegistration, Long> {

    boolean existsByVoucherBundleIdAndCustomerId(Long voucherBundleId, Long customerId);
}
