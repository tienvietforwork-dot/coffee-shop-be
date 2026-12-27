ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS code VARCHAR(50);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS discount_type VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS max_order_value NUMERIC(12,2);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS max_quantity INTEGER;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS customer_group_status VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS customer_group_id BIGINT;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS voucher_scope VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS coffee_scope_type VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS category_id BIGINT;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS coffee_id BIGINT;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS payment_scope_type VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS start_date TIMESTAMP;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS end_date TIMESTAMP;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_activation_status VARCHAR(20);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_issue_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_issue_enabled_before_pause BOOLEAN;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_issue_interval_hours NUMERIC(15,9);
ALTER TABLE vouchers ALTER COLUMN auto_issue_interval_hours TYPE NUMERIC(15,9)
    USING auto_issue_interval_hours::NUMERIC(15,9);
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_issue_next_at TIMESTAMP;
ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS auto_issue_last_customer_id BIGINT;

DO $$
DECLARE
    constraint_name TEXT;
BEGIN
    FOR constraint_name IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'vouchers'::regclass
          AND contype = 'c'
          AND (
              pg_get_constraintdef(oid) ILIKE '%quantity%'
              OR pg_get_constraintdef(oid) ILIKE '%status%'
          )
    LOOP
        EXECUTE format('ALTER TABLE vouchers DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END $$;

UPDATE vouchers
SET code = COALESCE(code, 'VC-' || id::text),
    discount_type = COALESCE(discount_type, 'FIXED_AMOUNT'),
    max_order_value = COALESCE(max_order_value, 0),
    max_quantity = COALESCE(max_quantity, quantity),
    customer_group_status = COALESCE(customer_group_status, 'ALL'),
    voucher_scope = COALESCE(voucher_scope, 'ALL'),
    start_date = COALESCE(start_date, created_at),
    end_date = COALESCE(end_date, created_at + interval '30 day'),
    auto_activation_status = COALESCE(auto_activation_status, 'DISABLED'),
    status = CASE
        WHEN status = 'ACTIVE' THEN 'ACTIVE'
        WHEN status = 'INACTIVE' THEN 'ENDED'
        ELSE 'DRAFT'
    END;

ALTER TABLE vouchers ALTER COLUMN code SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN discount_type SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN max_order_value SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN max_quantity SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN customer_group_status SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN voucher_scope SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN start_date SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN end_date SET NOT NULL;
ALTER TABLE vouchers ALTER COLUMN auto_activation_status SET NOT NULL;

ALTER TABLE vouchers
    ADD CONSTRAINT vouchers_quantity_check CHECK (quantity >= 0),
    ADD CONSTRAINT vouchers_max_quantity_check CHECK (max_quantity > 0),
    ADD CONSTRAINT vouchers_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ENDED'));

CREATE UNIQUE INDEX IF NOT EXISTS uq_vouchers_code ON vouchers (upper(code)) WHERE NOT del_flag;

ALTER TABLE voucher_details
    ADD COLUMN IF NOT EXISTS voucher_source_type VARCHAR(20) NOT NULL DEFAULT 'COMPENSATION';
ALTER TABLE voucher_details
    ADD COLUMN IF NOT EXISTS gifted_by BIGINT;
ALTER TABLE voucher_details
    ADD COLUMN IF NOT EXISTS voucher_template_id BIGINT;

ALTER TABLE voucher_details DROP CONSTRAINT IF EXISTS voucher_details_status_check;
ALTER TABLE voucher_details DROP CONSTRAINT IF EXISTS vouchers_status_check;
ALTER TABLE voucher_details
    ADD CONSTRAINT voucher_details_status_check
    CHECK (status IN ('UNISSUED', 'ISSUED', 'USED', 'EXPIRED', 'REVOKED', 'ENDED'));
