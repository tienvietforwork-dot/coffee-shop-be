ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_enabled BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_enabled_before_pause BOOLEAN;

ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_interval_hours NUMERIC(15,9);

ALTER TABLE vouchers
    ALTER COLUMN auto_issue_interval_hours TYPE NUMERIC(15,9)
    USING auto_issue_interval_hours::NUMERIC(15,9);

ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_next_at TIMESTAMP;

ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_last_customer_id BIGINT;
