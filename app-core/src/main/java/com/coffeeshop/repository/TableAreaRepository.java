package com.coffeeshop.repository;

import com.coffeeshop.entity.TableArea;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TableAreaRepository extends JpaRepository<TableArea, Long> {
    List<TableArea> findAllByOrderBySortOrderAscIdAsc();

    List<TableArea> findByFloorId(Long floorId);

    boolean existsByFloorIdAndNameIgnoreCase(Long floorId, String name);

    boolean existsByFloorIdAndNameIgnoreCaseAndIdNot(Long floorId, String name, Long id);
}
