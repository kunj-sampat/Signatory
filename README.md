# Signatory — Contract Intelligence & Lifecycle Management

**Every agreement. Every obligation. Always in control.**

Signatory is a multi-tenant Contract Lifecycle Management (CLM) SaaS built with Java 21, Spring Boot 3.4, PostgreSQL (Neon-ready with Flyway), and a lightweight HTML5 / CSS / ES-Modules frontend.

## Core Capabilities

- **Authentication & Security:** Workspace registration, email verification, JWT + rotating refresh tokens, forgot/reset password, authenticated password change, brute-force account lockout, sliding-window rate limiting, and CSP / security headers.
- **Company Workspaces & RBAC:** Tenant-isolated workspaces (`company_id` enforced on every query), 5 roles (`ADMIN`, `LEGAL_MANAGER`, `APPROVER`, `EMPLOYEE`, `VIEWER`), email-based team invitations, and saved sidebar views.
- **Contract Register & Versioning:** Create, edit (with optimistic locking), search (full-text search across metadata **and** extracted PDF/DOCX/TXT/MD document text), filter, paginate, upload new versions with SHA-256 checksums, inline document preview, download, and archive/restore.
- **Contract Comparison:** Side-by-side line diff and metadata comparison between contract versions or across two agreements.
- **Approvals & Internal E-Signatures:** Sequential/parallel approval assignment, approve/reject with comments, immutable approval history, plus token-based internal/external e-signature requests with a dedicated public signing page.
- **Obligations & Renewals:** Assign deliverables/SLAs with progress tracking, automatic overdue detection, notice-period tracking, renewal workflows, and deduplicated scheduled reminders.
- **Compliance & Intelligence:** Tamper-evident SHA-256 hash-chained audit logs with cryptographic chain verification, in-app notification centre, portfolio analytics, UTF-8 BOM CSV exports, and branded executive Excel (`.xlsx`) reports (logo, styled headers, banded rows, formatted currency/status cells, totals, frozen header, auto-filter, landscape print watermark & page footers).
- **Landing Page & Signatory Assistant:** Public product landing page before sign-in, InvoiceMate-inspired framed workspace spacing, smooth accessible transitions, and a floating Signatory Assistant chatbot UI with graceful offline fallback.
- **Pluggable Infrastructure & Phase 2 Hooks:** Storage abstraction (`local` disk default, ready for Cloudflare R2 / AWS S3), graceful SMTP fallback (`storage/mail-outbox.log`), and disabled-by-default integration points for Ollama AI (`/api/v1/chat/ask`, `/api/v1/integrations/contracts/{id}/analyze`) and n8n webhooks.

## Project Structure

- `backend/` — Java 21 + Spring Boot 3.4 REST API, Flyway migrations (`V1`–`V3`), JPA + PostgreSQL.
- `frontend/` — Standalone HTML5, modular CSS, and ES Modules SPA served by `frontend/server.js` (with gzip compression, CSP headers, and `/api/*` reverse proxy).

## Demo Workspace Credentials

When `DEMO_SEED_ENABLED=true`, Signatory automatically seeds the **Northbridge Holdings** demo workspace on startup:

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
