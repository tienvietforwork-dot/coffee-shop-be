BEGIN;

CREATE TABLE IF NOT EXISTS crm_referral_program (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    name VARCHAR(120) NOT NULL DEFAULT 'Giới thiệu bạn bè',
    active BOOLEAN NOT NULL DEFAULT FALSE,
    referrer_reward_points INT NOT NULL DEFAULT 0 CHECK (referrer_reward_points BETWEEN 0 AND 100000),
    referred_reward_points INT NOT NULL DEFAULT 0 CHECK (referred_reward_points BETWEEN 0 AND 100000),
    updated_by VARCHAR(100) NOT NULL DEFAULT 'system',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO crm_referral_program(id) VALUES (1) ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS crm_referral_codes (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL UNIQUE REFERENCES customers(id),
    code VARCHAR(24) NOT NULL UNIQUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS crm_referrals (
    id BIGSERIAL PRIMARY KEY,
    referral_code_id BIGINT NOT NULL REFERENCES crm_referral_codes(id),
    referrer_customer_id BIGINT NOT NULL REFERENCES customers(id),
    referred_customer_id BIGINT NOT NULL REFERENCES customers(id),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'REWARDED', 'REJECTED')),
    referrer_reward_points INT NOT NULL DEFAULT 0 CHECK (referrer_reward_points >= 0),
    referred_reward_points INT NOT NULL DEFAULT 0 CHECK (referred_reward_points >= 0),
    resolution_note VARCHAR(500),
    reviewed_by VARCHAR(100),
    reviewed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_crm_referrals_different_customers CHECK (referrer_customer_id <> referred_customer_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_crm_referrals_referred_active
    ON crm_referrals(referred_customer_id);
CREATE INDEX IF NOT EXISTS idx_crm_referrals_referrer_created
    ON crm_referrals(referrer_customer_id, created_at DESC);

CREATE TABLE IF NOT EXISTS crm_customer_data_rights_requests (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    request_type VARCHAR(20) NOT NULL CHECK (request_type IN ('ACCESS', 'CORRECT', 'DELETE')),
    details VARCHAR(2000),
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED', 'IN_REVIEW', 'COMPLETED', 'REJECTED')),
    resolution_note VARCHAR(2000),
    requested_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_by VARCHAR(100),
    reviewed_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_data_rights_customer
    ON crm_customer_data_rights_requests(customer_id, requested_at DESC);
CREATE INDEX IF NOT EXISTS idx_crm_data_rights_status
    ON crm_customer_data_rights_requests(status, requested_at DESC);

COMMIT;
