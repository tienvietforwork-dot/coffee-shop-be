package com.coffeeshop.repository;

import com.coffeeshop.entity.TableFloor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TableFloorRepository extends JpaRepository<TableFloor, Long> {
    List<TableFloor> findAllByOrderBySortOrderAscIdAsc();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
