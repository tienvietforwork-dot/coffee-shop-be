-- Run once against the shared PostgreSQL database before deploying these changes.
-- Safe to re-run: new columns/indexes are guarded with IF NOT EXISTS and triggers are replaced.
BEGIN;

CREATE TABLE IF NOT EXISTS merchandising_change_history (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(24) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(48) NOT NULL,
    actor VARCHAR(100) NOT NULL,
    before_state JSONB,
    after_state JSONB,
    note VARCHAR(500),
    changed_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_merchandising_change_history_entity
    ON merchandising_change_history (entity_type, entity_id, changed_at DESC);

ALTER TABLE product_bundles
    ADD COLUMN IF NOT EXISTS status_reason VARCHAR(500);

CREATE TABLE IF NOT EXISTS recommendation_order_attributions (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    order_item_id BIGINT NOT NULL REFERENCES order_items(id),
    rule_id BIGINT NOT NULL,
    rule_name VARCHAR(150) NOT NULL,
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    impression_id UUID NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_recommendation_attribution_order_item_rule UNIQUE (order_item_id, rule_id)
);
CREATE INDEX IF NOT EXISTS idx_recommendation_attribution_rule_order
    ON recommendation_order_attributions (rule_id, order_id);
CREATE INDEX IF NOT EXISTS idx_recommendation_attribution_impression
    ON recommendation_order_attributions (rule_id, impression_id);

CREATE OR REPLACE FUNCTION pause_bundles_for_discontinued_coffee() RETURNS trigger AS $$
BEGIN
    IF NEW.status = 'DISCONTINUED' AND OLD.status IS DISTINCT FROM NEW.status THEN
        WITH affected AS (
            UPDATE product_bundles b
               SET status = 'PAUSED',
                   status_reason = 'Tự động tạm dừng: ' || NEW.name || ' đã ngừng kinh doanh',
                   updated_at = now(), updated_by = 'SYSTEM'
             WHERE b.status = 'ACTIVE' AND b.del_flag = false
               AND EXISTS (
                   SELECT 1 FROM product_bundle_items bi
                    WHERE bi.bundle_id = b.id AND bi.coffee_id = NEW.id AND bi.del_flag = false
               )
            RETURNING b.id, b.name, b.status_reason
        )
        INSERT INTO merchandising_change_history
            (entity_type, entity_id, action, actor, before_state, after_state, note, changed_at)
        SELECT 'BUNDLE', id, 'AUTO_PAUSE_COMPONENT_DISCONTINUED', 'SYSTEM',
               jsonb_build_object('status', 'ACTIVE'),
               jsonb_build_object('status', 'PAUSED', 'statusReason', status_reason),
               'Thành phần ' || NEW.name || ' đã ngừng kinh doanh', now()
          FROM affected;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_pause_bundles_for_discontinued_coffee ON coffees;
CREATE TRIGGER trg_pause_bundles_for_discontinued_coffee
AFTER UPDATE OF status ON coffees
FOR EACH ROW EXECUTE FUNCTION pause_bundles_for_discontinued_coffee();

-- Keep bundle history useful when a component's standalone price changes outside the bundle editor.
CREATE OR REPLACE FUNCTION record_bundle_coffee_price_change() RETURNS trigger AS $$
BEGIN
    IF NEW.price IS DISTINCT FROM OLD.price THEN
        INSERT INTO merchandising_change_history
            (entity_type, entity_id, action, actor, before_state, after_state, note, changed_at)
        SELECT 'BUNDLE', b.id, 'COMPONENT_COFFEE_PRICE_CHANGED', 'SYSTEM',
               jsonb_build_object(
                   'name', b.name,
                   'bundlePrice', b.bundle_price,
                   'items', (
                       SELECT COALESCE(jsonb_agg(jsonb_build_object(
                           'coffeeId', c.id, 'coffeeName', c.name,
                           'coffeePrice', CASE WHEN c.id = NEW.id THEN OLD.price ELSE c.price END,
                           'quantity', bi.quantity, 'displayOrder', bi.display_order
                       ) ORDER BY bi.display_order, bi.id), '[]'::jsonb)
                         FROM product_bundle_items bi
                         JOIN coffees c ON c.id = bi.coffee_id AND c.del_flag = false
                        WHERE bi.bundle_id = b.id AND bi.del_flag = false
                   )
               ),
               jsonb_build_object(
                   'name', b.name,
                   'bundlePrice', b.bundle_price,
                   'items', (
                       SELECT COALESCE(jsonb_agg(jsonb_build_object(
                           'coffeeId', c.id, 'coffeeName', c.name,
                           'coffeePrice', c.price,
                           'quantity', bi.quantity, 'displayOrder', bi.display_order
                       ) ORDER BY bi.display_order, bi.id), '[]'::jsonb)
                         FROM product_bundle_items bi
                         JOIN coffees c ON c.id = bi.coffee_id AND c.del_flag = false
                        WHERE bi.bundle_id = b.id AND bi.del_flag = false
                   )
               ),
               'Giá món ' || NEW.name || ' thay đổi từ ' || OLD.price::text || ' sang ' || NEW.price::text,
               now()
          FROM product_bundles b
         WHERE b.del_flag = false
           AND EXISTS (
               SELECT 1 FROM product_bundle_items bi
                WHERE bi.bundle_id = b.id AND bi.coffee_id = NEW.id AND bi.del_flag = false
           );
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_record_bundle_coffee_price_change ON coffees;
CREATE TRIGGER trg_record_bundle_coffee_price_change
AFTER UPDATE OF price ON coffees
FOR EACH ROW EXECUTE FUNCTION record_bundle_coffee_price_change();

-- Bring existing active bundles into the same safe state before the trigger is relied upon.
WITH discontinued AS (
    SELECT DISTINCT b.id, b.name, c.name AS coffee_name
      FROM product_bundles b
      JOIN product_bundle_items bi ON bi.bundle_id = b.id AND bi.del_flag = false
      JOIN coffees c ON c.id = bi.coffee_id AND c.del_flag = false
     WHERE b.status = 'ACTIVE' AND b.del_flag = false AND c.status = 'DISCONTINUED'
), affected AS (
    UPDATE product_bundles b
       SET status = 'PAUSED',
           status_reason = 'Tự động tạm dừng: ' || d.coffee_name || ' đã ngừng kinh doanh',
           updated_at = now(), updated_by = 'SYSTEM'
      FROM discontinued d
     WHERE b.id = d.id
    RETURNING b.id, b.status_reason
)
INSERT INTO merchandising_change_history
    (entity_type, entity_id, action, actor, before_state, after_state, note, changed_at)
SELECT 'BUNDLE', a.id, 'AUTO_PAUSE_COMPONENT_DISCONTINUED', 'SYSTEM',
       jsonb_build_object('status', 'ACTIVE'),
       jsonb_build_object('status', 'PAUSED', 'statusReason', a.status_reason),
       'Tự động tạm dừng do thành phần đã ngừng kinh doanh', now()
  FROM affected a;

COMMIT;
