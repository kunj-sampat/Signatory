-- Signatory V4 Migration: Enterprise Hardening, Governance, Soft-Delete,
-- Optimistic Locking, Sessions, Comments/Mentions, Templates, Clauses,
-- Scoped API Keys, and Configurable Outbound Webhooks.

-- 1. Optimistic locking across all mutable entities
ALTER TABLE companies ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE counterparties ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE obligations ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE contract_approvals ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 2. Company workspace governance: retention window & feature flags
ALTER TABLE companies
    ADD COLUMN IF NOT EXISTS retention_days INTEGER NOT NULL DEFAULT 2555 CHECK (retention_days BETWEEN 30 AND 3650),
    ADD COLUMN IF NOT EXISTS feature_flags JSONB NOT NULL DEFAULT '{"aiAssistant":false,"webhooks":true,"templates":true,"bulkImport":true}'::jsonb;

-- 3. Session / device metadata & refresh token family tracking (reuse detection)
ALTER TABLE refresh_tokens
    ADD COLUMN IF NOT EXISTS token_family UUID NOT NULL DEFAULT gen_random_uuid(),
    ADD COLUMN IF NOT EXISTS device_label VARCHAR(120),
    ADD COLUMN IF NOT EXISTS ip_address VARCHAR(64),
    ADD COLUMN IF NOT EXISTS user_agent VARCHAR(255),
    ADD COLUMN IF NOT EXISTS last_used_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS revoked_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_refresh_family ON refresh_tokens(token_family, revoked);
CREATE INDEX IF NOT EXISTS idx_refresh_user_session ON refresh_tokens(company_id, user_id, revoked, expires_at DESC);

-- 4. Contracts: tags, risk metadata, soft delete & partial unique number index
ALTER TABLE contracts
    ADD COLUMN IF NOT EXISTS tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS risk_score SMALLINT CHECK (risk_score IS NULL OR risk_score BETWEEN 0 AND 100),
    ADD COLUMN IF NOT EXISTS risk_level VARCHAR(20) CHECK (risk_level IS NULL OR risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS deleted_by UUID REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE contracts DROP CONSTRAINT IF EXISTS uq_contract_company_number;
CREATE UNIQUE INDEX IF NOT EXISTS uq_contract_company_number_active
    ON contracts (company_id, LOWER(contract_number))
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_contracts_company_not_deleted
    ON contracts (company_id, status, updated_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_contracts_tags_gin
    ON contracts USING GIN (tags);

-- 5. Approval delegation support
ALTER TABLE contract_approvals
    ADD COLUMN IF NOT EXISTS delegated_from UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS delegated_reason VARCHAR(500);

ALTER TABLE approval_history DROP CONSTRAINT IF EXISTS approval_history_action_check;
ALTER TABLE approval_history
    ADD CONSTRAINT approval_history_action_check
    CHECK (action IN ('ASSIGNED', 'APPROVED', 'REJECTED', 'COMMENTED', 'CANCELLED', 'DELEGATED'));

-- 6. Threaded comments & @mentions on contracts
CREATE TABLE IF NOT EXISTS contract_comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    author_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    parent_id UUID REFERENCES contract_comments(id) ON DELETE SET NULL,
    body TEXT NOT NULL,
    mentioned_user_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_comments_contract_created
    ON contract_comments (company_id, contract_id, created_at ASC)
    WHERE deleted_at IS NULL;

-- 7. Contract templates library
CREATE TABLE IF NOT EXISTS contract_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    name VARCHAR(160) NOT NULL,
    contract_type VARCHAR(50) NOT NULL CHECK (
        contract_type IN ('MSA', 'NDA', 'SLA', 'SOW', 'VENDOR_AGREEMENT', 'EMPLOYMENT', 'LEASE', 'PARTNERSHIP', 'OTHER')
    ),
    description VARCHAR(500),
    default_notice_days INTEGER NOT NULL DEFAULT 30 CHECK (default_notice_days BETWEEN 0 AND 365),
    body_template TEXT NOT NULL,
    variables JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_template_company_name_active
    ON contract_templates (company_id, LOWER(name))
    WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_templates_company
    ON contract_templates (company_id, is_active, updated_at DESC);

-- 8. Standardized clause library
CREATE TABLE IF NOT EXISTS clause_library (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    title VARCHAR(180) NOT NULL,
    category VARCHAR(80) NOT NULL,
    risk_level VARCHAR(20) NOT NULL DEFAULT 'LOW' CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    standard_text TEXT NOT NULL,
    fallback_text TEXT,
    guidance VARCHAR(600),
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_clauses_company_cat
    ON clause_library (company_id, category, updated_at DESC);

-- 9. Scoped & hashed Workspace API Keys
CREATE TABLE IF NOT EXISTS workspace_api_keys (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    key_prefix VARCHAR(24) NOT NULL,
    key_hash VARCHAR(64) NOT NULL UNIQUE,
    scopes JSONB NOT NULL DEFAULT '["READ"]'::jsonb,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_api_keys_company
    ON workspace_api_keys (company_id, created_at DESC);

-- 10. Configurable Outbound Webhook Endpoints & Delivery Audit Logs
CREATE TABLE IF NOT EXISTS webhook_endpoints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    target_url VARCHAR(500) NOT NULL,
    signing_secret_enc VARCHAR(512) NOT NULL,
    subscribed_events JSONB NOT NULL DEFAULT '["contract.created","contract.approved","contract.signed","contract.expiring"]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_webhooks_company_active
    ON webhook_endpoints (company_id, is_active);

CREATE TABLE IF NOT EXISTS webhook_deliveries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    endpoint_id UUID NOT NULL REFERENCES webhook_endpoints(id) ON DELETE CASCADE,
    event_type VARCHAR(80) NOT NULL,
    payload JSONB NOT NULL,
    http_status INTEGER,
    success BOOLEAN NOT NULL DEFAULT FALSE,
    response_excerpt VARCHAR(500),
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_webhook_deliveries_company
    ON webhook_deliveries (company_id, attempted_at DESC);
