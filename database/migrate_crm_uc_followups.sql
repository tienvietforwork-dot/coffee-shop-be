-- UC-122/135 follow-ups: customer/staff conversation, additional review outcomes,
-- and immediate anonymization initiated by an approved CRM deletion request.
BEGIN;

ALTER TABLE crm_customer_data_rights_requests
  DROP CONSTRAINT IF EXISTS crm_customer_data_rights_requests_status_check;
ALTER TABLE crm_customer_data_rights_requests
  ADD CONSTRAINT crm_customer_data_rights_requests_status_check
  CHECK (status IN ('SUBMITTED','IN_REVIEW','NEED_INFO','WAITING_ACCOUNT_CLOSURE','COMPLETED','PARTIALLY_REJECTED','REJECTED'));

CREATE TABLE IF NOT EXISTS crm_customer_data_rights_messages (
  id BIGSERIAL PRIMARY KEY,
  request_id BIGINT NOT NULL REFERENCES crm_customer_data_rights_requests(id) ON DELETE CASCADE,
  sender_type VARCHAR(10) NOT NULL CHECK (sender_type IN ('CUSTOMER','STAFF')),
  sender_name VARCHAR(100) NOT NULL,
  message VARCHAR(2000) NOT NULL,
  sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_data_rights_messages_request
  ON crm_customer_data_rights_messages(request_id,sent_at,id);

ALTER TABLE crm_customer_anonymization_runs ALTER COLUMN trigger_type TYPE VARCHAR(20);
ALTER TABLE crm_customer_anonymization_runs
  DROP CONSTRAINT IF EXISTS crm_customer_anonymization_runs_trigger_type_check;
ALTER TABLE crm_customer_anonymization_runs
  ADD CONSTRAINT crm_customer_anonymization_runs_trigger_type_check
  CHECK (trigger_type IN ('MANUAL','AUTO','RIGHTS'));

COMMIT;
