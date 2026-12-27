package com.coffeeshop.stats.entity.repository;
import com.coffeeshop.stats.entity.RecommendationRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
public interface RecommendationRuleRepository extends JpaRepository<RecommendationRule,Long> {
    List<RecommendationRule> findAllByOrderByPriorityDescIdDesc();
    List<RecommendationRule> findByStatusOrderByPriorityDescIdDesc(String status);

    /** A manual rule for the same anchor → target pair already exists (selfId excluded when editing). */
    @Query("""
            select count(r) > 0 from RecommendationRule r
            where r.strategy = 'MANUAL' and r.anchorCoffee.id = :anchorId and r.targetCoffee.id = :targetId
              and (:selfId is null or r.id <> :selfId)
            """)
    boolean existsManualPair(@Param("anchorId") Long anchorId, @Param("targetId") Long targetId, @Param("selfId") Long selfId);
}
