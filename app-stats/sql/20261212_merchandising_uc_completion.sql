-- Run once against the shared PostgreSQL database before deploying this change.
-- Existing records keep unlimited bundle sales and MANUAL recommendation behavior.
BEGIN;

ALTER TABLE product_bundles
    ADD COLUMN IF NOT EXISTS sales_limit INTEGER CHECK (sales_limit IS NULL OR sales_limit > 0);

ALTER TABLE materials
    ADD COLUMN IF NOT EXISTS unit_cost NUMERIC(12,2) CHECK (unit_cost IS NULL OR unit_cost >= 0);

ALTER TABLE product_placement_rules
    ADD COLUMN IF NOT EXISTS excluded BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS exclusion_reason VARCHAR(255);

ALTER TABLE recommendation_rules
    ADD COLUMN IF NOT EXISTS strategy VARCHAR(24) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN IF NOT EXISTS ab_test_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS variant_b_strategy VARCHAR(24) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN IF NOT EXISTS variant_b_coffee_id BIGINT REFERENCES coffees(id);

ALTER TABLE recommendation_events
    ADD COLUMN IF NOT EXISTS variant VARCHAR(1) NOT NULL DEFAULT 'A';

CREATE TABLE IF NOT EXISTS coffee_cost_snapshots (
    id BIGSERIAL PRIMARY KEY,
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    recipe_id BIGINT REFERENCES recipes(id),
    unit_cost NUMERIC(12,2) NOT NULL,
    price NUMERIC(12,2) NOT NULL,
    computed_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_coffee_cost_snapshots_coffee
    ON coffee_cost_snapshots (coffee_id, computed_at DESC);

CREATE TABLE IF NOT EXISTS product_placement_events (
    id BIGSERIAL PRIMARY KEY,
    placement_id BIGINT NOT NULL REFERENCES product_placement_rules(id),
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    impression_id UUID NOT NULL,
    event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('IMPRESSION','CLICK')),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_product_placement_event UNIQUE (placement_id, coffee_id, impression_id, event_type)
);
CREATE INDEX IF NOT EXISTS idx_product_placement_events_placement_time
    ON product_placement_events (placement_id, created_at);

CREATE TABLE IF NOT EXISTS product_placement_order_attributions (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    order_item_id BIGINT NOT NULL REFERENCES order_items(id),
    placement_id BIGINT NOT NULL REFERENCES product_placement_rules(id),
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    impression_id UUID NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_placement_attribution_item UNIQUE (order_item_id, placement_id)
);
CREATE INDEX IF NOT EXISTS idx_placement_attribution_order
    ON product_placement_order_attributions (placement_id, order_id);

-- Capture current ingredient cost for future sales after the operator has entered unit costs.
WITH current_costs AS (
    SELECT c.id AS coffee_id, r.id AS recipe_id,
           SUM(rm.quantity*m.unit_cost)::numeric(12,2) AS unit_cost, c.price
      FROM recipes r
      JOIN coffees c ON c.id=r.coffee_id AND c.del_flag=false
      JOIN recipe_materials rm ON rm.recipe_id=r.id AND rm.del_flag=false
      JOIN materials m ON m.id=rm.material_id AND m.del_flag=false
     WHERE r.is_active=true AND r.del_flag=false
     GROUP BY c.id,r.id,c.price
    HAVING COUNT(*) > 0 AND COUNT(*) = COUNT(m.unit_cost)
)
INSERT INTO coffee_cost_snapshots(coffee_id,recipe_id,unit_cost,price,computed_at)
SELECT cc.coffee_id,cc.recipe_id,cc.unit_cost,cc.price,now()
  FROM current_costs cc
 WHERE NOT EXISTS (
       SELECT 1 FROM coffee_cost_snapshots cs
        WHERE cs.coffee_id=cc.coffee_id AND cs.recipe_id=cc.recipe_id AND cs.unit_cost=cc.unit_cost
          AND cs.computed_at=(SELECT MAX(latest.computed_at) FROM coffee_cost_snapshots latest WHERE latest.coffee_id=cc.coffee_id)
 );

COMMIT;
