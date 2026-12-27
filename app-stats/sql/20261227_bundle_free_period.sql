-- Run once on the shared PostgreSQL database before deploying app-stats and app-core.
BEGIN;
ALTER TABLE product_bundles
    ADD COLUMN IF NOT EXISTS free_starts_at TIMESTAMP WITHOUT TIME ZONE,
    ADD COLUMN IF NOT EXISTS free_ends_at TIMESTAMP WITHOUT TIME ZONE;
COMMIT;
