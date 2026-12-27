package com.coffeeshop.stats.repository;

import com.coffeeshop.stats.entity.ProductBundleItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductBundleItemRepository extends JpaRepository<ProductBundleItem, Long> {

    @Query(value = "SELECT * FROM product_bundle_items WHERE bundle_id = :bundleId ORDER BY del_flag, id DESC", nativeQuery = true)
    List<ProductBundleItem> findAllIncludingDeleted(@Param("bundleId") Long bundleId);

    boolean existsByBundle_IdAndCoffee_Id(Long bundleId, Long coffeeId);

    boolean existsByBundle_IdAndCoffee_IdAndIdNot(Long bundleId, Long coffeeId, Long id);
}
