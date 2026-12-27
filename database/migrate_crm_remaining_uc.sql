-- CRM remaining features: data rights, journey steps, provider delivery and UC-131 order attribution.
-- Apply once with DBeaver's script execution (Alt+X) after deploying the matching app-crm version.
BEGIN;

CREATE TABLE IF NOT EXISTS crm_customer_data_rights_requests (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    request_type VARCHAR(20) NOT NULL CHECK (request_type IN ('ACCESS','CORRECT','DELETE')),
    details VARCHAR(2000),
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED','IN_REVIEW','COMPLETED','REJECTED')),
    resolution_note VARCHAR(2000),
    requested_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_by VARCHAR(100),
    reviewed_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_data_rights_customer ON crm_customer_data_rights_requests(customer_id,requested_at DESC);
CREATE INDEX IF NOT EXISTS idx_crm_data_rights_status ON crm_customer_data_rights_requests(status,requested_at DESC);

ALTER TABLE crm_campaigns ADD COLUMN IF NOT EXISTS zalo_template_id VARCHAR(80);
ALTER TABLE crm_campaigns ADD COLUMN IF NOT EXISTS zalo_param_order VARCHAR(200);
CREATE TABLE IF NOT EXISTS crm_campaign_journey_steps (
    id BIGSERIAL PRIMARY KEY,
    campaign_id BIGINT NOT NULL REFERENCES crm_campaigns(id) ON DELETE CASCADE,
    step_no SMALLINT NOT NULL CHECK (step_no BETWEEN 2 AND 6),
    delay_hours INT NOT NULL CHECK (delay_hours BETWEEN 1 AND 8760),
    subject VARCHAR(200),
    content TEXT NOT NULL,
    UNIQUE (campaign_id,step_no)
);

ALTER TABLE crm_campaign_deliveries ADD COLUMN IF NOT EXISTS step_no SMALLINT NOT NULL DEFAULT 1;
ALTER TABLE crm_campaign_deliveries ADD COLUMN IF NOT EXISTS available_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE crm_campaign_deliveries ADD COLUMN IF NOT EXISTS provider_ref VARCHAR(200);
ALTER TABLE crm_campaign_deliveries ADD COLUMN IF NOT EXISTS provider_status VARCHAR(30);
ALTER TABLE crm_campaign_deliveries DROP CONSTRAINT IF EXISTS crm_campaign_deliveries_campaign_id_customer_id_key;
ALTER TABLE crm_campaign_deliveries DROP CONSTRAINT IF EXISTS crm_campaign_deliveries_status_check;
ALTER TABLE crm_campaign_deliveries DROP CONSTRAINT IF EXISTS ck_crm_campaign_delivery_status;
ALTER TABLE crm_campaign_deliveries ADD CONSTRAINT ck_crm_campaign_delivery_status
    CHECK (status IN ('QUEUED','SENDING','SENT','FAILED'));
CREATE UNIQUE INDEX IF NOT EXISTS uq_crm_campaign_delivery_step ON crm_campaign_deliveries(campaign_id,customer_id,step_no);
CREATE INDEX IF NOT EXISTS idx_crm_campaign_delivery_due ON crm_campaign_deliveries(available_at,id)
    WHERE status='QUEUED';

ALTER TABLE crm_campaign_events ADD COLUMN IF NOT EXISTS order_id BIGINT REFERENCES orders(id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_crm_campaign_order_conversion
    ON crm_campaign_events(order_id) WHERE event_type='CONVERSION' AND order_id IS NOT NULL;

COMMIT;
