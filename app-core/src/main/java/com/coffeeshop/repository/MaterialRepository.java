package com.coffeeshop.repository;

import com.coffeeshop.entity.Material;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MaterialRepository extends JpaRepository<Material, Long> {
    List<Material> findAllByOrderByNameAsc();

    boolean existsByNameIgnoreCase(String name);

    List<Material> findByUnitIgnoreCase(String unit);

    /** used by any recipe version (active or not) */
    @Query("select count(rm) > 0 from RecipeMaterial rm where rm.material.id = :materialId")
    boolean isUsedInRecipe(Long materialId);

    /**
     * Nguyên liệu đang được giữ chỗ: [materialId, tổng cần] của các đơn còn mở ({@code statuses}) chưa trừ kho,
     * theo công thức đang dùng × số ly. Bỏ qua đơn {@code excludeOrderId} (-1 = không bỏ đơn nào).
     */
    @Query("""
            select rm.material.id, sum(rm.quantity * oi.quantity)
            from OrderItem oi join oi.order o, RecipeMaterial rm join rm.recipe r
            where r.coffee = oi.coffee and r.active = true
              and o.stockDeducted = false and o.status in :statuses and o.id <> :excludeOrderId
            group by rm.material.id""")
    List<Object[]> reservedByOpenOrders(java.util.Collection<com.coffeeshop.entity.enums.OrderStatus> statuses, Long excludeOrderId);
}
