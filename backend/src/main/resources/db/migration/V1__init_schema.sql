-- Signatory Phase 1 Relational Schema (PostgreSQL 17)
-- Strict tenant isolation via company_id, composite & partial indexes, and full-text search

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- 1. Companies (Workspaces)
CREATE TABLE companies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(150) NOT NULL,
    slug VARCHAR(120) NOT NULL UNIQUE,
    industry VARCHAR(100),
    default_currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    fiscal_year_start_month SMALLINT NOT NULL DEFAULT 1 CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    default_notice_days INTEGER NOT NULL DEFAULT 30 CHECK (default_notice_days BETWEEN 0 AND 365),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Users & Roles
CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    job_title VARCHAR(120),
    role VARCHAR(30) NOT NULL CHECK (role IN ('ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE', 'VIEWER')),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING_VERIFICATION'
        CHECK (status IN ('PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED')),
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    email_verified_at TIMESTAMPTZ,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_users_company_role ON users(company_id, role, status);
CREATE INDEX idx_users_company_name ON users(company_id, full_name);

-- 3. Email Verification Tokens (hashed)
CREATE TABLE email_verification_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_evt_user_id ON email_verification_tokens(user_id);

-- 4. Refresh Tokens (hashed, revocable)
CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_refresh_user_active ON refresh_tokens(user_id, revoked, expires_at);

-- 5. Counterparties (Clients, Suppliers, Vendors, Partners)
CREATE TABLE counterparties (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    name VARCHAR(200) NOT NULL,
    type VARCHAR(30) NOT NULL CHECK (type IN ('CLIENT', 'SUPPLIER', 'VENDOR', 'PARTNER')),
    registration_number VARCHAR(100),
    tax_id VARCHAR(100),
    primary_contact_name VARCHAR(150),
    primary_contact_email VARCHAR(255),
    primary_contact_phone VARCHAR(50),
    address TEXT,
    country VARCHAR(100),
    website VARCHAR(255),
    risk_rating VARCHAR(20) NOT NULL DEFAULT 'LOW' CHECK (risk_rating IN ('LOW', 'MEDIUM', 'HIGH')),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    notes TEXT,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_counterparty_company_name UNIQUE (company_id, name)
);

CREATE INDEX idx_counterparties_company_status ON counterparties(company_id, status, type);
CREATE INDEX idx_counterparties_name_trgm ON counterparties USING GIN (name gin_trgm_ops);

-- 6. Contracts
CREATE TABLE contracts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_number VARCHAR(60) NOT NULL,
    title VARCHAR(255) NOT NULL,
    counterparty_id UUID REFERENCES counterparties(id) ON DELETE RESTRICT,
    owner_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    contract_type VARCHAR(50) NOT NULL CHECK (
        contract_type IN ('MSA', 'NDA', 'SLA', 'SOW', 'VENDOR_AGREEMENT', 'EMPLOYMENT', 'LEASE', 'PARTNERSHIP', 'OTHER')
    ),
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT' CHECK (
        status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED', 'ARCHIVED')
    ),
    contract_value NUMERIC(15, 2) NOT NULL DEFAULT 0.00 CHECK (contract_value >= 0),
    currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    effective_date DATE,
    expiry_date DATE,
    signed_date DATE,
    renewal_type VARCHAR(30) NOT NULL DEFAULT 'MANUAL' CHECK (renewal_type IN ('AUTO_RENEW', 'MANUAL', 'EVERGREEN', 'NONE')),
    renewal_date DATE,
    notice_period_days INTEGER NOT NULL DEFAULT 30 CHECK (notice_period_days BETWEEN 0 AND 365),
    auto_renewal_term_months INTEGER CHECK (auto_renewal_term_months IS NULL OR auto_renewal_term_months > 0),
    department VARCHAR(100),
    summary TEXT,
    current_version_id UUID,
    current_version_number INTEGER NOT NULL DEFAULT 0,
    archived_at TIMESTAMPTZ,
    archived_by UUID REFERENCES users(id) ON DELETE SET NULL,
    search_vector TSVECTOR,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_contract_company_number UNIQUE (company_id, contract_number)
);

CREATE INDEX idx_contracts_company_status_updated ON contracts(company_id, status, updated_at DESC);
CREATE INDEX idx_contracts_company_expiry ON contracts(company_id, expiry_date) WHERE archived_at IS NULL;
CREATE INDEX idx_contracts_company_renewal ON contracts(company_id, renewal_date) WHERE archived_at IS NULL;
CREATE INDEX idx_contracts_company_counterparty ON contracts(company_id, counterparty_id);
CREATE INDEX idx_contracts_company_owner ON contracts(company_id, owner_id);
CREATE INDEX idx_contracts_search_gin ON contracts USING GIN (search_vector);
CREATE INDEX idx_contracts_title_trgm ON contracts USING GIN (title gin_trgm_ops);

-- Trigger to keep search_vector updated on contracts
CREATE OR REPLACE FUNCTION fn_contracts_search_vector() RETURNS trigger AS $$
BEGIN
    NEW.search_vector :=
        setweight(to_tsvector('english', COALESCE(NEW.contract_number, '')), 'A') ||
        setweight(to_tsvector('english', COALESCE(NEW.title, '')), 'A') ||
        setweight(to_tsvector('english', COALESCE(NEW.department, '')), 'B') ||
        setweight(to_tsvector('english', COALESCE(NEW.summary, '')), 'C');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_contracts_search_vector
    BEFORE INSERT OR UPDATE OF contract_number, title, department, summary
    ON contracts
    FOR EACH ROW EXECUTE FUNCTION fn_contracts_search_vector();

-- 7. Contract Versions & Protected Documents
CREATE TABLE contract_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    version_number INTEGER NOT NULL CHECK (version_number > 0),
    file_name VARCHAR(255) NOT NULL,
    stored_file_path VARCHAR(500) NOT NULL,
    mime_type VARCHAR(150) NOT NULL,
    file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes >= 0),
    file_checksum_sha256 VARCHAR(64) NOT NULL,
    extracted_text TEXT,
    change_summary VARCHAR(500),
    uploaded_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_contract_version_number UNIQUE (contract_id, version_number)
);

CREATE INDEX idx_cv_company_contract ON contract_versions(company_id, contract_id, version_number DESC);

-- 8. Contract Approvals
CREATE TABLE contract_approvals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    version_id UUID REFERENCES contract_versions(id) ON DELETE SET NULL,
    approver_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    assigned_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    sequence_order INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    due_date DATE,
    decision_comment TEXT,
    decided_at TIMESTAMPTZ,
    notified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_approvals_company_status_due ON contract_approvals(company_id, status, due_date);
CREATE INDEX idx_approvals_approver_pending ON contract_approvals(company_id, approver_id, status);
CREATE INDEX idx_approvals_contract ON contract_approvals(company_id, contract_id, sequence_order);

-- 9. Approval History
CREATE TABLE approval_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    approval_id UUID REFERENCES contract_approvals(id) ON DELETE SET NULL,
    actor_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    action VARCHAR(40) NOT NULL CHECK (action IN ('ASSIGNED', 'APPROVED', 'REJECTED', 'COMMENTED', 'CANCELLED')),
    comment TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ah_contract_created ON approval_history(company_id, contract_id, created_at DESC);

-- 10. Obligations
CREATE TABLE obligations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    obligation_type VARCHAR(40) NOT NULL DEFAULT 'DELIVERABLE'
        CHECK (obligation_type IN ('PAYMENT', 'DELIVERABLE', 'COMPLIANCE', 'REPORTING', 'SLA', 'OTHER')),
    assigned_to UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    due_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'IN_PROGRESS', 'COMPLETED', 'OVERDUE', 'WAIVED')),
    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM'
        CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    progress_percent SMALLINT NOT NULL DEFAULT 0 CHECK (progress_percent BETWEEN 0 AND 100),
    completed_at TIMESTAMPTZ,
    completed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_obligations_company_status_due ON obligations(company_id, status, due_date);
CREATE INDEX idx_obligations_company_assignee ON obligations(company_id, assigned_to, status);
CREATE INDEX idx_obligations_contract ON obligations(company_id, contract_id);

-- 11. Renewal & Expiry Reminder Deduplication Logs
CREATE TABLE renewal_reminder_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    reminder_window_days INTEGER NOT NULL,
    target_date DATE NOT NULL,
    recipient_email VARCHAR(255) NOT NULL,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_renewal_reminder_once UNIQUE (contract_id, reminder_window_days, target_date, recipient_email)
);

CREATE INDEX idx_rrl_company_sent ON renewal_reminder_logs(company_id, sent_at DESC);

-- 12. In-App Notifications
CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category VARCHAR(40) NOT NULL CHECK (category IN ('APPROVAL', 'RENEWAL', 'EXPIRY', 'OBLIGATION', 'CONTRACT', 'SYSTEM')),
    title VARCHAR(200) NOT NULL,
    message VARCHAR(600) NOT NULL,
    entity_type VARCHAR(40),
    entity_id UUID,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_notif_user_unread ON notifications(company_id, user_id, is_read, created_at DESC);

-- 13. Audit Logs (Immutable)
CREATE TABLE audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    actor_email VARCHAR(255),
    actor_name VARCHAR(150),
    action VARCHAR(80) NOT NULL,
    entity_type VARCHAR(50) NOT NULL,
    entity_id UUID,
    entity_label VARCHAR(255),
    details JSONB,
    ip_address VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_company_created ON audit_logs(company_id, created_at DESC);
CREATE INDEX idx_audit_company_entity ON audit_logs(company_id, entity_type, entity_id, created_at DESC);

-- 14. Saved Views (Sidebar folder shortcuts)
CREATE TABLE saved_views (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    color VARCHAR(20) NOT NULL DEFAULT 'blue',
    target_page VARCHAR(40) NOT NULL DEFAULT 'contracts',
    filter_params JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_saved_views_company ON saved_views(company_id, created_at);
