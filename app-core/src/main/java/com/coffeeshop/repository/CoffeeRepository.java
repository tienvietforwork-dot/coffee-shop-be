package com.coffeeshop.repository;

import com.coffeeshop.entity.Coffee;
import com.coffeeshop.entity.enums.CoffeeStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface CoffeeRepository extends JpaRepository<Coffee, Long> {
    @EntityGraph(attributePaths = "category")
    boolean existsByImageIdAndIdNot(Long imageId, Long id);

    List<Coffee> findAllByOrderByNameAsc();

    @EntityGraph(attributePaths = "category")
    List<Coffee> findByStatusInOrderByNameAsc(Collection<CoffeeStatus> statuses);

    boolean existsByCategoryId(Long categoryId);

    /** [categoryId, status, count] cho màn danh mục */
    @Query("select c.category.id, c.status, count(c) from Coffee c group by c.category.id, c.status")
    List<Object[]> countByCategoryAndStatus();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByCodeIgnoreCase(String code);
}
