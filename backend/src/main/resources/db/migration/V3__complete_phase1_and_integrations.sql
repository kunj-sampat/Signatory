-- Signatory V3 Migration:
-- 1. Optimistic locking version column on contracts
-- 2. Full-text search vector on contract_versions.extracted_text
-- 3. Tamper-evident SHA-256 hash chain columns on audit_logs
-- 4. Password reset tokens
-- 5. Workspace team invitations
-- 6. Internal token-based e-signature requests

-- 1. Optimistic locking on contracts
ALTER TABLE contracts
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 2. Full-text search inside extracted document text
ALTER TABLE contract_versions
    ADD COLUMN IF NOT EXISTS search_vector TSVECTOR;

CREATE OR REPLACE FUNCTION fn_contract_versions_search_vector() RETURNS trigger AS $$
BEGIN
    NEW.search_vector :=
        setweight(to_tsvector('english', COALESCE(NEW.file_name, '')), 'B') ||
        setweight(to_tsvector('english', COALESCE(NEW.change_summary, '')), 'B') ||
        setweight(to_tsvector('english', COALESCE(NEW.extracted_text, '')), 'C');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_contract_versions_search_vector ON contract_versions;
CREATE TRIGGER trg_contract_versions_search_vector
    BEFORE INSERT OR UPDATE OF file_name, change_summary, extracted_text
    ON contract_versions
    FOR EACH ROW EXECUTE FUNCTION fn_contract_versions_search_vector();

UPDATE contract_versions
SET search_vector =
    setweight(to_tsvector('english', COALESCE(file_name, '')), 'B') ||
    setweight(to_tsvector('english', COALESCE(change_summary, '')), 'B') ||
    setweight(to_tsvector('english', COALESCE(extracted_text, '')), 'C')
WHERE search_vector IS NULL;

CREATE INDEX IF NOT EXISTS idx_cv_search_gin
    ON contract_versions USING GIN (search_vector);

-- 3. Tamper-evident hash chain on audit_logs
ALTER TABLE audit_logs
    ADD COLUMN IF NOT EXISTS prev_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS entry_hash VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_audit_company_seq
    ON audit_logs (company_id, created_at ASC, id ASC);

-- 4. Password reset tokens
CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_prt_user_id ON password_reset_tokens(user_id);
CREATE INDEX IF NOT EXISTS idx_prt_expires_at ON password_reset_tokens(expires_at);

-- 5. Workspace team invitations
CREATE TABLE IF NOT EXISTS workspace_invitations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    email VARCHAR(255) NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    job_title VARCHAR(120),
    role VARCHAR(30) NOT NULL CHECK (role IN ('ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE', 'VIEWER')),
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED')),
    invited_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_wi_company_status ON workspace_invitations(company_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_wi_email ON workspace_invitations(LOWER(email));

-- 6. Internal token-based e-signature requests
CREATE TABLE IF NOT EXISTS signature_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    version_id UUID REFERENCES contract_versions(id) ON DELETE SET NULL,
    signer_name VARCHAR(150) NOT NULL,
    signer_email VARCHAR(255) NOT NULL,
    signer_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    requested_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SIGNED', 'DECLINED', 'CANCELLED', 'EXPIRED')),
    signed_name VARCHAR(150),
    signature_note VARCHAR(500),
    signer_ip VARCHAR(64),
    signed_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_sig_company_status ON signature_requests(company_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_sig_contract ON signature_requests(company_id, contract_id, created_at DESC);
