-- Run once against the PostgreSQL database before deploying the shared coffee/combo scheduler.
-- Existing coffee schedules stay linked through coffee_id.
BEGIN;

ALTER TABLE merchandising_schedules
    ALTER COLUMN coffee_id DROP NOT NULL;

ALTER TABLE merchandising_schedules
    ADD COLUMN product_bundle_id BIGINT;

ALTER TABLE merchandising_schedules
    ADD CONSTRAINT fk_merchandising_schedules_product_bundle
        FOREIGN KEY (product_bundle_id) REFERENCES product_bundles (id);

ALTER TABLE merchandising_schedules
    ADD CONSTRAINT chk_merchandising_schedules_one_target
        CHECK ((coffee_id IS NOT NULL) <> (product_bundle_id IS NOT NULL));

CREATE INDEX idx_merchandising_schedules_product_bundle
    ON merchandising_schedules (product_bundle_id);

COMMIT;
