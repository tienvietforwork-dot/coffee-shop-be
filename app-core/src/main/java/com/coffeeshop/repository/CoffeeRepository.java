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

    /**
     * Món đã nằm trong đơn, giỏ, gói giao định kỳ hoặc đợt giảm giá thì không được xóa mềm: các bản ghi đó
     * nạp lại Coffee, mà @SQLRestriction ẩn món đã xóa → lỗi "Unable to find Coffee". Tính cả bản ghi đã xóa mềm.
     */
    @Query(value = """
            select exists(select 1 from order_items where coffee_id = :id)
                or exists(select 1 from cart_items where coffee_id = :id)
                or exists(select 1 from delivery_subscription_items where coffee_id = :id)
                or exists(select 1 from promotion_items where coffee_id = :id)
            """, nativeQuery = true)
    boolean isReferenced(Long id);
}
