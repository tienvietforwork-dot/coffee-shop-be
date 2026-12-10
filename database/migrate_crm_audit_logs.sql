BEGIN;

CREATE TABLE IF NOT EXISTS crm_customer_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT REFERENCES customers(id),
    actor VARCHAR(100) NOT NULL,
    action VARCHAR(40) NOT NULL,
    source VARCHAR(80) NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_customer_audit_customer
    ON crm_customer_audit_logs(customer_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_crm_customer_audit_created
    ON crm_customer_audit_logs(created_at DESC);

COMMIT;
