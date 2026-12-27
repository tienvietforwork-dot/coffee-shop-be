-- CRM campaign scheduling, delivery tracking, A/B reporting and consent history.
BEGIN;

CREATE TABLE IF NOT EXISTS crm_campaigns (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(160) NOT NULL,
  campaign_type VARCHAR(20) NOT NULL CHECK (campaign_type IN ('CAMPAIGN','JOURNEY')),
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','SCHEDULED','ACTIVE','COMPLETED','PAUSED')),
  group_id BIGINT REFERENCES customer_groups(id),
  channel VARCHAR(20) NOT NULL DEFAULT 'EMAIL' CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP')),
  subject VARCHAR(200) NOT NULL,
  content TEXT NOT NULL,
  variant_a_content TEXT,
  variant_b_content TEXT,
  ab_test BOOLEAN NOT NULL DEFAULT FALSE,
  budget NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (budget >= 0),
  scheduled_at TIMESTAMP,
  launched_at TIMESTAMP,
  created_by VARCHAR(100) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE crm_campaigns ADD COLUMN IF NOT EXISTS channel VARCHAR(20) NOT NULL DEFAULT 'EMAIL';
ALTER TABLE crm_campaigns ADD COLUMN IF NOT EXISTS offer_text VARCHAR(300);

CREATE TABLE IF NOT EXISTS crm_campaign_send_settings (
  id SMALLINT PRIMARY KEY CHECK (id=1),
  max_sends INT NOT NULL DEFAULT 3 CHECK (max_sends BETWEEN 1 AND 50),
  window_days INT NOT NULL DEFAULT 7 CHECK (window_days BETWEEN 1 AND 365),
  updated_by VARCHAR(100) NOT NULL DEFAULT 'system',
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO crm_campaign_send_settings(id) VALUES (1) ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS crm_campaign_suppressions (
  id BIGSERIAL PRIMARY KEY,
  customer_id BIGINT NOT NULL REFERENCES customers(id),
  channel VARCHAR(20) NOT NULL CHECK (channel IN ('ALL','EMAIL','SMS','ZALO','IN_APP')),
  reason VARCHAR(500),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by VARCHAR(100) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  removed_by VARCHAR(100),
  removed_at TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_crm_campaign_suppression_active
  ON crm_campaign_suppressions(customer_id,channel) WHERE active;

CREATE TABLE IF NOT EXISTS crm_message_templates (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(160) NOT NULL,
  channel VARCHAR(20) NOT NULL CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP')),
  subject VARCHAR(200),
  content TEXT NOT NULL,
  description VARCHAR(500),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by VARCHAR(100) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_by VARCHAR(100),
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
-- Upgrade installations where this table was created by an earlier CRM script.
ALTER TABLE crm_message_templates ADD COLUMN IF NOT EXISTS description VARCHAR(500);
ALTER TABLE crm_message_templates ADD COLUMN IF NOT EXISTS active BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE crm_message_templates ADD COLUMN IF NOT EXISTS updated_by VARCHAR(100);
ALTER TABLE crm_message_templates ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE TABLE IF NOT EXISTS crm_campaign_deliveries (
  id BIGSERIAL PRIMARY KEY,
  campaign_id BIGINT NOT NULL REFERENCES crm_campaigns(id),
  customer_id BIGINT NOT NULL REFERENCES customers(id),
  variant VARCHAR(1) NOT NULL DEFAULT 'A' CHECK (variant IN ('A','B')),
  status VARCHAR(20) NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','SENT','FAILED')),
  attempts INT NOT NULL DEFAULT 0,
  last_error VARCHAR(1000),
  queued_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  sent_at TIMESTAMP,
  UNIQUE (campaign_id, customer_id)
);
CREATE INDEX IF NOT EXISTS idx_crm_campaign_deliveries_campaign ON crm_campaign_deliveries(campaign_id,status);

CREATE TABLE IF NOT EXISTS crm_campaign_events (
  id BIGSERIAL PRIMARY KEY,
  delivery_id BIGINT NOT NULL REFERENCES crm_campaign_deliveries(id),
  event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('OPEN','CLICK','CONVERSION')),
  revenue NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (revenue >= 0),
  occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_campaign_events_delivery ON crm_campaign_events(delivery_id,event_type);

CREATE TABLE IF NOT EXISTS customer_notification_preferences (
  customer_id BIGINT NOT NULL REFERENCES customers(id),
  channel VARCHAR(20) NOT NULL CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP')),
  consent BOOLEAN NOT NULL DEFAULT FALSE,
  policy_version VARCHAR(40) NOT NULL DEFAULT '1',
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (customer_id,channel)
);

CREATE TABLE IF NOT EXISTS customer_notification_consent_history (
  id BIGSERIAL PRIMARY KEY,
  customer_id BIGINT NOT NULL REFERENCES customers(id),
  channel VARCHAR(20) NOT NULL CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP')),
  consent BOOLEAN NOT NULL,
  source VARCHAR(80) NOT NULL,
  policy_version VARCHAR(40) NOT NULL,
  changed_by VARCHAR(100) NOT NULL,
  changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE customer_notification_consent_history
  ADD COLUMN IF NOT EXISTS changed_by VARCHAR(100) NOT NULL DEFAULT 'system';
CREATE INDEX IF NOT EXISTS idx_crm_consent_history_customer ON customer_notification_consent_history(customer_id,changed_at DESC);

-- Older databases may have created these channel checks before IN_APP was added.
ALTER TABLE customer_notification_preferences
  DROP CONSTRAINT IF EXISTS customer_notification_preferences_channel_check;
ALTER TABLE customer_notification_preferences
  ADD CONSTRAINT customer_notification_preferences_channel_check
  CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP'));
ALTER TABLE customer_notification_consent_history
  DROP CONSTRAINT IF EXISTS customer_notification_consent_history_channel_check;
ALTER TABLE customer_notification_consent_history
  ADD CONSTRAINT customer_notification_consent_history_channel_check
  CHECK (channel IN ('EMAIL','SMS','ZALO','IN_APP'));
-- Older schemas used the required `actor` column; current app-crm writes
-- the actor identity to `changed_by`, so keep that legacy column nullable.
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name = 'customer_notification_consent_history'
      AND column_name = 'actor'
  ) THEN
    ALTER TABLE public.customer_notification_consent_history
      ALTER COLUMN actor DROP NOT NULL;
  END IF;
END $$;

COMMIT;
