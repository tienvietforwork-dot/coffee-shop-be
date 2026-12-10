package com.coffeeshop.repository;

import com.coffeeshop.entity.Unit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UnitRepository extends JpaRepository<Unit, Long> {
    List<Unit> findAllByOrderByNameAsc();

    Optional<Unit> findByNameIgnoreCase(String name);
}
