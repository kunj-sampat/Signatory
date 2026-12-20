-- Signatory V5 Migration:
-- 1. Contract Templates defaults & source contract reference
-- 2. Clause Library usage counter & approval provenance
-- 3. Renewal & Expiry Alert escalations, channels, acknowledge, and snooze history

ALTER TABLE contract_templates
    ADD COLUMN IF NOT EXISTS default_value NUMERIC(15, 2) NOT NULL DEFAULT 0.00 CHECK (default_value >= 0),
    ADD COLUMN IF NOT EXISTS default_currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    ADD COLUMN IF NOT EXISTS source_contract_id UUID REFERENCES contracts(id) ON DELETE SET NULL;

ALTER TABLE clause_library
    ADD COLUMN IF NOT EXISTS usage_count INTEGER NOT NULL DEFAULT 0 CHECK (usage_count >= 0),
    ADD COLUMN IF NOT EXISTS approved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMPTZ;

ALTER TABLE renewal_reminder_logs
    ADD COLUMN IF NOT EXISTS escalation_level SMALLINT NOT NULL DEFAULT 0 CHECK (escalation_level BETWEEN 0 AND 3),
    ADD COLUMN IF NOT EXISTS channel VARCHAR(30) NOT NULL DEFAULT 'BOTH' CHECK (channel IN ('IN_APP', 'EMAIL', 'BOTH')),
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'SENT' CHECK (status IN ('SENT', 'ACKNOWLEDGED', 'SNOOZED')),
    ADD COLUMN IF NOT EXISTS acknowledged_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS acknowledged_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS snoozed_until DATE,
    ADD COLUMN IF NOT EXISTS ack_note VARCHAR(500);

CREATE INDEX IF NOT EXISTS idx_rrl_contract_sent ON renewal_reminder_logs(company_id, contract_id, sent_at DESC);
CREATE INDEX IF NOT EXISTS idx_rrl_company_status ON renewal_reminder_logs(company_id, status, snoozed_until);
