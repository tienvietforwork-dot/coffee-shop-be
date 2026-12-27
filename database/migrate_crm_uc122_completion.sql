-- UC-122: structured customer requests, wait-for-account status and read receipts.
-- Existing request rows remain valid; the new fields are nullable/defaulted for compatibility.
BEGIN;

ALTER TABLE crm_customer_data_rights_requests
  ADD COLUMN IF NOT EXISTS scope_codes VARCHAR(300),
  ADD COLUMN IF NOT EXISTS request_field VARCHAR(40),
  ADD COLUMN IF NOT EXISTS current_value TEXT,
  ADD COLUMN IF NOT EXISTS requested_value TEXT,
  ADD COLUMN IF NOT EXISTS delete_confirmed BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS crm_customer_data_rights_messages (
  id BIGSERIAL PRIMARY KEY,
  request_id BIGINT NOT NULL REFERENCES crm_customer_data_rights_requests(id) ON DELETE CASCADE,
  sender_type VARCHAR(10) NOT NULL CHECK (sender_type IN ('CUSTOMER','STAFF')),
  sender_name VARCHAR(100) NOT NULL,
  message VARCHAR(2000) NOT NULL,
  sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  read_at TIMESTAMP
);

ALTER TABLE crm_customer_data_rights_requests
  DROP CONSTRAINT IF EXISTS crm_customer_data_rights_requests_status_check;
ALTER TABLE crm_customer_data_rights_requests
  ADD CONSTRAINT crm_customer_data_rights_requests_status_check
  CHECK (status IN ('SUBMITTED','IN_REVIEW','NEED_INFO','WAITING_ACCOUNT_CLOSURE','COMPLETED','PARTIALLY_REJECTED','REJECTED'));

ALTER TABLE crm_customer_data_rights_messages
  ADD COLUMN IF NOT EXISTS read_at TIMESTAMP;

COMMIT;
