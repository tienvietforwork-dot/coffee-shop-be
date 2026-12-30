package com.coffeeshop.promotions.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    boolean existsByCode(String code);

    /** Tính cả chiến dịch đã xóa mềm: UNIQUE(code) trong CSDL vẫn giữ mã của chúng. */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM campaigns WHERE code = :code)", nativeQuery = true)
    boolean isCodeTaken(@Param("code") String code);

    List<Campaign> findByStatusIn(List<PromotionStatus> active);
}
