-- Signatory V8 Migration:
-- 1. HTTP Idempotency Keys store
-- 2. Single-use Email OTP codes (REGISTER & LOGIN_2FA)
-- 3. Keyset Cursor Pagination composite B-Tree indexes on contracts & audit_logs
-- 4. PostgreSQL Row-Level Security (RLS) with non-bypass runtime role

-- 1. Idempotency Keys
CREATE TABLE IF NOT EXISTS idempotency_keys (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    idempotency_key VARCHAR(128) NOT NULL,
    method VARCHAR(10) NOT NULL,
    request_path VARCHAR(255) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    status_code INTEGER NOT NULL,
    response_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_idempotency_company_key UNIQUE (company_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_idempotency_created
    ON idempotency_keys(created_at);

-- 2. OTP Codes for Email Registration Verification & Login 2FA
CREATE TABLE IF NOT EXISTS otp_codes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID REFERENCES users(id) ON DELETE CASCADE,
    email VARCHAR(255) NOT NULL,
    otp_hash VARCHAR(64) NOT NULL,
    purpose VARCHAR(20) NOT NULL CHECK (purpose IN ('REGISTER', 'LOGIN_2FA')),
    expires_at TIMESTAMPTZ NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_otp_email_purpose_created
    ON otp_codes(LOWER(email), purpose, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_otp_expires
    ON otp_codes(expires_at);

-- 3. Keyset Cursor Pagination Composite B-Tree Indexes (avoiding deep OFFSET scans)
CREATE INDEX IF NOT EXISTS idx_contracts_cursor_updated
    ON contracts(company_id, updated_at DESC, id DESC)
    INCLUDE (contract_number, title, status, counterparty_id, owner_id, contract_type, contract_value, currency, effective_date, expiry_date, renewal_date)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_audit_cursor_created
    ON audit_logs(company_id, created_at DESC, id DESC);

-- 4. PostgreSQL Row-Level Security (RLS)
-- Create dedicated NOBYPASSRLS runtime role so even table owners (e.g. Neon neondb_owner) enforce policies when SET LOCAL ROLE is active.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'signatory_app') THEN
        CREATE ROLE signatory_app NOLOGIN NOBYPASSRLS NOSUPERUSER NOCREATEDB NOCREATEROLE;
    END IF;
    EXECUTE format('GRANT signatory_app TO %I', current_user);
END $$;

GRANT USAGE ON SCHEMA public TO signatory_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO signatory_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO signatory_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO signatory_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO signatory_app;

DO $$
DECLARE
    tbl TEXT;
    rls_tables TEXT[] := ARRAY[
        'contracts',
        'contract_versions',
        'counterparties',
        'contract_approvals',
        'approval_history',
        'obligations',
        'renewal_reminder_logs',
        'notifications',
        'audit_logs',
        'saved_views',
        'signature_requests',
        'contract_comments',
        'contract_templates',
        'clause_library',
        'idempotency_keys'
    ];
BEGIN
    FOREACH tbl IN ARRAY rls_tables LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation_policy ON %I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_isolation_policy ON %I FOR ALL ' ||
            'USING (NULLIF(current_setting(''app.rls_bypass'', true), '''') = ''on'' ' ||
            'OR company_id = NULLIF(current_setting(''app.current_company_id'', true), '''')::uuid) ' ||
            'WITH CHECK (NULLIF(current_setting(''app.rls_bypass'', true), '''') = ''on'' ' ||
            'OR company_id = NULLIF(current_setting(''app.current_company_id'', true), '''')::uuid)',
            tbl
        );
    END LOOP;
END $$;
