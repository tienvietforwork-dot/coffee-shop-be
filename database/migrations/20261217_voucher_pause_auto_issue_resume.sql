ALTER TABLE vouchers
    ADD COLUMN IF NOT EXISTS auto_issue_enabled_before_pause BOOLEAN;
