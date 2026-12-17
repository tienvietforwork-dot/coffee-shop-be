package com.coffeeshop.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Stores cost history only when every ingredient in the active recipe has a known unit cost.
 * computed_at is written in UTC, like orders.ordered_at (hibernate.jdbc.time_zone=UTC), because the combo
 * profit report picks the snapshot with computed_at <= ordered_at; a local-time now() skewed it by the zone offset.
 * Bảng coffee_cost_snapshots do app-stats tạo (sql/20261212_merchandising_uc_completion.sql): chưa có bảng thì bỏ qua.
 */
@Service
@RequiredArgsConstructor
public class CoffeeCostSnapshotService {
    private final JdbcTemplate jdbc;
    private volatile Boolean tableExists;

    private boolean ready() {
        if (tableExists == null) {
            Integer n = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE LOWER(table_name) = 'coffee_cost_snapshots'", Integer.class);
            tableExists = n != null && n > 0;
        }
        return tableExists;
    }

    public void captureCoffee(Long coffeeId) {
        if (coffeeId == null || !ready()) return;
        jdbc.update(snapshotSql(" AND cc.coffee_id = ?"), coffeeId);
    }

    public void captureAllActiveRecipes() {
        if (!ready()) return;
        jdbc.update(snapshotSql(""));
    }

    private String snapshotSql(String filter) {
        return """
                WITH current_costs AS (
                    SELECT c.id AS coffee_id, r.id AS recipe_id,
                           SUM(rm.quantity * m.unit_cost)::numeric(12,2) AS unit_cost, c.price
                      FROM recipes r
                      JOIN coffees c ON c.id=r.coffee_id AND c.del_flag=false
                      JOIN recipe_materials rm ON rm.recipe_id=r.id AND rm.del_flag=false
                      JOIN materials m ON m.id=rm.material_id AND m.del_flag=false
                     WHERE r.is_active=true AND r.del_flag=false
                     GROUP BY c.id,r.id,c.price
                    HAVING COUNT(*) > 0 AND COUNT(*) = COUNT(m.unit_cost)
                )
                INSERT INTO coffee_cost_snapshots(coffee_id,recipe_id,unit_cost,price,computed_at)
                SELECT cc.coffee_id,cc.recipe_id,cc.unit_cost,cc.price,(now() AT TIME ZONE 'UTC')
                  FROM current_costs cc
                 WHERE NOT EXISTS (
                       SELECT 1 FROM coffee_cost_snapshots cs
                        WHERE cs.coffee_id=cc.coffee_id AND cs.recipe_id=cc.recipe_id AND cs.unit_cost=cc.unit_cost
                          AND cs.computed_at=(SELECT MAX(latest.computed_at) FROM coffee_cost_snapshots latest WHERE latest.coffee_id=cc.coffee_id)
                 )
                """ + filter;
    }
}
