# Signatory — Contract Intelligence & Lifecycle Management

**Every agreement. Every obligation. Always in control.**

Signatory is a multi-tenant Contract Lifecycle Management (CLM) SaaS built with Java 21, Spring Boot 3.4, PostgreSQL (Neon-ready with Flyway), OpenAPI 3, and a lightweight HTML5 / CSS / ES-Modules frontend.

## Core Capabilities

- **Authentication & Security:** Workspace registration, email verification, short-lived JWT access tokens + rotating refresh tokens with reuse/theft detection, device/session listing & revocation, forgot/reset password, complexity policy enforcement, account lockout, sliding-window rate limiting, scoped `X-API-Key` authentication, AES-256-GCM secret encryption at rest, `X-Request-Id` correlation tracing, and CSP / HSTS / security headers.
- **Company Workspaces & RBAC:** Tenant-isolated workspaces (`company_id` enforced on every query), 5 roles (`ADMIN`, `LEGAL_MANAGER`, `APPROVER`, `EMPLOYEE`, `VIEWER`), email-based team invitations, governance retention & feature flags, guarded admin impersonation (`IMPERSONATION_ENABLED=false` default), and saved sidebar views.
- **Contract Register, Templates, Clause Library & Bulk Import:** Create, edit (optimistic `@Version` locking), soft-delete (`DELETE`), terminate, archive/restore, tag filters, **bulk CSV & Excel (`.xlsx`) import wizard** (downloadable sample templates, interactive column mapping, row-level validation, partial-success import), full-text GIN search across metadata **and** extracted PDF/DOCX/TXT/MD text, malware/magic-byte upload guard, **versioned Contract Templates** (save any contract as template, duplicate, archive, 1-click instantiate with variables), **approved Clause Library** (category/risk search, usage counter, Admin/Legal approval provenance, 1-click insert), and threaded comments with `@mention` notifications.
- **Counterparty 360° Workspace:** Dedicated counterparty intelligence page showing multi-currency contract totals, linked contracts, open obligations, expiring soon agreements, computed risk indicators (overdue obligations, pending signatures, missing renewal plans), and activity/history timeline.
- **Contract Comparison:** Side-by-side line diff and metadata comparison between contract versions or across two agreements.
- **Approvals & Internal E-Signatures:** Sequential/parallel approval assignment, delegation with audit history, approve/reject with comments, plus expiring token-based internal/external e-signature requests with a dedicated public signing page.
- **Obligations & Escalating Renewal Alerts:** Assign deliverables/SLAs with progress tracking, automated **90/60/30/7-day renewal & expiry reminders** to contract owners with **Admin escalation at 7 days or unacknowledged notices**, idempotent deduplication, alert history per contract, and audit-logged **Acknowledge / Snooze** workflows.
- **Compliance, Reporting & Governance:** Tamper-evident SHA-256 hash-chained audit logs (`prev_hash` → `entry_hash`) with cryptographic verification, GDPR personal data export (`/api/v1/auth/export-my-data`), in-app notification centre, portfolio analytics with approval SLA cycle times, UTF-8 BOM CSV exports, JSON export, and branded executive Excel (`.xlsx`) reports.
- **Webhooks & Integrations:** Pluggable storage (`local` disk default, ready for Cloudflare R2 / AWS S3), configurable signed webhook endpoints with SSRF checks and delivery audit logs, contract risk scoring & obligation candidate extraction hooks, plus disabled-by-default Ollama AI and n8n automation integration points.

## Project Structure

- `backend/` — Java 21 + Spring Boot 3.4 REST API, Flyway migrations (`V1`–`V4`), JPA + PostgreSQL, OpenAPI (`/swagger-ui.html`).
- `frontend/` — Standalone HTML5, modular CSS, and ES Modules SPA served by `frontend/server.js` (with gzip compression, `no-cache` ETag revalidation, CSP headers, and `/api/*` reverse proxy).

## Demo Workspace Credentials

When `DEMO_SEED_ENABLED=true` (default in dev; automatically `false` under `--spring.profiles.active=prod`), Signatory seeds the **Northbridge Holdings** demo workspace on startup:

| Role | Email | Password |
|---|---|---|
| Admin | `admin@signatory.demo` | `SignatoryDemo!1` |
| Legal Manager | `legal@signatory.demo` | `SignatoryDemo!1` |
| Approver | `approver@signatory.demo` | `SignatoryDemo!1` |
| Employee | `employee@signatory.demo` | `SignatoryDemo!1` |
| Viewer | `viewer@signatory.demo` | `SignatoryDemo!1` |

## Quick Start

### 1. Configure Environment
Copy `backend/.env.example` to `backend/.env` and set your PostgreSQL connection (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`). Spring Boot loads `backend/.env` automatically on startup.

### 2. Start Backend (`backend/`)
```powershell
cd backend
mvn spring-boot:run
```
API docs & interactive explorer: `http://localhost:8080/swagger-ui.html` (spec at `/v3/api-docs`).

### 3. Start Frontend (`frontend/`)
```powershell
cd frontend
node server.js
```
Open `http://localhost:3000`.

### 4. Run Tests
```powershell
cd backend
mvn test
```

### 5. Enabling the Signatory AI Chatbot (Ollama) Later
Paste these values into `backend/.env` and restart the backend:
```properties
AI_ENABLED=true
OLLAMA_BASE_URL=http://localhost:11434
OLLAMA_MODEL=llama3.1
```

## Database Backup & Restore

- **Neon Point-in-Time Branching / Logical Dump:** Use Neon console branches for zero-downtime snapshots before schema releases, or export logically via:
  ```bash
  pg_dump "$DB_URL" --format=custom --no-owner --file=signatory-backup-$(date +%F).dump
  ```
- **Restore to a Target Database:** Ensure target PostgreSQL has `pg_trgm` privileges (Flyway `V1` enables it) and restore with:
  ```bash
  pg_restore --clean --if-exists --no-owner --dbname="$TARGET_DB_URL" signatory-backup-YYYY-MM-DD.dump
  ```
- **Document Storage:** When `STORAGE_PROVIDER=local`, back up the directory configured by `STORAGE_DIR` (`./storage`) alongside database dumps; when `STORAGE_PROVIDER=r2` or `s3`, enable bucket versioning on your object bucket.
