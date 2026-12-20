import { esc } from '../utils.js';

export function renderLandingPage(root, { onNavigateAuth }) {
    root.innerHTML = `
        <div class="landing-page">
            <header class="landing-nav-wrap">
                <nav class="landing-nav" aria-label="Primary navigation">
                    <a href="#" class="brand-lockup">
                        <img src="/assets/logo.svg" alt="Signatory" height="32">
                    </a>
                    <div class="landing-nav-links">
                        <a href="#features" data-scroll="sec-features">Features</a>
                        <a href="#how-it-works" data-scroll="sec-how">How it works</a>
                        <a href="#plans" data-scroll="sec-plans">Plans</a>
                        <a href="#faq" data-scroll="sec-faq">FAQ</a>
                    </div>
                    <div class="landing-nav-cta">
                        <button type="button" class="btn btn-secondary" id="lp-login-btn">Sign in</button>
                        <button type="button" class="btn btn-primary" id="lp-start-btn">Get started</button>
                    </div>
                </nav>
            </header>

            <main class="landing-container">
                <section class="landing-hero">
                    <div class="hero-badge">
                        <span class="status-dot dot-blue"></span>
                        <span>Enterprise Contract Intelligence &amp; Lifecycle Management</span>
                    </div>
                    <h1 class="hero-title">Every agreement. Every obligation. Always in control.</h1>
                    <p class="hero-subtitle">
                        Replace scattered PDFs, spreadsheets, and missed renewal emails. Signatory unifies contract intake,
                        version comparison, approval sign-offs, internal e-signatures, obligation tracking, and audit logs in one fast workspace.
                    </p>
                    <div class="hero-cta-row">
                        <button type="button" class="btn btn-primary btn-lg" id="hero-start-btn">Create free workspace</button>
                        <button type="button" class="btn btn-secondary btn-lg" id="hero-demo-btn">Explore live demo</button>
                    </div>

                    <div class="hero-mockup-frame" aria-label="Signatory product preview">
                        <div class="mockup-shell">
                            <div class="mockup-sidebar">
                                <div style="display:flex;align-items:center;gap:8px;padding:7px 9px;background:#fff;border:1px solid var(--border-default);border-radius:8px;margin-bottom:10px;">
                                    <img src="/assets/logo-mark.svg" alt="" width="20" height="20">
                                    <strong style="font-size:12.5px;">Northbridge Holdings</strong>
                                </div>
                                <div class="mockup-nav-item active">Today</div>
                                <div class="mockup-nav-item">Contracts</div>
                                <div class="mockup-nav-item">Counterparties</div>
                                <div class="mockup-nav-item">Obligations</div>
                                <div class="mockup-nav-item">Approvals</div>
                                <div class="mockup-nav-item">Signatures</div>
                                <div class="mockup-nav-item">Renewals</div>
                                <div class="mockup-nav-item">Audit Logs</div>
                            </div>
                            <div class="mockup-main">
                                <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px;">
                                    <strong style="font-size:18px;">Welcome back, Nizam!</strong>
                                    <span class="pill pill-gray">Export CSV &amp; Excel</span>
                                </div>
                                <div class="mockup-kpis">
                                    <div class="mockup-kpi">
                                        <div class="muted" style="font-size:11px;">Due this week</div>
                                        <div style="font-size:20px;font-weight:700;" class="tabular">5</div>
                                        <div style="height:4px;background:#e5e5e2;border-radius:4px;margin-top:6px;overflow:hidden;display:flex;"><span style="width:65%;background:#2563eb;"></span><span style="width:35%;background:#dc2626;"></span></div>
                                    </div>
                                    <div class="mockup-kpi">
                                        <div class="muted" style="font-size:11px;">Approved on time</div>
                                        <div style="font-size:20px;font-weight:700;" class="tabular">100%</div>
                                        <div style="height:4px;background:#2563eb;border-radius:4px;margin-top:6px;"></div>
                                    </div>
                                    <div class="mockup-kpi">
                                        <div class="muted" style="font-size:11px;">Active contracts</div>
                                        <div style="font-size:20px;font-weight:700;" class="tabular">412</div>
                                        <div style="height:4px;background:#2563eb;border-radius:4px;margin-top:6px;"></div>
                                    </div>
                                    <div class="mockup-kpi">
                                        <div class="muted" style="font-size:11px;">Attention needed</div>
                                        <div style="font-size:20px;font-weight:700;" class="tabular">3</div>
                                        <div style="height:4px;background:#dc2626;border-radius:4px;margin-top:6px;"></div>
                                    </div>
                                </div>
                                <div style="border:1px solid var(--border-subtle);border-radius:8px;overflow:hidden;font-size:12px;">
                                    <div style="display:grid;grid-template-columns:2fr 1.2fr 1fr 0.8fr;padding:8px 12px;background:#fafaf8;color:var(--text-muted);font-weight:500;">
                                        <span>Agreement</span><span>Counterparty</span><span>Status</span><span>Value</span>
                                    </div>
                                    <div style="display:grid;grid-template-columns:2fr 1.2fr 1fr 0.8fr;padding:9px 12px;border-top:1px solid var(--border-subtle);align-items:center;">
                                        <strong>Enterprise Cloud Infrastructure MSA</strong>
                                        <span class="muted">Kestle Cloud Systems</span>
                                        <span><span class="pill pill-blue">Active</span></span>
                                        <span class="tabular">$420,000</span>
                                    </div>
                                    <div style="display:grid;grid-template-columns:2fr 1.2fr 1fr 0.8fr;padding:9px 12px;border-top:1px solid var(--border-subtle);align-items:center;">
                                        <strong>Regional Waste &amp; Sustainability Services</strong>
                                        <span class="muted">Greyfriar Environmental</span>
                                        <span><span class="pill pill-amber">Expiring soon</span></span>
                                        <span class="tabular">$185,000</span>
                                    </div>
                                </div>
                            </div>
                        </div>
                    </div>
                </section>

                <section class="trust-strip" aria-label="Architecture guarantees">
                    <div class="trust-item">
                        <strong>Multi-Tenant Isolation</strong>
                        <span>Strict workspace-level company_id enforcement on every database query and download.</span>
                    </div>
                    <div class="trust-item">
                        <strong>SHA-256 Audit Chain</strong>
                        <span>Tamper-evident cryptographic hash chaining across every approval, login, and signature.</span>
                    </div>
                    <div class="trust-item">
                        <strong>5-Role Granular RBAC</strong>
                        <span>Dedicated permissions for Admin, Legal Manager, Approver, Employee, and Viewer.</span>
                    </div>
                    <div class="trust-item">
                        <strong>Full-Text Document Search</strong>
                        <span>PostgreSQL GIN indexing across contract metadata and extracted PDF/DOCX clauses.</span>
                    </div>
                </section>

                <section class="landing-section" id="sec-features">
                    <div class="section-kicker">Platform Capabilities</div>
                    <h2 class="section-heading">Built for legal, finance, and operations teams</h2>
                    <p class="section-sub">Every core workflow runs end-to-end against PostgreSQL with zero spreadsheets to reconcile.</p>

                    <div class="feature-grid">
                        <article class="feature-card">
                            <div class="feature-icon">1</div>
                            <h3>Contract Lifecycle &amp; Versioning</h3>
                            <p>Upload PDF, DOCX, TXT, or MD agreements with SHA-256 integrity checks, inline preview, version history, and optimistic locking.</p>
                        </article>
                        <article class="feature-card">
                            <div class="feature-icon">2</div>
                            <h3>Obligations &amp; Renewal Reminders</h3>
                            <p>Track deliverables, SLAs, notice deadlines, and automatic overdue detection with deduplicated email and in-app reminders.</p>
                        </article>
                        <article class="feature-card">
                            <div class="feature-icon">3</div>
                            <h3>Approval Workflows</h3>
                            <p>Assign approvers, capture approve/reject commentary, and keep an immutable approval history per agreement version.</p>
                        </article>
                        <article class="feature-card">
                            <div class="feature-icon">4</div>
                            <h3>Token-Based E-Signatures</h3>
                            <p>Send secure signing links to internal stakeholders or external counterparties with IP, timestamp, and signer audit trails.</p>
                        </article>
                        <article class="feature-card">
                            <div class="feature-icon">5</div>
                            <h3>Side-by-Side Contract Comparison</h3>
                            <p>Compare two contract versions or two agreements line-by-line to spot added, removed, and modified clauses instantly.</p>
                        </article>
                        <article class="feature-card">
                            <div class="feature-icon">6</div>
                            <h3>Executive Excel &amp; CSV Reports</h3>
                            <p>Export branded, print-ready .xlsx workbooks with totals, status formatting, auto-filters, and UTF-8 BOM CSV registers.</p>
                        </article>
                    </div>
                </section>

                <section class="landing-section" id="sec-how">
                    <div class="section-kicker">Workflow</div>
                    <h2 class="section-heading">From intake to renewal in three steps</h2>
                    <div class="steps-grid" style="margin-top:24px;">
                        <div class="feature-card">
                            <span class="step-num">1</span>
                            <h3>Create your company workspace</h3>
                            <p>Register your organization, configure currency and notice defaults, and invite teammates with role-based permissions.</p>
                        </div>
                        <div class="feature-card">
                            <span class="step-num">2</span>
                            <h3>Centralize agreements &amp; approvals</h3>
                            <p>Upload contracts, link counterparties, route approval reviews, and collect e-signatures without leaving Signatory.</p>
                        </div>
                        <div class="feature-card">
                            <span class="step-num">3</span>
                            <h3>Stay ahead of every obligation</h3>
                            <p>Monitor live KPIs, catch notice windows early, verify SHA-256 audit trails, and export board-ready Excel reports.</p>
                        </div>
                    </div>
                </section>

                <section class="landing-section" id="sec-plans">
                    <div class="section-kicker">Workspaces</div>
                    <h2 class="section-heading">Simple workspace structure as your portfolio scales</h2>
                    <div class="plans-grid" style="margin-top:24px;">
                        <div class="plan-card">
                            <div>
                                <div class="fw-600">Starter Workspace</div>
                                <div style="font-size:26px;font-weight:700;margin:8px 0;">Free Sandbox</div>
                                <p class="muted" style="font-size:13px;">Ideal for testing workflows and small contract registers.</p>
                                <ul class="plan-list">
                                    <li>&#10003; Isolated company workspace</li>
                                    <li>&#10003; Contract register, versions &amp; comparison</li>
                                    <li>&#10003; Obligations &amp; renewal calendar</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-secondary btn-block lp-go-register">Start free workspace</button>
                        </div>
                        <div class="plan-card featured">
                            <div>
                                <div class="fw-600">Growth Legal <span class="pill pill-blue" style="margin-left:6px;">Recommended</span></div>
                                <div style="font-size:26px;font-weight:700;margin:8px 0;">Full Team CLM</div>
                                <p class="muted" style="font-size:13px;">Everything needed for legal, finance, and procurement collaboration.</p>
                                <ul class="plan-list">
                                    <li>&#10003; All 5 RBAC roles &amp; email invitations</li>
                                    <li>&#10003; Approval queues &amp; e-signature requests</li>
                                    <li>&#10003; Branded Excel (.xlsx) &amp; full-text search</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-primary btn-block lp-go-register">Create team workspace</button>
                        </div>
                        <div class="plan-card">
                            <div>
                                <div class="fw-600">Enterprise Ready</div>
                                <div style="font-size:26px;font-weight:700;margin:8px 0;">Dedicated Controls</div>
                                <p class="muted" style="font-size:13px;">For regulated organizations requiring cryptographic auditability.</p>
                                <ul class="plan-list">
                                    <li>&#10003; SHA-256 tamper-evident audit verification</li>
                                    <li>&#10003; Cloudflare R2 / S3 object storage support</li>
                                    <li>&#10003; Optional Ollama AI &amp; n8n webhook hooks</li>
                                </ul>
                            </div>
                            <button type="button" class="btn btn-secondary btn-block lp-go-login">Explore live demo</button>
                        </div>
                    </div>
                </section>

                <section class="landing-section" id="sec-faq">
                    <div class="section-kicker">FAQ</div>
                    <h2 class="section-heading">Common questions</h2>
                    <div class="faq-list" style="margin-top:20px;">
                        <details class="faq-item" open>
                            <summary>How is company data isolated between workspaces?</summary>
                            <p>Every workspace gets a unique company ID enforced in the signed JWT and every PostgreSQL query, repository filter, and file storage key. Cross-tenant requests always return 404.</p>
                        </details>
                        <details class="faq-item">
                            <summary>Which document formats are supported for upload and comparison?</summary>
                            <p>Signatory supports PDF, DOCX, TXT, and Markdown files up to 25 MB, extracting text on upload via Apache PDFBox and Apache POI for instant comparison and full-text search.</p>
                        </details>
                        <details class="faq-item">
                            <summary>How does the tamper-evident audit trail work?</summary>
                            <p>Every audit entry links to the previous entry's SHA-256 digest (<code>prev_hash</code> &rarr; <code>entry_hash</code>). Administrators and Legal Managers can verify the entire chain anytime in Audit Logs.</p>
                        </details>
                        <details class="faq-item">
                            <summary>Can we test the app right away without setting up SMTP or Ollama?</summary>
                            <p>Yes. When SMTP is disabled, emails log safely to console and <code>storage/mail-outbox.log</code>, and the Signatory Assistant gracefully explains when Ollama is not yet configured.</p>
                        </details>
                    </div>
                </section>
            </main>

            <footer class="landing-footer">
                <div class="landing-container footer-inner">
                    <div>
                        <img src="/assets/logo.svg" alt="Signatory" height="28">
                        <div class="muted" style="font-size:12.5px;margin-top:6px;">Every agreement. Every obligation. Always in control.</div>
                    </div>
                    <div style="display:flex;gap:16px;font-size:13px;color:var(--text-secondary);flex-wrap:wrap;">
                        <a href="#login" id="ft-login">Sign in</a>
                        <a href="#register" id="ft-register">Create workspace</a>
                        <a href="#features" data-scroll="sec-features">Features</a>
                        <a href="#faq" data-scroll="sec-faq">FAQ</a>
                    </div>
                </div>
            </footer>
        </div>
    `;

    root.querySelectorAll('[data-scroll]').forEach(a => {
        a.addEventListener('click', (e) => {
            e.preventDefault();
            document.getElementById(a.dataset.scroll)?.scrollIntoView({ behavior: 'smooth' });
        });
    });

    const goLogin = () => onNavigateAuth('login');
    const goRegister = () => onNavigateAuth('register');

    document.getElementById('lp-login-btn')?.addEventListener('click', goLogin);
    document.getElementById('hero-demo-btn')?.addEventListener('click', goLogin);
    document.getElementById('lp-start-btn')?.addEventListener('click', goRegister);
    document.getElementById('hero-start-btn')?.addEventListener('click', goRegister);
    document.getElementById('ft-login')?.addEventListener('click', (e) => { e.preventDefault(); goLogin(); });
    document.getElementById('ft-register')?.addEventListener('click', (e) => { e.preventDefault(); goRegister(); });
    root.querySelectorAll('.lp-go-register').forEach(b => b.addEventListener('click', goRegister));
    root.querySelectorAll('.lp-go-login').forEach(b => b.addEventListener('click', goLogin));
}
