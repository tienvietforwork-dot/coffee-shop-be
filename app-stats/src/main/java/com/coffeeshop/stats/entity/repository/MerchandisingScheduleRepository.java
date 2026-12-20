package com.coffeeshop.stats.entity.repository;
import com.coffeeshop.stats.entity.MerchandisingSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface MerchandisingScheduleRepository extends JpaRepository<MerchandisingSchedule,Long> {
    List<MerchandisingSchedule> findAllByOrderByPriorityDescIdDesc();
    boolean existsByProductBundle_Id(Long bundleId);
    boolean existsByProductBundle_IdAndStatus(Long bundleId, String status);
    List<MerchandisingSchedule> findAllByProductBundle_Id(Long bundleId);
}
