-- Signatory Phase 1 Performance Indexes (V2)
-- Targets remote/serverless PostgreSQL latency by covering hot filters, partial sets, and trigram searches

-- Fast lookup for contract_number search and ILIKE queries
CREATE INDEX IF NOT EXISTS idx_contracts_number_trgm
    ON contracts USING GIN (contract_number gin_trgm_ops);

-- Functional partial index for renewal & expiry tracking windows + dashboard deadlines
CREATE INDEX IF NOT EXISTS idx_contracts_company_target_date
    ON contracts (company_id, COALESCE(renewal_date, expiry_date))
    WHERE archived_at IS NULL AND (expiry_date IS NOT NULL OR renewal_date IS NOT NULL);

-- Partial index for "Missing data" filter & stats count
CREATE INDEX IF NOT EXISTS idx_contracts_company_missing_data
    ON contracts (company_id)
    WHERE archived_at IS NULL AND (expiry_date IS NULL OR counterparty_id IS NULL OR contract_value = 0);

-- Covering index for comparable contracts selector
CREATE INDEX IF NOT EXISTS idx_contracts_comparable
    ON contracts (company_id, updated_at DESC)
    WHERE archived_at IS NULL AND current_version_id IS NOT NULL;

-- Partial index for pending approvals queue
CREATE INDEX IF NOT EXISTS idx_approvals_pending_due
    ON contract_approvals (company_id, COALESCE(due_date, DATE '2999-12-31'), created_at DESC)
    WHERE status = 'PENDING';

-- Fast per-contract active obligations lookup
CREATE INDEX IF NOT EXISTS idx_obligations_company_contract_status
    ON obligations (company_id, contract_id, status, due_date);

-- Fast actor-filtered audit logs (used by Employee role & user activity lookup)
CREATE INDEX IF NOT EXISTS idx_audit_company_actor_created
    ON audit_logs (company_id, actor_id, created_at DESC);

-- Cleanup lookup index for expired tokens
CREATE INDEX IF NOT EXISTS idx_refresh_expires_at
    ON refresh_tokens (expires_at);

CREATE INDEX IF NOT EXISTS idx_evt_expires_at
    ON email_verification_tokens (expires_at);
