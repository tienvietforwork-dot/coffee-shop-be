-- Run once on the shared PostgreSQL database before deploying app-stats.
BEGIN;
CREATE TABLE IF NOT EXISTS recommendation_rule_targets (
    rule_id BIGINT NOT NULL REFERENCES recommendation_rules(id) ON DELETE CASCADE,
    coffee_id BIGINT NOT NULL REFERENCES coffees(id),
    PRIMARY KEY (rule_id, coffee_id)
);
COMMIT;
