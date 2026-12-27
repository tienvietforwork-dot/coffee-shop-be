-- UC-135: retention policy and automatic anonymization of old, soft-deleted CRM profiles.
-- Policy is disabled by default. Existing soft-deleted rows without deleted_at are excluded
-- because their actual deletion date is unknown.
BEGIN;

ALTER TABLE customers ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN IF NOT EXISTS crm_anonymized_at TIMESTAMP;
CREATE INDEX IF NOT EXISTS idx_customers_retention_candidates
  ON customers(deleted_at,id) WHERE del_flag = TRUE AND crm_anonymized_at IS NULL;

CREATE TABLE IF NOT EXISTS crm_customer_retention_policy (
  id SMALLINT PRIMARY KEY CHECK (id = 1),
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  retention_days INT NOT NULL DEFAULT 365 CHECK (retention_days BETWEEN 30 AND 3650),
  updated_by VARCHAR(100) NOT NULL DEFAULT 'system',
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO crm_customer_retention_policy(id) VALUES (1) ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS crm_customer_anonymization_runs (
  id BIGSERIAL PRIMARY KEY,
  trigger_type VARCHAR(10) NOT NULL CHECK (trigger_type IN ('MANUAL','AUTO')),
  retention_days INT NOT NULL,
  anonymized_customers INT NOT NULL DEFAULT 0,
  anonymized_addresses INT NOT NULL DEFAULT 0,
  anonymized_accounts INT NOT NULL DEFAULT 0,
  executed_by VARCHAR(100) NOT NULL,
  executed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_anonymization_runs_executed
  ON crm_customer_anonymization_runs(executed_at DESC);

COMMIT;
