# Signatory — Contract Intelligence & Lifecycle Management

**Every agreement. Every obligation. Always in control.**

## Project Structure

- `backend/` — Java 21 + Spring Boot 3.4 REST API, Flyway PostgreSQL migrations, JWT + RBAC security, rate limiting, Apache PDFBox / POI text extraction, `java-diff-utils` contract comparison, and Spring Mail notifications.
- `frontend/` — Standalone HTML5, modular CSS, and ES Modules JavaScript enterprise SPA (`frontend/server.js` serves static files and proxies `/api/*` to the backend).

## Prerequisites

- Java 21 & Maven 3.9+
- PostgreSQL 17 (database `signatory` created)
- Node.js 20+ (to run `frontend/server.js`)

## Configuration & Startup

### 1. Database
Create the PostgreSQL database `signatory`:
```sql
CREATE DATABASE signatory;
```
Flyway automatically applies `backend/src/main/resources/db/migration/V1__init_schema.sql` on startup.

### 2. Backend (`backend/`)
Copy `backend/.env.example` to `backend/.env` and fill in your PostgreSQL connection details (local PostgreSQL or Neon). Spring Boot loads `backend/.env` automatically on startup:
```powershell
cd backend
mvn spring-boot:run
```

### 3. Frontend (`frontend/`)
```powershell
cd frontend
node server.js
```
Open `http://localhost:3000`.
