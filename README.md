# Signatory — Contract Intelligence & Lifecycle Management

**Every agreement. Every obligation. Always in control.**

Signatory is a multi-tenant Contract Lifecycle Management (CLM) SaaS built with Java 21, Spring Boot 3.4, PostgreSQL (Neon-ready with Flyway), OpenAPI 3, and a lightweight HTML5 / CSS / ES-Modules frontend.

## Core Capabilities

- **Authentication & Security:** Workspace registration with single-use Email OTP & link verification, **2FA Login via single-use SHA-256 hashed 6-digit Email OTP** (`5m` TTL, short-lived `PENDING_2FA` challenge token), rotating refresh tokens with reuse/theft detection, device/session listing & revocation, forgot/reset password, complexity policy enforcement, **5-attempt/15-min rolling-window IP + email brute-force rate limiting** (`HTTP 429` + `Retry-After`), scoped `X-API-Key` authentication, AES-256-GCM secret encryption at rest, `X-Request-Id` correlation tracing, and CSP / HSTS / security headers.
- **Company Workspaces & RBAC:** Tenant isolation enforced BOTH at the API layer (`company_id`) **and directly inside PostgreSQL via Row-Level Security (`RLS`) policies** bound to a non-bypass runtime role (`signatory_app`), 5 roles (`ADMIN`, `LEGAL_MANAGER`, `APPROVER`, `EMPLOYEE`, `VIEWER`), role-tailored Today home screens, email-based team invitations, governance retention & feature flags, guarded admin impersonation (`IMPERSONATION_ENABLED=false` default), and saved sidebar views.
- **Reliability, Caching & Scale:** HTTP **`Idempotency-Key` request deduplication** on mutating `POST` endpoints (concurrency-safe, payload hash checked), **Spring Cache + Caffeine** caching with automatic tenant eviction on dashboard, analytics, risk dashboard, and contract details, **HTTP `ETag` (`304 Not Modified`)** response revalidation via `ShallowEtagHeaderFilter`, and **keyset cursor pagination (`nextCursor`)** backed by composite covering B-Tree indexes on `contracts` and `audit_logs` (replacing deep `OFFSET` scans).
- **Contract Register, Templates, Clause Library & Bulk Import:** Create, edit (optimistic `@Version` locking), soft-delete (`DELETE`), terminate, archive/restore, tag & type filters, **bulk CSV & Excel (`.xlsx`) import wizard** (downloadable sample templates, interactive column mapping, row-level validation, partial-success import), full-text GIN search across metadata **and** extracted PDF/DOCX/TXT/MD text, malware/magic-byte upload guard, **versioned Contract Templates** (save any contract as template, duplicate, archive, 1-click instantiate with variables), **approved Clause Library** (category/risk search, usage counter, Admin/Legal approval provenance, 1-click insert), and threaded comments with `@mention` notifications.
- **Counterparty 360° Workspace:** Dedicated counterparty intelligence page showing multi-currency contract totals, linked contracts, open obligations, expiring soon agreements, computed risk indicators (overdue obligations, pending signatures, missing renewal plans), and activity/history timeline.
- **Contract Comparison:** Side-by-side line diff and metadata comparison between contract versions or across two agreements.
- **Approvals SLA & Internal E-Signatures:** Configurable per-step SLA hours (`slaHours`), automatic/manual SLA breach escalation to workspace admins (`POST /api/v1/approvals/run-sla-check` + daily scheduler), sequential/parallel approval assignment, delegation with audit history, approve/reject with comments, plus token-based e-signature requests with manual reminders (`POST /api/v1/signatures/{id}/remind`), public signing portal, and PDF Completion Certificates (`GET /api/v1/signatures/{id}/certificate.pdf`).
- **Obligations, Evidence & Escalating Renewal Alerts:** Assign deliverables/SLAs with progress tracking, **completion evidence upload & download** (PDF/DOCX/PNG/JPG/TXT/MD with magic-byte & virus-scan checks), automated **90/60/30/7-day renewal & expiry reminders** to contract owners with **Admin escalation at 7 days or unacknowledged notices**, idempotent deduplication, alert history per contract, and audit-logged **Acknowledge / Snooze** workflows.
- **Risk Intelligence, Compliance & Reporting:** Dedicated **Risk Dashboard** (`/api/v1/analytics/risk-dashboard`) surfacing portfolio risk index, expiring agreements lacking renewal plans, overdue obligations, breached approval SLAs, pending signatures, and flagged clauses; tamper-evident SHA-256 hash-chained audit logs (`prev_hash` → `entry_hash`) with cryptographic verification and **CSV + Excel audit exports**; GDPR personal data export (`/api/v1/auth/export-my-data`); in-app notification centre; and branded executive Excel (`.xlsx`) reports with watermarks & print footers.
- **Webhooks & Integrations:** Pluggable storage (`local` disk default, ready for Cloudflare R2 / AWS S3), configurable signed webhook endpoints with SSRF checks and delivery audit logs, contract risk scoring & obligation candidate extraction hooks, plus disabled-by-default Ollama AI and n8n automation integration points.

## Project Structure

- `backend/` — Java 21 + Spring Boot 3.4 REST API, Flyway migrations (`V1`–`V8`), JPA + PostgreSQL, OpenAPI (`/swagger-ui.html`).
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

## Quick Start (Local Development)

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

### 5. Enabling Email, Storage & AI Later
Paste real credentials in `backend/.env` (never commit `.env` to Git):
```properties
# Gmail / SMTP
MAIL_ENABLED=true
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=signatory2026@gmail.com
MAIL_PASSWORD=your_16_char_app_password

# Cloudflare R2 / S3 Document Storage
STORAGE_PROVIDER=r2
S3_ENDPOINT=https://<account_id>.r2.cloudflarestorage.com
S3_BUCKET=signatory-docs
S3_REGION=auto
S3_ACCESS_KEY=...
S3_SECRET_KEY=...

# Ollama AI Chatbot & Clause Review
AI_ENABLED=true
OLLAMA_BASE_URL=http://localhost:11434
OLLAMA_MODEL=llama3.1

# n8n Automation Webhooks
N8N_ENABLED=true
N8N_WEBHOOK_URL=https://your-n8n-host/webhook/signatory
```

## Production Deployment Guide

### Option A: Docker Compose (Self-Hosted / VPS)
1. Copy `backend/.env.example` to `.env` at the repo root and replace `JWT_SECRET`, `DB_PASSWORD`, and `CORS_ALLOWED_ORIGINS`.
2. Build and launch all three services (`db`, `backend`, `frontend`):
   ```bash
   docker compose up -d --build
   ```
3. Verify `/actuator/health` returns `{"status":"UP"}` and browse `http://localhost:3000`.

### Option B: Neon PostgreSQL + Render / Railway (Backend) + Render / Railway / Vercel (Frontend)
1. **Database (Neon):** Create a Neon project, copy the pooled connection string (`jdbc:postgresql://<host>/neondb?sslmode=require&prepareThreshold=0`). Flyway runs migrations `V1`–`V8` automatically on startup.
2. **Backend (Render or Railway Web Service):**
   - Root Directory: `backend` (uses `backend/Dockerfile`, exposes port `8080`, healthcheck `/actuator/health`).
   - Required Env Vars: `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` (64+ chars), `DEMO_SEED_ENABLED=false`, `CORS_ALLOWED_ORIGINS=https://your-frontend-domain`, `FRONTEND_BASE_URL=https://your-frontend-domain`, plus optional R2/SMTP/Ollama/n8n variables.
   - Note: Use persistent object storage (`STORAGE_PROVIDER=r2` or `s3`) on ephemeral container hosts so uploaded contracts and obligation evidence survive restarts.
3. **Frontend (Render / Railway Docker Service or Static Host):**
   - Root Directory: `frontend` (uses `frontend/Dockerfile`, reads `PORT`, `API_HOST`, `API_PORT` so `/api/*` proxies to your backend service without CORS issues).
   - If hosting frontend separately (e.g., Vercel static), ensure `frontend/js/api.js` points to your public backend URL or configure a `/api/*` rewrite in `vercel.json`.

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
