-- SLA targets for open CRM feedback cases. Run once on the CRM database.
CREATE TABLE IF NOT EXISTS feedback_sla_settings (
    issue_type VARCHAR(20) PRIMARY KEY,
    max_resolution_hours INTEGER NOT NULL CHECK (max_resolution_hours BETWEEN 1 AND 720),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_feedback_sla_issue_type CHECK (issue_type IN ('DEFAULT', 'PRODUCT', 'SERVICE', 'DELIVERY', 'PAYMENT', 'OTHER'))
);

INSERT INTO feedback_sla_settings (issue_type, max_resolution_hours)
VALUES ('DEFAULT', 72)
ON CONFLICT (issue_type) DO NOTHING;
