-- Signatory V6 Migration:
-- 1. Approval SLA tracking + escalation provenance
-- 2. Obligation completion evidence attachment metadata
-- 3. E-Signature reminder tracking + completion certificate verification digest

ALTER TABLE contract_approvals
    ADD COLUMN IF NOT EXISTS sla_hours INTEGER NOT NULL DEFAULT 72 CHECK (sla_hours > 0 AND sla_hours <= 2160),
    ADD COLUMN IF NOT EXISTS escalated_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS escalated_to UUID REFERENCES users(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_ca_sla_sweep
    ON contract_approvals(company_id, status, escalated_at, due_date);

ALTER TABLE obligations
    ADD COLUMN IF NOT EXISTS evidence_file_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS evidence_file_path VARCHAR(500),
    ADD COLUMN IF NOT EXISTS evidence_mime_type VARCHAR(120),
    ADD COLUMN IF NOT EXISTS evidence_file_size_bytes BIGINT CHECK (evidence_file_size_bytes IS NULL OR evidence_file_size_bytes >= 0),
    ADD COLUMN IF NOT EXISTS evidence_sha256 VARCHAR(64),
    ADD COLUMN IF NOT EXISTS evidence_uploaded_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS evidence_uploaded_at TIMESTAMPTZ;

ALTER TABLE signature_requests
    ADD COLUMN IF NOT EXISTS reminder_sent_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reminder_count INTEGER NOT NULL DEFAULT 0 CHECK (reminder_count >= 0),
    ADD COLUMN IF NOT EXISTS signed_user_agent VARCHAR(300),
    ADD COLUMN IF NOT EXISTS document_sha256 VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_sig_company_status_exp
    ON signature_requests(company_id, status, expires_at);
