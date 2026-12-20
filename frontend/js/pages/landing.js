const RBAC_MATRIX = {
    ADMIN: {
        label: 'Company Admin',
        desc: 'Full workspace governance, team invitations, integrations, security audits, and billing settings.',
        perms: [
            ['Workspace settings & team roles', 'Full access'],
            ['Contract creation, versioning & archive', 'Full access'],
            ['Sequential approvals & e-signatures', 'Full access'],
            ['Tamper-evident audit verification', 'Verify & export'],
            ['Company isolation boundary', 'Enforced']
        ]
    },
    LEGAL_MANAGER: {
        label: 'Legal Manager',
        desc: 'Owns contract templates, redline comparisons, compliance obligations, approvals, and audit reviews.',
        perms: [
            ['Workspace settings & team roles', 'Read-only'],
            ['Contract creation, versioning & archive', 'Full access'],
            ['Sequential approvals & e-signatures', 'Full access'],
            ['Tamper-evident audit verification', 'Verify & export'],
            ['Company isolation boundary', 'Enforced']
        ]
    },
    APPROVER: {
        label: 'Approver',
        desc: 'Designated finance, security, or executive sign-off owners reviewing assigned agreement stages.',
        perms: [
            ['Workspace settings & team roles', 'None'],
            ['Contract creation, versioning & archive', 'Read assigned'],
            ['Sequential approvals & e-signatures', 'Approve / Reject'],
            ['Tamper-evident audit verification', 'Assigned trails'],
            ['Company isolation boundary', 'Enforced']
        ]
    },
    EMPLOYEE: {
        label: 'Employee',
        desc: 'Account managers and procurement leads submitting agreements, counterparties, and deliverables.',
        perms: [
            ['Workspace settings & team roles', 'None'],
            ['Contract creation, versioning & archive', 'Create & upload'],
            ['Sequential approvals & e-signatures', 'Submit requests'],
            ['Tamper-evident audit verification', 'Activity feed'],
            ['Company isolation boundary', 'Enforced']
        ]
    },
    VIEWER: {
        label: 'Viewer',
        desc: 'Read-only stakeholders and auditors inspecting active agreements, obligations, and reports.',
        perms: [
            ['Workspace settings & team roles', 'None'],
            ['Contract creation, versioning & archive', 'Read & download'],
            ['Sequential approvals & e-signatures', 'Read status'],
            ['Tamper-evident audit verification', 'Read-only'],
            ['Company isolation boundary', 'Enforced']
        ]
    }
};

let activeCleanup = null;

function cleanupLanding() {
    if (typeof activeCleanup === 'function') {
        activeCleanup();
        activeCleanup = null;
    }
}

export function renderLandingPage(root, { onNavigateAuth }) {
    cleanupLanding();

    root.innerHTML = `
        <div class="landing-page" id="lp-root">
            <header class="lp-nav-wrap" id="lp-nav-wrap">
                <nav class="lp-nav" aria-label="Primary navigation">
                    <a href="#" class="brand-lockup" aria-label="Signatory home">
                        <img src="/assets/logo.svg" alt="Signatory" height="30">
                    </a>

                    <div class="lp-nav-links">
                        <a href="#platform" class="lp-nav-link" data-scroll="sec-contrast">Platform</a>
                        <a href="#workflows" class="lp-nav-link" data-scroll="sec-deepdives">Workflows</a>
                        <a href="#security" class="lp-nav-link" data-scroll="sec-security">Security</a>
                        <a href="#plans" class="lp-nav-link" data-scroll="sec-plans">Plans</a>
                        <a href="#faq" class="lp-nav-link" data-scroll="sec-faq">FAQ</a>
                    </div>

                    <div class="lp-nav-cta">
                        <button type="button" class="btn btn-secondary" id="lp-login-btn">Sign in</button>
                        <button type="button" class="btn btn-primary" id="lp-start-btn">Get started</button>
                    </div>

                    <button type="button" class="lp-mobile-menu-btn" id="lp-mobile-toggle" aria-label="Toggle navigation menu" aria-expanded="false">
                        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M4 7h16M4 12h16M4 17h16"/></svg>
                    </button>
                </nav>

                <div class="lp-mobile-drawer" id="lp-mobile-drawer">
                    <a href="#platform" data-scroll="sec-contrast">Platform</a>
                    <a href="#workflows" data-scroll="sec-deepdives">Workflows</a>
                    <a href="#security" data-scroll="sec-security">Security</a>
                    <a href="#plans" data-scroll="sec-plans">Plans</a>
                    <a href="#faq" data-scroll="sec-faq">FAQ</a>
                    <div style="display:flex;gap:8px;padding-top:6px;">
                        <button type="button" class="btn btn-secondary btn-block lp-go-login">Sign in</button>
                        <button type="button" class="btn btn-primary btn-block lp-go-register">Get started</button>
                    </div>
                </div>
            </header>

            <section class="lp-hero-section">
                <div class="lp-hero-grid-bg" aria-hidden="true"></div>
                <div class="landing-container lp-hero">
                    <div class="lp-hero-kicker lp-hero-anim" style="--hero-delay:0ms;">
                        <span class="lp-kicker-tag">Signatory CLM</span>
                        <span>&middot;</span>
                        <span>Contract Intelligence &amp; Lifecycle Control</span>
                    </div>

                    <h1 class="lp-hero-title lp-hero-anim" style="--hero-delay:70ms;">
                        Every agreement, obligation, and renewal in one system of record.
                    </h1>

                    <p class="lp-hero-subtitle lp-hero-anim" style="--hero-delay:140ms;">
                        Replace scattered PDFs, brittle spreadsheets, and missed renewal windows. Signatory gives legal,
                        finance, and operations teams unified contract versioning, approval routing, e-signatures, obligation tracking, and verifiable audit trails.
                    </p>

                    <div class="lp-hero-actions lp-hero-anim" style="--hero-delay:210ms;">
                        <button type="button" class="btn btn-primary btn-xl" id="hero-start-btn">
                            Get started free <span class="lp-btn-arrow" aria-hidden="true">&rarr;</span>
                        </button>
                        <button type="button" class="btn btn-secondary btn-xl" id="hero-demo-btn">
                            View live demo
                        </button>
                        <button type="button" class="btn btn-ghost btn-xl lp-go-login">
                            Sign in
                        </button>
                    </div>

                    <div class="lp-hero-proof lp-hero-anim" style="--hero-delay:260ms;">
                        <span><svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="20 6 9 17 4 12"/></svg> Multi-tenant workspace isolation</span>
                        <span><svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="20 6 9 17 4 12"/></svg> SHA-256 tamper-evident ledger</span>
                        <span><svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="20 6 9 17 4 12"/></svg> Interactive seeded workspace ready</span>
                    </div>

                    <!-- Polished Product Showcase Built From Real Signatory UI -->
                    <div class="lp-stage-wrap lp-hero-anim" id="lp-hero-stage" style="--hero-delay:320ms;">
                        <div class="lp-browser-frame" aria-label="Signatory workspace preview">
                            <div class="lp-browser-chrome">
                                <div class="lp-chrome-dots" aria-hidden="true">
                                    <span></span><span></span><span></span>
                                </div>
                                <div class="lp-chrome-url">app.signatory.io / northbridge-holdings / today</div>
                                <span class="pill pill-green" style="font-size:10.5px;">Production Ready</span>
                            </div>

                            <div class="lp-app-preview">
                                <aside class="lp-preview-sidebar">
                                    <div>
                                        <div class="lp-preview-ws">
                                            <img src="/assets/logo-mark.svg" alt="" width="20" height="20">
                                            <span>Northbridge Holdings</span>
                                        </div>
                                        <div class="lp-preview-nav-item active"><span>Today</span></div>
                                        <div class="lp-preview-nav-item"><span>Contracts</span><span class="lp-preview-badge">142</span></div>
                                        <div class="lp-preview-nav-item"><span>Counterparties</span><span class="lp-preview-badge">38</span></div>
                                        <div class="lp-preview-nav-item"><span>Approvals</span><span class="lp-preview-badge">4</span></div>
                                        <div class="lp-preview-nav-item"><span>Obligations</span><span class="lp-preview-badge">19</span></div>
                                        <div class="lp-preview-nav-item"><span>Signatures</span></div>
                                        <div class="lp-preview-nav-item"><span>Renewals</span><span class="lp-preview-badge">7</span></div>
                                        <div class="lp-preview-nav-item"><span>Compare</span></div>
                                        <div class="lp-preview-nav-item"><span>Audit Logs</span></div>
                                    </div>
                                    <div style="border:1px solid var(--border-default);background:#fff;border-radius:8px;padding:9px 10px;font-size:11px;">
                                        <div style="font-weight:600;color:var(--text-primary);margin-bottom:2px;">Notice alert</div>
                                        <div class="muted">Northstar SLA closes in 14d</div>
                                    </div>
                                </aside>

                                <div class="lp-preview-main">
                                    <div class="lp-preview-top">
                                        <div>
                                            <div style="font-size:11px;color:var(--text-muted);margin-bottom:2px;">Workspace / Overview</div>
                                            <div style="font-size:18px;font-weight:700;letter-spacing:-0.02em;">Contract Register &amp; Control Tower</div>
                                        </div>
                                        <div style="display:flex;gap:7px;">
                                            <span class="pill pill-gray">Export .xlsx</span>
                                            <span class="pill pill-blue">+ New Agreement</span>
                                        </div>
                                    </div>

                                    <div class="lp-preview-kpis">
                                        <div class="lp-preview-kpi">
                                            <div class="lp-preview-kpi-label"><span class="status-dot dot-blue"></span> Active portfolio</div>
                                            <div class="lp-preview-kpi-val tabular">$18.4M</div>
                                            <div class="lp-preview-kpi-meta">142 executed agreements</div>
                                        </div>
                                        <div class="lp-preview-kpi">
                                            <div class="lp-preview-kpi-label"><span class="status-dot dot-amber"></span> Pending approvals</div>
                                            <div class="lp-preview-kpi-val tabular">4</div>
                                            <div class="lp-preview-kpi-meta">2 awaiting Legal Manager</div>
                                        </div>
                                        <div class="lp-preview-kpi">
                                            <div class="lp-preview-kpi-label"><span class="status-dot dot-red"></span> Renewals (30d)</div>
                                            <div class="lp-preview-kpi-val tabular">7</div>
                                            <div class="lp-preview-kpi-meta">3 within notice period</div>
                                        </div>
                                        <div class="lp-preview-kpi">
                                            <div class="lp-preview-kpi-label"><span class="status-dot dot-green"></span> Obligations met</div>
                                            <div class="lp-preview-kpi-val tabular">98.4%</div>
                                            <div class="lp-preview-kpi-meta">1 overdue flagged</div>
                                        </div>
                                    </div>

                                    <div class="lp-preview-grid-2">
                                        <div class="lp-preview-panel">
                                            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;">
                                                <strong style="font-size:12px;">Active Contracts Ledger</strong>
                                                <span class="muted" style="font-size:11px;">Indexed &amp; versioned</span>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-600">Acme Cloud Infrastructure MSA</div>
                                                    <div class="muted" style="font-size:11px;">Vendor &middot; v2.4 &middot; Renewal Nov 2027</div>
                                                </div>
                                                <div style="text-align:right;">
                                                    <div class="fw-600 tabular">$480,000</div>
                                                    <span class="pill pill-green" style="font-size:10px;">Active</span>
                                                </div>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-600">Vanguard Enterprise DPA Addendum</div>
                                                    <div class="muted" style="font-size:11px;">Partner &middot; v1.2 &middot; E-signature</div>
                                                </div>
                                                <div style="text-align:right;">
                                                    <div class="fw-600 tabular">$215,000</div>
                                                    <span class="pill pill-amber" style="font-size:10px;">In Review</span>
                                                </div>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-600">Northstar Freight Logistics SLA</div>
                                                    <div class="muted" style="font-size:11px;">Supplier &middot; 60d notice cutoff</div>
                                                </div>
                                                <div style="text-align:right;">
                                                    <div class="fw-600 tabular">$140,000</div>
                                                    <span class="pill pill-red" style="font-size:10px;">Expiring 14d</span>
                                                </div>
                                            </div>
                                        </div>

                                        <div class="lp-preview-panel">
                                            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;">
                                                <strong style="font-size:12px;">Deliverables &amp; Deadlines</strong>
                                                <span class="muted" style="font-size:11px;">Assigned owners</span>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-500">SOC-2 Type II Report Delivery</div>
                                                    <div class="muted" style="font-size:11px;">Owner: Priya Nair</div>
                                                </div>
                                                <span class="pill pill-amber" style="font-size:10px;">Due 5d</span>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-500">Quarterly SLA Rebate Audit</div>
                                                    <div class="muted" style="font-size:11px;">Owner: David Chen</div>
                                                </div>
                                                <span class="pill pill-blue" style="font-size:10px;">75%</span>
                                            </div>
                                            <div class="lp-preview-row">
                                                <div>
                                                    <div class="fw-500">Insurance COI Verification</div>
                                                    <div class="muted" style="font-size:11px;">Owner: Legal Ops</div>
                                                </div>
                                                <span class="pill pill-green" style="font-size:10px;">Completed</span>
                                            </div>
                                        </div>
                                    </div>
                                </div>
                            </div>
                        </div>

                        <!-- Layered Foreground Intelligence Cards -->
                        <div class="lp-float-row">
                            <div class="lp-float-card">
                                <div class="lp-float-head">
                                    <span>Renewal Notice Alert</span>
                                    <span class="pill pill-red" style="font-size:10px;">Action required</span>
                                </div>
                                <div class="fw-600" style="font-size:13px;">Northstar Freight Logistics SLA</div>
                                <div class="muted" style="font-size:12px;margin-top:2px;">60-day opt-out notice deadline in <strong>14 days</strong>. Reminder dispatched.</div>
                            </div>

                            <div class="lp-float-card">
                                <div class="lp-float-head">
                                    <span>Approval Routing</span>
                                    <span class="pill pill-amber" style="font-size:10px;">Step 2 of 2</span>
                                </div>
                                <div class="fw-600" style="font-size:13px;">Vanguard Enterprise DPA v1.2</div>
                                <div class="muted" style="font-size:12px;margin-top:2px;">Finance signed off &rarr; Awaiting <strong>Legal Manager</strong> final approval.</div>
                            </div>

                            <div class="lp-float-card">
                                <div class="lp-float-head">
                                    <span>Audit Integrity</span>
                                    <span class="pill pill-green" style="font-size:10px;">Verified</span>
                                </div>
                                <div class="fw-600" style="font-size:13px;">SHA-256 Chain Continuous</div>
                                <div class="muted" style="font-size:12px;margin-top:2px;"><code>prev_hash</code> &rarr; <code>entry_hash</code> verified across 1,284 events.</div>
                            </div>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Metrics Band -->
            <section class="lp-stats-band" aria-label="Platform guarantees">
                <div class="landing-container lp-stats-grid">
                    <div class="lp-stat-cell" data-reveal style="--reveal-delay:0ms;">
                        <div class="lp-stat-num tabular"><span data-count-to="100" data-count-suffix="%">100%</span></div>
                        <div class="lp-stat-label">Tenant isolation across every API endpoint, repository query, and stored contract key.</div>
                    </div>
                    <div class="lp-stat-cell" data-reveal style="--reveal-delay:70ms;">
                        <div class="lp-stat-num tabular">&lt; <span data-count-to="45" data-count-suffix="ms">45ms</span></div>
                        <div class="lp-stat-label">PostgreSQL-indexed register filtering, keyset pagination, and full-text clause search.</div>
                    </div>
                    <div class="lp-stat-cell" data-reveal style="--reveal-delay:140ms;">
                        <div class="lp-stat-num tabular"><span data-count-to="256" data-count-suffix="-bit">256-bit</span></div>
                        <div class="lp-stat-label">Tamper-evident SHA-256 chained audit trail and document version integrity checksums.</div>
                    </div>
                    <div class="lp-stat-cell" data-reveal style="--reveal-delay:210ms;">
                        <div class="lp-stat-num tabular"><span data-count-to="5">5</span> Roles</div>
                        <div class="lp-stat-label">Structured RBAC permissions separating Admin, Legal Manager, Approver, Employee, and Viewer.</div>
                    </div>
                </div>
            </section>

            <!-- Problem -> Solution Contrast -->
            <section class="lp-section" id="sec-contrast">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>Why Signatory</div>
                    <h2 class="lp-heading" data-reveal>Stop running high-value agreements out of email threads and shared drives.</h2>
                    <p class="lp-lead" data-reveal>Most companies only discover missing clauses or auto-renewal traps after the deadline has passed. Signatory replaces reactive firefighting with structured control.</p>

                    <div class="lp-contrast-grid">
                        <div class="lp-contrast-card" data-reveal style="--reveal-delay:0ms;">
                            <div class="pill pill-red">Before Signatory</div>
                            <h3 style="margin:12px 0 4px;font-size:18px;">Fragmented Contract Operations</h3>
                            <ul class="lp-contrast-list">
                                <li><span class="text-red fw-600">&times;</span> Signed PDFs scattered across personal laptops, email attachments, and unnamed folders.</li>
                                <li><span class="text-red fw-600">&times;</span> Manual calendar reminders that miss 60- and 90-day opt-out notice deadlines.</li>
                                <li><span class="text-red fw-600">&times;</span> Version confusion between v3-final and v3-final-reviewed during redlines.</li>
                                <li><span class="text-red fw-600">&times;</span> Unverified audit histories when finance, compliance, or leadership asks who approved what.</li>
                            </ul>
                        </div>

                        <div class="lp-contrast-card is-solution" data-reveal style="--reveal-delay:90ms;">
                            <div class="pill pill-green">With Signatory</div>
                            <h3 style="margin:12px 0 4px;font-size:18px;">Centralized Lifecycle Governance</h3>
                            <ul class="lp-contrast-list">
                                <li><span class="text-green fw-600">&#10003;</span> Single tenant-isolated register with extracted full-text search across every uploaded version.</li>
                                <li><span class="text-green fw-600">&#10003;</span> Automated notice-period tracking, obligation due alerts, and deduplicated email reminders.</li>
                                <li><span class="text-green fw-600">&#10003;</span> Side-by-side line diffing, sequential approval routing, and token-verified e-signatures.</li>
                                <li><span class="text-green fw-600">&#10003;</span> SHA-256 hash-chained audit logs and board-ready Excel (.xlsx) &amp; UTF-8 CSV exports.</li>
                            </ul>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Feature Deep Dives -->
            <section class="lp-section is-white" id="sec-deepdives">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>Platform Architecture</div>
                    <h2 class="lp-heading" data-reveal>Built for every stage of the agreement lifecycle.</h2>
                    <p class="lp-lead" data-reveal>From initial upload and legal comparison to post-signature obligations and executive reporting, every workflow reads from one live database.</p>

                    <div class="lp-deepdive-stack">
                        <!-- Deep Dive 1 -->
                        <div class="lp-deepdive" data-reveal>
                            <div class="lp-dd-copy">
                                <div class="lp-kicker">Versioning &amp; Full-Text Search</div>
                                <h3 class="lp-dd-title">Compare every revision line-by-line and search inside PDFs and DOCX files.</h3>
                                <p class="lp-dd-desc">Every upload preserves immutable version history with SHA-256 checksums, inline preview, and Apache PDFBox / POI text extraction so legal teams can pinpoint clause edits in seconds.</p>
                                <ul class="lp-dd-bullets">
                                    <li><span class="status-dot dot-blue"></span> Side-by-side added, removed, and modified clause diffs</li>
                                    <li><span class="status-dot dot-green"></span> PostgreSQL GIN full-text search inside document bodies</li>
                                    <li><span class="status-dot dot-amber"></span> Optimistic locking prevents conflicting concurrent edits</li>
                                </ul>
                            </div>

                            <div class="lp-dd-visual">
                                <div class="lp-mini-surface">
                                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;font-size:12px;">
                                        <strong>Clause Diff: Acme MSA v2.3 &rarr; v2.4</strong>
                                        <span class="pill pill-blue" style="font-size:10.5px;">2 changes</span>
                                    </div>
                                    <div class="lp-diff-line lp-diff-ctx">14  Section 6.1 Term &amp; Renewal Notice</div>
                                    <div class="lp-diff-line lp-diff-del">- 15  Agreement auto-renews unless written notice is delivered 90 days prior.</div>
                                    <div class="lp-diff-line lp-diff-add">+ 15  Agreement renews upon written confirmation with a 45-day notice window.</div>
                                    <div class="lp-diff-line lp-diff-add">+ 16  Liability cap adjusted to 12 months fees paid under applicable Order Form.</div>
                                </div>
                            </div>
                        </div>

                        <!-- Deep Dive 2 -->
                        <div class="lp-deepdive is-reversed" data-reveal>
                            <div class="lp-dd-copy">
                                <div class="lp-kicker">Obligations &amp; Renewal Control</div>
                                <h3 class="lp-dd-title">Turn passive contract clauses into owned deadlines and early renewal alerts.</h3>
                                <p class="lp-dd-desc">Assign deliverables, SLA milestones, security certificates, and notice-period cutoffs to specific owners. Signatory flags overdue commitments before they become penalties.</p>
                                <ul class="lp-dd-bullets">
                                    <li><span class="status-dot dot-blue"></span> Dedicated obligations register with progress states</li>
                                    <li><span class="status-dot dot-amber"></span> Separate tracking for expiry dates and notice-period cutoffs</li>
                                    <li><span class="status-dot dot-green"></span> Scheduled in-app &amp; email renewal reminder dispatch</li>
                                </ul>
                            </div>

                            <div class="lp-dd-visual">
                                <div class="lp-mini-surface">
                                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;font-size:12px;">
                                        <strong>Upcoming Obligations &amp; Notice Cutoffs</strong>
                                        <span class="pill pill-amber" style="font-size:10.5px;">Live tracker</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div>
                                            <div class="fw-600">SOC-2 Type II Compliance Package</div>
                                            <div class="muted" style="font-size:11px;">Acme Cloud MSA &middot; Owner: Priya Nair</div>
                                        </div>
                                        <span class="pill pill-amber" style="font-size:10.5px;">Due in 5d</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div>
                                            <div class="fw-600">Notice Opt-Out Window Lock</div>
                                            <div class="muted" style="font-size:11px;">Northstar SLA &middot; Owner: Legal Ops</div>
                                        </div>
                                        <span class="pill pill-red" style="font-size:10.5px;">Cutoff 14d</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div>
                                            <div class="fw-600">Annual Data Processing Audit</div>
                                            <div class="muted" style="font-size:11px;">Vanguard DPA &middot; Owner: David Chen</div>
                                        </div>
                                        <span class="pill pill-green" style="font-size:10.5px;">On track</span>
                                    </div>
                                </div>
                            </div>
                        </div>

                        <!-- Deep Dive 3 -->
                        <div class="lp-deepdive" data-reveal>
                            <div class="lp-dd-copy">
                                <div class="lp-kicker">Approvals &amp; Internal E-Signatures</div>
                                <h3 class="lp-dd-title">Enforce multi-step sign-offs and collect verifiable counterparty signatures.</h3>
                                <p class="lp-dd-desc">Route high-value contracts through sequential or parallel internal reviewers with rationale comments, then issue secure token-based signature links directly from the same agreement record.</p>
                                <ul class="lp-dd-bullets">
                                    <li><span class="status-dot dot-green"></span> Immutable approval decision timeline with reviewer comments</li>
                                    <li><span class="status-dot dot-blue"></span> Dedicated public signing page with token verification</li>
                                    <li><span class="status-dot dot-amber"></span> Email &amp; in-app notifications at every step transition</li>
                                </ul>
                            </div>

                            <div class="lp-dd-visual">
                                <div class="lp-mini-surface">
                                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;font-size:12px;">
                                        <strong>Execution Pipeline &mdash; Step Sequence</strong>
                                        <span class="pill pill-blue" style="font-size:10.5px;">2 / 3 complete</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div><span class="status-dot dot-green" style="margin-right:6px;"></span><strong>1. Finance Approval</strong> &middot; Maya Patel</div>
                                        <span class="pill pill-green" style="font-size:10.5px;">Approved</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div><span class="status-dot dot-green" style="margin-right:6px;"></span><strong>2. Legal Review</strong> &middot; Arjun Mehta</div>
                                        <span class="pill pill-green" style="font-size:10.5px;">Approved</span>
                                    </div>
                                    <div class="lp-preview-row">
                                        <div><span class="status-dot dot-amber" style="margin-right:6px;"></span><strong>3. External Signature</strong> &middot; Vanguard Counsel</div>
                                        <span class="pill pill-amber" style="font-size:10.5px;">Awaiting signature</span>
                                    </div>
                                </div>
                            </div>
                        </div>

                        <!-- Deep Dive 4 -->
                        <div class="lp-deepdive is-reversed" data-reveal>
                            <div class="lp-dd-copy">
                                <div class="lp-kicker">Assistant &amp; Executive Reporting</div>
                                <h3 class="lp-dd-title">Built-in Signatory Assistant plus branded Excel and UTF-8 CSV reporting.</h3>
                                <p class="lp-dd-desc">Ask portfolio questions from any page via the Signatory Assistant (Ollama-ready with safe offline fallback), and export executive-formatted workbooks complete with workspace summaries, totals, and print footers.</p>
                                <ul class="lp-dd-bullets">
                                    <li><span class="status-dot dot-blue"></span> Styled Apache POI Excel (.xlsx) reports across all registers</li>
                                    <li><span class="status-dot dot-green"></span> Clean UTF-8 BOM CSV exports ready for finance modeling</li>
                                    <li><span class="status-dot dot-amber"></span> Context-aware floating assistant panel</li>
                                </ul>
                            </div>

                            <div class="lp-dd-visual">
                                <div class="lp-mini-surface">
                                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;font-size:12px;">
                                        <span style="display:inline-flex;align-items:center;gap:6px;font-weight:600;">
                                            <img src="/assets/logo-mark.svg" alt="" width="16" height="16"> Signatory Assistant
                                        </span>
                                        <span class="pill pill-gray" style="font-size:10px;">Executive Export Ready</span>
                                    </div>
                                    <div style="background:#171717;color:#fff;padding:8px 11px;border-radius:9px 9px 2px 9px;font-size:12px;margin-bottom:8px;max-width:85%;margin-left:auto;">
                                        Which active vendor contracts renew within the next 30 days?
                                    </div>
                                    <div style="background:#f6f6f3;border:1px solid var(--border-default);padding:9px 11px;border-radius:9px 9px 9px 2px;font-size:12px;color:var(--text-secondary);">
                                        <strong>3 agreements</strong> match your workspace window, led by <em>Northstar Freight Logistics SLA</em> ($140,000, cutoff in 14d).
                                    </div>
                                </div>
                            </div>
                        </div>
                    </div>

                    <!-- 4 Additional Platform Capabilities -->
                    <div class="lp-cap-grid">
                        <div class="lp-cap-card" data-reveal style="--reveal-delay:0ms;">
                            <div class="lp-icon-box" aria-hidden="true">
                                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
                            </div>
                            <h3 style="margin:0 0 6px;font-size:14.5px;">Counterparty Directory</h3>
                            <p class="muted" style="margin:0;font-size:13px;">Track clients, vendors, partners, risk ratings, primary contacts, and linked total contract value.</p>
                        </div>

                        <div class="lp-cap-card" data-reveal style="--reveal-delay:60ms;">
                            <div class="lp-icon-box" aria-hidden="true">
                                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 8h10M7 12h6M7 16h4"/></svg>
                            </div>
                            <h3 style="margin:0 0 6px;font-size:14.5px;">Saved Views &amp; Filters</h3>
                            <p class="muted" style="margin:0;font-size:13px;">Save filtered register views directly to the sidebar for legal reviews, high-value deals, or quarterly audits.</p>
                        </div>

                        <div class="lp-cap-card" data-reveal style="--reveal-delay:120ms;">
                            <div class="lp-icon-box" aria-hidden="true">
                                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>
                            </div>
                            <h3 style="margin:0 0 6px;font-size:14.5px;">Notification Centre</h3>
                            <p class="muted" style="margin:0;font-size:13px;">Real-time unread bell badge and consolidated in-app alert feed synchronized with critical email triggers.</p>
                        </div>

                        <div class="lp-cap-card" data-reveal style="--reveal-delay:180ms;">
                            <div class="lp-icon-box" aria-hidden="true">
                                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/></svg>
                            </div>
                            <h3 style="margin:0 0 6px;font-size:14.5px;">Pluggable Storage</h3>
                            <p class="muted" style="margin:0;font-size:13px;">Local disk default for instant setup, with an environment-driven S3 / Cloudflare R2 storage abstraction.</p>
                        </div>
                    </div>
                </div>
            </section>

            <!-- How It Works -->
            <section class="lp-section" id="sec-how">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>How It Works</div>
                    <h2 class="lp-heading" data-reveal>Operational in minutes, built to scale across years of renewals.</h2>
                    <p class="lp-lead" data-reveal>Three focused steps move your company from ad-hoc files to a structured, auditable contract register.</p>

                    <div class="lp-steps-grid">
                        <div class="lp-step-card" data-reveal style="--reveal-delay:0ms;">
                            <div class="lp-step-idx">STEP 01</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Create your isolated workspace</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Register your organization, configure base currency, verify email ownership, and invite team members with exact RBAC roles.</p>
                        </div>
                        <div class="lp-step-card" data-reveal style="--reveal-delay:80ms;">
                            <div class="lp-step-idx">STEP 02</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Ingest contracts &amp; assign obligations</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Upload PDFs or DOCX files, extract full text for instant search, link counterparties, and map key deliverables and notice windows.</p>
                        </div>
                        <div class="lp-step-card" data-reveal style="--reveal-delay:160ms;">
                            <div class="lp-step-idx">STEP 03</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Route approvals, sign &amp; monitor</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Collect internal approvals and token e-signatures while Signatory monitors expiries, audit integrity, and portfolio analytics.</p>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Enterprise Security & Interactive RBAC Band -->
            <section class="lp-security-band" id="sec-security">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>Security &amp; Governance</div>
                    <h2 class="lp-heading" style="color:#ffffff;" data-reveal>Defense in depth at every database row, token, and uploaded file.</h2>
                    <p class="lp-lead" data-reveal>Engineered as a multi-tenant Spring Boot + PostgreSQL architecture where tenant boundaries and cryptographic integrity are enforced server-side.</p>

                    <div class="lp-sec-grid">
                        <div class="lp-sec-cards">
                            <div class="lp-sec-card" data-reveal style="--reveal-delay:0ms;">
                                <h3>Strict Tenant Isolation</h3>
                                <p>Every organization operates inside its own workspace ID verified from the signed JWT and enforced across every SQL query and document lookup.</p>
                            </div>
                            <div class="lp-sec-card" data-reveal style="--reveal-delay:70ms;">
                                <h3>Tamper-Evident Audit Chain</h3>
                                <p>Each activity computes a SHA-256 entry hash chained from the prior entry hash, complete with a real-time chain verification endpoint.</p>
                            </div>
                            <div class="lp-sec-card" data-reveal style="--reveal-delay:140ms;">
                                <h3>Brute-Force &amp; Rate Protection</h3>
                                <p>Rotating refresh tokens, account lockout guards, sliding-window rate limiters, CSP headers, and input validation protect sensitive endpoints.</p>
                            </div>
                            <div class="lp-sec-card" data-reveal style="--reveal-delay:210ms;">
                                <h3>Authorized Document Access</h3>
                                <p>Files are never exposed via guessable public URLs. Previews and downloads pass JWT authorization checks and clean Content-Disposition headers.</p>
                            </div>
                        </div>

                        <div class="lp-rbac-panel" data-reveal style="--reveal-delay:120ms;">
                            <div>
                                <div style="font-size:11.5px;text-transform:uppercase;letter-spacing:0.06em;color:#60a5fa;font-weight:600;">Interactive RBAC Explorer</div>
                                <div style="font-size:17px;font-weight:600;color:#ffffff;margin-top:4px;">Inspect workspace role privileges</div>
                                <div class="lp-rbac-tabs" id="lp-rbac-tabs" role="tablist" aria-label="Workspace roles">
                                    ${Object.keys(RBAC_MATRIX).map((key, idx) => `
                                        <button type="button" role="tab" class="lp-rbac-tab ${idx === 0 ? 'is-active' : ''}" data-role-key="${key}" aria-selected="${idx === 0 ? 'true' : 'false'}">
                                            ${RBAC_MATRIX[key].label}
                                        </button>
                                    `).join('')}
                                </div>
                                <p id="lp-rbac-desc" style="font-size:13px;color:#b8b8b2;line-height:1.5;margin:0 0 12px;">${RBAC_MATRIX.ADMIN.desc}</p>
                                <div id="lp-rbac-rows">
                                    ${renderRbacRows('ADMIN')}
                                </div>
                            </div>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Team Use Cases -->
            <section class="lp-section is-white" id="sec-usecases">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>Built For Operating Teams</div>
                    <h2 class="lp-heading" data-reveal>Clear visibility whether you review clauses, budgets, or deadlines.</h2>
                    <p class="lp-lead" data-reveal>One contract register adapts cleanly to the daily priorities of legal, procurement, and leadership.</p>

                    <div class="lp-tri-grid">
                        <div class="lp-card" data-reveal style="--reveal-delay:0ms;">
                            <div class="pill pill-blue" style="margin-bottom:12px;">Legal Counsel</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Audit redlines and enforce review gates</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Compare contract versions side-by-side, require sequential approvals before signature dispatch, and verify hash-chained audit logs on demand.</p>
                        </div>
                        <div class="lp-card" data-reveal style="--reveal-delay:80ms;">
                            <div class="pill pill-green" style="margin-bottom:12px;">Procurement &amp; Finance</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Eliminate surprise vendor auto-renewals</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Monitor total contract exposure by counterparty, receive early notice-period alerts, and export clean Excel workbooks for board reviews.</p>
                        </div>
                        <div class="lp-card" data-reveal style="--reveal-delay:160ms;">
                            <div class="pill pill-amber" style="margin-bottom:12px;">Founders &amp; Operations</div>
                            <h3 style="margin:0 0 8px;font-size:16px;">Keep every deliverable assigned and on time</h3>
                            <p class="muted" style="margin:0;font-size:13.5px;line-height:1.58;">Track post-signature SLA and compliance obligations with clear owners, upcoming due filters, and read-only visibility for external stakeholders.</p>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Workspace Plans -->
            <section class="lp-section" id="sec-plans">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>Workspace Plans</div>
                    <h2 class="lp-heading" data-reveal>Start free, scale into enterprise governance.</h2>
                    <p class="lp-lead" data-reveal>Every feature of Signatory can be explored right now with a free workspace or the live Northbridge Holdings demo environment.</p>

                    <div class="lp-tri-grid">
                        <div class="lp-plan-card" data-reveal style="--reveal-delay:0ms;">
                            <div>
                                <div class="fw-600" style="font-size:14px;">Starter Workspace</div>
                                <div style="font-size:28px;font-weight:700;letter-spacing:-0.02em;margin:10px 0 6px;">$0 <span class="muted" style="font-size:13px;font-weight:500;">/ core register</span></div>
                                <p class="muted" style="font-size:13px;margin:0;">Centralized contract storage, versioning, counterparties, and renewal alerts for growing teams.</p>
                                <ul class="lp-plan-list">
                                    <li>&#10003; Full contract register &amp; PDF/DOCX uploads</li>
                                    <li>&#10003; Counterparty profiles &amp; deadline tracking</li>
                                    <li>&#10003; UTF-8 CSV &amp; branded Excel (.xlsx) exports</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-secondary btn-block lp-go-register">Start free workspace</button>
                        </div>

                        <div class="lp-plan-card is-featured" data-reveal style="--reveal-delay:80ms;">
                            <div>
                                <div class="fw-600" style="font-size:14px;">Growth Legal <span class="pill pill-blue" style="margin-left:6px;">Recommended</span></div>
                                <div style="font-size:28px;font-weight:700;letter-spacing:-0.02em;margin:10px 0 6px;">Full Team CLM</div>
                                <p class="muted" style="font-size:13px;margin:0;">Complete approval workflows, internal e-signatures, obligations, and full-text document search.</p>
                                <ul class="lp-plan-list">
                                    <li>&#10003; All 5 RBAC workspace roles &amp; invitations</li>
                                    <li>&#10003; Multi-step approvals &amp; token e-signatures</li>
                                    <li>&#10003; Side-by-side version comparison &amp; clause search</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-primary btn-block lp-go-register">Create team workspace</button>
                        </div>

                        <div class="lp-plan-card" data-reveal style="--reveal-delay:160ms;">
                            <div>
                                <div class="fw-600" style="font-size:14px;">Enterprise Controls</div>
                                <div style="font-size:28px;font-weight:700;letter-spacing:-0.02em;margin:10px 0 6px;">Dedicated Compliance</div>
                                <p class="muted" style="font-size:13px;margin:0;">Regulated auditability, object storage integrations, and Phase 2 AI/automation hooks.</p>
                                <ul class="lp-plan-list">
                                    <li>&#10003; Cryptographic SHA-256 audit chain verification</li>
                                    <li>&#10003; Cloudflare R2 / S3 storage backend ready</li>
                                    <li>&#10003; Ollama AI Assistant &amp; n8n webhook endpoints</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-secondary btn-block lp-go-login">Explore live demo</button>
                        </div>
                    </div>
                </div>
            </section>

            <!-- FAQ Accordion -->
            <section class="lp-section is-white" id="sec-faq">
                <div class="landing-container">
                    <div class="lp-kicker" data-reveal>FAQ</div>
                    <h2 class="lp-heading" data-reveal>Answers for security, legal, and IT reviews.</h2>
                    <p class="lp-lead" data-reveal>Everything you need to know about data isolation, file handling, and trying Signatory locally.</p>

                    <div class="lp-faq-list" id="lp-faq-list">
                        ${renderFaqItem(0, true, 'How does Signatory isolate data between different company workspaces?',
                            'Every workspace receives a dedicated company identifier stored inside the signed JWT claim and verified on every PostgreSQL query, repository filter, and file storage key. Cross-tenant requests are rejected at the data boundary.')}
                        ${renderFaqItem(1, false, 'Which document formats can we upload, preview, and search?',
                            'Signatory supports PDF, DOCX, TXT, and Markdown agreements up to 25 MB. Apache PDFBox and Apache POI extract full text on upload so contracts are immediately searchable, previewable inline, and diffed version-by-version.')}
                        ${renderFaqItem(2, false, 'How does the tamper-evident audit chain work?',
                            'Each recorded event computes a SHA-256 digest combining its payload and the preceding entry hash (<code>prev_hash</code> &rarr; <code>entry_hash</code>). Administrators and Legal Managers can verify unbroken integrity anytime from Audit Logs.')}
                        ${renderFaqItem(3, false, 'Can we evaluate every workflow without configuring SMTP or Ollama first?',
                            'Yes. When SMTP is disabled, verification, approval, and renewal emails log safely to the server console and <code>storage/mail-outbox.log</code>. The Signatory Assistant also provides a clear setup message until you enable Ollama in your environment file.')}
                    </div>
                </div>
            </section>

            <!-- Final CTA -->
            <section class="lp-final-cta">
                <div class="landing-container">
                    <div class="lp-cta-box" data-reveal>
                        <h2>Take complete control of every agreement today.</h2>
                        <p>Launch a clean workspace in under a minute or sign into the Northbridge Holdings demo environment to test approvals, diffs, e-signatures, and Excel reports.</p>
                        <div style="display:flex;justify-content:center;gap:12px;flex-wrap:wrap;">
                            <button type="button" class="btn btn-xl lp-btn-white lp-go-register">Create free workspace &rarr;</button>
                            <button type="button" class="btn btn-xl lp-btn-ghost-dark lp-go-login">View live demo</button>
                        </div>
                    </div>
                </div>
            </section>

            <!-- Professional Footer -->
            <footer class="lp-footer">
                <div class="landing-container">
                    <div class="lp-footer-grid">
                        <div>
                            <img src="/assets/logo.svg" alt="Signatory" height="28">
                            <p class="muted" style="font-size:13px;line-height:1.6;max-width:280px;margin:10px 0 0;">
                                Every agreement. Every obligation. Always in control. Built for modern legal, finance, and operations teams.
                            </p>
                        </div>
                        <div class="lp-footer-col">
                            <h4>Platform</h4>
                            <a href="#platform" data-scroll="sec-contrast">Overview</a>
                            <a href="#workflows" data-scroll="sec-deepdives">Lifecycle &amp; Diffs</a>
                            <a href="#how" data-scroll="sec-how">How it works</a>
                            <a href="#plans" data-scroll="sec-plans">Plans</a>
                        </div>
                        <div class="lp-footer-col">
                            <h4>Governance</h4>
                            <a href="#security" data-scroll="sec-security">Tenant Isolation</a>
                            <a href="#security" data-scroll="sec-security">RBAC Roles</a>
                            <a href="#security" data-scroll="sec-security">SHA-256 Audit Chain</a>
                            <a href="#faq" data-scroll="sec-faq">FAQ</a>
                        </div>
                        <div class="lp-footer-col">
                            <h4>Get Started</h4>
                            <a href="#register" class="lp-go-register">Create workspace</a>
                            <a href="#login" class="lp-go-login">Sign in</a>
                            <a href="#login" class="lp-go-login">Demo credentials</a>
                        </div>
                    </div>

                    <div class="lp-footer-bottom">
                        <span>&copy; 2026 Signatory. Enterprise Contract Intelligence &amp; Lifecycle Management.</span>
                        <span>Java 21 &middot; Spring Boot &middot; PostgreSQL</span>
                    </div>
                </div>
            </footer>
        </div>
    `;

    bindLandingEvents(root, onNavigateAuth);
    activeCleanup = setupMotionChoreography();
}

function renderRbacRows(roleKey) {
    const role = RBAC_MATRIX[roleKey] || RBAC_MATRIX.ADMIN;
    return role.perms.map(([cap, level]) => `
        <div class="lp-rbac-row">
            <span style="color:#e5e5e0;">${cap}</span>
            <span class="pill ${level === 'None' ? 'pill-gray' : (level === 'Enforced' || level === 'Full access' ? 'pill-green' : 'pill-blue')}" style="font-size:11px;">${level}</span>
        </div>
    `).join('');
}

function renderFaqItem(idx, isOpen, question, answerHtml) {
    return `
        <div class="lp-faq-item ${isOpen ? 'is-open' : ''}" data-faq-idx="${idx}">
            <button type="button" class="lp-faq-trigger" aria-expanded="${isOpen ? 'true' : 'false'}" aria-controls="lp-faq-panel-${idx}">
                <span>${question}</span>
                <svg class="lp-faq-chevron" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><polyline points="6 9 12 15 18 9"/></svg>
            </button>
            <div class="lp-faq-panel" id="lp-faq-panel-${idx}" role="region">
                <div class="lp-faq-panel-inner">
                    <p>${answerHtml}</p>
                </div>
            </div>
        </div>
    `;
}

function bindLandingEvents(root, onNavigateAuth) {
    const goLogin = () => {
        cleanupLanding();
        onNavigateAuth('login');
    };
    const goRegister = () => {
        cleanupLanding();
        onNavigateAuth('register');
    };

    const mobileDrawer = document.getElementById('lp-mobile-drawer');
    const mobileToggle = document.getElementById('lp-mobile-toggle');
    mobileToggle?.addEventListener('click', () => {
        const next = !mobileDrawer?.classList.contains('is-open');
        mobileDrawer?.classList.toggle('is-open', next);
        mobileToggle.setAttribute('aria-expanded', next ? 'true' : 'false');
    });

    root.querySelectorAll('[data-scroll]').forEach(el => {
        el.addEventListener('click', (e) => {
            e.preventDefault();
            mobileDrawer?.classList.remove('is-open');
            mobileToggle?.setAttribute('aria-expanded', 'false');
            document.getElementById(el.dataset.scroll)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
        });
    });

    document.getElementById('lp-login-btn')?.addEventListener('click', goLogin);
    document.getElementById('hero-demo-btn')?.addEventListener('click', goLogin);
    document.getElementById('lp-start-btn')?.addEventListener('click', goRegister);
    document.getElementById('hero-start-btn')?.addEventListener('click', goRegister);
    root.querySelectorAll('.lp-go-login').forEach(el => el.addEventListener('click', (e) => { e.preventDefault(); goLogin(); }));
    root.querySelectorAll('.lp-go-register').forEach(el => el.addEventListener('click', (e) => { e.preventDefault(); goRegister(); }));

    // Interactive RBAC Role Matrix
    const tabsWrap = document.getElementById('lp-rbac-tabs');
    const rbacDesc = document.getElementById('lp-rbac-desc');
    const rbacRows = document.getElementById('lp-rbac-rows');
    tabsWrap?.addEventListener('click', (e) => {
        const btn = e.target.closest('[data-role-key]');
        if (!btn) return;
        const key = btn.dataset.roleKey;
        const entry = RBAC_MATRIX[key];
        if (!entry) return;
        tabsWrap.querySelectorAll('[data-role-key]').forEach(t => {
            const active = t === btn;
            t.classList.toggle('is-active', active);
            t.setAttribute('aria-selected', active ? 'true' : 'false');
        });
        if (rbacDesc) rbacDesc.textContent = entry.desc;
        if (rbacRows) rbacRows.innerHTML = renderRbacRows(key);
    });

    // Smooth FAQ Accordion
    const faqList = document.getElementById('lp-faq-list');
    faqList?.addEventListener('click', (e) => {
        const btn = e.target.closest('.lp-faq-trigger');
        if (!btn) return;
        const item = btn.closest('.lp-faq-item');
        if (!item) return;
        const opening = !item.classList.contains('is-open');
        faqList.querySelectorAll('.lp-faq-item').forEach(other => {
            other.classList.remove('is-open');
            other.querySelector('.lp-faq-trigger')?.setAttribute('aria-expanded', 'false');
        });
        if (opening) {
            item.classList.add('is-open');
            btn.setAttribute('aria-expanded', 'true');
        }
    });
}

function setupMotionChoreography() {
    const page = document.getElementById('lp-root');
    const navWrap = document.getElementById('lp-nav-wrap');
    const stage = document.getElementById('lp-hero-stage');
    if (!page) return () => {};

    const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    page.classList.add('lp-motion-ready');

    // Sticky nav frosted backdrop state on scroll
    let scrollRaf = 0;
    const syncNavScroll = () => {
        scrollRaf = 0;
        if (navWrap) {
            navWrap.classList.toggle('is-scrolled', window.scrollY > 18);
        }
    };
    const onScroll = () => {
        if (!scrollRaf) scrollRaf = window.requestAnimationFrame(syncNavScroll);
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    syncNavScroll();

    // Animated counters (runs once per metric element)
    const animateCounter = (el) => {
        const target = Number(el.dataset.countTo || 0);
        const suffix = el.dataset.countSuffix || '';
        if (reduced || !target) {
            el.textContent = `${target}${suffix}`;
            return;
        }
        const duration = 850;
        const start = performance.now();
        const step = (now) => {
            const p = Math.min(1, (now - start) / duration);
            const eased = 1 - Math.pow(1 - p, 3);
            el.textContent = `${Math.round(target * eased)}${suffix}`;
            if (p < 1) requestAnimationFrame(step);
        };
        requestAnimationFrame(step);
    };

    // Scroll reveal IntersectionObserver (run-once)
    const revealEls = [...page.querySelectorAll('[data-reveal]')];
    let observer = null;

    if (reduced || typeof IntersectionObserver === 'undefined') {
        revealEls.forEach(el => {
            el.classList.add('is-visible');
            el.querySelectorAll('[data-count-to]').forEach(animateCounter);
        });
    } else {
        observer = new IntersectionObserver((entries) => {
            for (const entry of entries) {
                if (!entry.isIntersecting) continue;
                const el = entry.target;
                el.classList.add('is-visible');
                el.querySelectorAll('[data-count-to]').forEach(animateCounter);
                observer.unobserve(el);
            }
        }, { threshold: 0.12, rootMargin: '0px 0px -36px 0px' });

        revealEls.forEach(el => {
            const rect = el.getBoundingClientRect();
            if (rect.top < window.innerHeight * 0.92) {
                el.classList.add('is-visible');
                el.querySelectorAll('[data-count-to]').forEach(animateCounter);
            } else {
                observer.observe(el);
            }
        });
    }

    // Subtle GPU-only pointer depth on Hero showcase (desktop + motion enabled only)
    let pointerRaf = 0;
    let targetX = 0;
    let targetY = 0;
    const applyParallax = () => {
        pointerRaf = 0;
        if (stage) {
            stage.style.transform = `translate3d(${targetX.toFixed(2)}px, ${targetY.toFixed(2)}px, 0)`;
        }
    };
    const onPointerMove = (e) => {
        if (reduced || !stage || window.innerWidth < 1020) return;
        const rect = stage.getBoundingClientRect();
        const nx = ((e.clientX - rect.left) / Math.max(1, rect.width) - 0.5) * 2;
        const ny = ((e.clientY - rect.top) / Math.max(1, rect.height) - 0.5) * 2;
        targetX = Math.max(-5, Math.min(5, nx * 4));
        targetY = Math.max(-4, Math.min(4, ny * 3));
        if (!pointerRaf) pointerRaf = requestAnimationFrame(applyParallax);
    };
    const onPointerLeave = () => {
        targetX = 0;
        targetY = 0;
        if (stage && !pointerRaf) pointerRaf = requestAnimationFrame(applyParallax);
    };
    stage?.addEventListener('pointermove', onPointerMove);
    stage?.addEventListener('pointerleave', onPointerLeave);

    return () => {
        window.removeEventListener('scroll', onScroll);
        if (scrollRaf) cancelAnimationFrame(scrollRaf);
        if (pointerRaf) cancelAnimationFrame(pointerRaf);
        observer?.disconnect();
        stage?.removeEventListener('pointermove', onPointerMove);
        stage?.removeEventListener('pointerleave', onPointerLeave);
    };
}
