-- Run once against the shared PostgreSQL database before deploying this change.
BEGIN;

ALTER TABLE product_placement_rules
    ADD COLUMN IF NOT EXISTS audience_segment VARCHAR(30) NOT NULL DEFAULT 'ALL',
    ADD COLUMN IF NOT EXISTS rotation_interval_minutes INTEGER CHECK (rotation_interval_minutes IS NULL OR rotation_interval_minutes BETWEEN 2 AND 10080),
    ADD COLUMN IF NOT EXISTS appearance_limit INTEGER CHECK (appearance_limit IS NULL OR appearance_limit BETWEEN 1 AND 100);

ALTER TABLE coffees
    ADD COLUMN IF NOT EXISTS visibility_reason VARCHAR(255),
    ADD COLUMN IF NOT EXISTS visible_at TIMESTAMP;

ALTER TABLE product_bundles
    ADD COLUMN IF NOT EXISTS per_customer_limit INTEGER CHECK (per_customer_limit IS NULL OR per_customer_limit > 0);

ALTER TABLE recommendation_rules
    ADD COLUMN IF NOT EXISTS max_impressions_per_visitor INTEGER NOT NULL DEFAULT 3 CHECK (max_impressions_per_visitor BETWEEN 1 AND 100),
    ADD COLUMN IF NOT EXISTS exposure_window_hours INTEGER NOT NULL DEFAULT 24 CHECK (exposure_window_hours BETWEEN 1 AND 720);

ALTER TABLE recommendation_events
    ADD COLUMN IF NOT EXISTS visitor_id VARCHAR(100);

ALTER TABLE recommendation_order_attributions
    ADD COLUMN IF NOT EXISTS visitor_id VARCHAR(100);

CREATE INDEX IF NOT EXISTS idx_recommendation_events_visitor_coffee
    ON recommendation_events (visitor_id, coffee_id, event_type, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_recommendation_orders_visitor
    ON recommendation_order_attributions (visitor_id, coffee_id, order_id);

CREATE TABLE IF NOT EXISTS recommendation_rule_excluded_coffees (
    rule_id BIGINT NOT NULL REFERENCES recommendation_rules(id) ON DELETE CASCADE,
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    PRIMARY KEY (rule_id, coffee_id)
);

COMMIT;
