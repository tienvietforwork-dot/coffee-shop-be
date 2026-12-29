package com.coffeeshop.promotions.repository;

import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    boolean existsByCode(String code);

    List<Campaign> findByStatusIn(List<PromotionStatus> active);
}
