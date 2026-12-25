import { api } from '../api.js';
import { esc, fmtCompactMoney, fmtShortDate, initials, statusPill } from '../utils.js';
import { renderKpiStrip } from '../components/kpiStrip.js';
import { renderActivityChart } from '../components/chart.js';
import { showToast } from '../components/toast.js';

export async function renderDashboardPage(container, { session, onNavigate, onOpenContract, onCalloutUpdate }) {
    const firstName = (session?.user?.fullName || 'there').split(/\s+/)[0];
    const role = session?.user?.role || 'VIEWER';
    const currency = session?.company?.defaultCurrency || 'USD';

    const roleHomeConfig = (kpisData) => {
        switch (role) {
            case 'ADMIN':
                return {
                    badge: 'Workspace Administrator',
                    title: 'Governance, portfolio oversight & escalation control',
                    desc: `${kpisData.pendingApprovalCount} approval(s) pending, ${kpisData.expiringSoonCount} upcoming renewal(s), and ${kpisData.overdueObligationsCount} overdue obligation(s).`,
                    actions: [
                        { label: 'Approval SLA queue', route: 'approvals', cls: 'btn-primary' },
                        { label: 'Risk & analytics', route: 'analytics', cls: 'btn-secondary' },
                        { label: 'Team & governance', route: 'settings', cls: 'btn-secondary' }
                    ]
                };
            case 'LEGAL_MANAGER':
                return {
                    badge: 'Legal Manager',
                    title: 'Standardize clauses, templates & pre-signature risk review',
                    desc: 'Manage approved playbook clauses, launch contracts from templates, and verify completion certificates.',
                    actions: [
                        { label: 'Templates & clauses', route: 'templates', cls: 'btn-primary' },
                        { label: 'Compare versions', route: 'compare', cls: 'btn-secondary' },
                        { label: 'E-Signatures', route: 'signatures', cls: 'btn-secondary' }
                    ]
                };
            case 'APPROVER':
                return {
                    badge: 'Approver Desk',
                    title: `${kpisData.pendingApprovalCount} agreement(s) awaiting workspace sign-off`,
                    desc: `Workspace approval SLA sits at ${kpisData.approvalOnTimePercent}% on time. Review assigned items before escalation.`,
                    actions: [
                        { label: 'Review my queue', route: 'approvals', cls: 'btn-primary' },
                        { label: 'Renewal calendar', route: 'renewals', cls: 'btn-secondary' }
                    ]
                };
            case 'EMPLOYEE':
                return {
                    badge: 'Commercial & Procurement',
                    title: 'Draft agreements & track assigned deliverables',
                    desc: `${kpisData.dueThisWeekTotal} scheduled item(s) due this week across your workspace agreements.`,
                    actions: [
                        { label: 'Contract register', route: 'contracts', cls: 'btn-primary' },
                        { label: 'My obligations', route: 'obligations', cls: 'btn-secondary' },
                        { label: 'Use template', route: 'templates', cls: 'btn-secondary' }
                    ]
                };
            default:
                return {
                    badge: 'Read-only Auditor',
                    title: 'Executive visibility across contracts, obligations & reports',
                    desc: 'Inspect executed agreements, export compliance packs, and track obligation progress.',
                    actions: [
                        { label: 'Browse register', route: 'contracts', cls: 'btn-primary' },
                        { label: 'View reports', route: 'analytics', cls: 'btn-secondary' }
                    ]
                };
        }
    };

    container.innerHTML = `
        <div class="page-header">
            <div>
                <h1 class="page-title">Welcome back, ${esc(firstName)}!</h1>
            </div>
            <div class="header-actions">
                <button type="button" class="btn btn-secondary" id="dash-export-btn">Export CSV</button>
                <button type="button" class="btn btn-secondary" id="dash-export-xlsx-btn">Export Excel</button>
            </div>
        </div>
        <div class="kpi-strip">${Array.from({ length: 5 }).map(() => `<div class="kpi-card skeleton" style="height:106px;"></div>`).join('')}</div>
        <div class="dash-grid-mid">
            <div class="card skeleton" style="height:310px;"></div>
            <div class="card skeleton" style="height:310px;"></div>
        </div>
    `;

    document.getElementById('dash-export-btn')?.addEventListener('click', async () => {
        try {
            await api.download('/api/v1/analytics/export.csv', 'signatory-contracts.csv');
            showToast('Contracts exported', 'success');
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    try {
        const res = await api.get('/api/v1/dashboard');
        const d = res.data;
        if (onCalloutUpdate) onCalloutUpdate(d.urgentCallout);

        const k = d.kpis;
        const dueDenom = Math.max(1, k.dueThisWeekTotal);
        const obDenom = Math.max(1, k.totalObligationsCount);
        const ctrDenom = Math.max(1, k.totalContractsCount);
        const appDenom = Math.max(1, k.approvedCount + k.pendingApprovalCount);

        const kpis = renderKpiStrip([
            {
                dot: 'dot-amber',
                label: 'Due this week',
                value: String(k.dueThisWeekTotal),
                unit: 'items scheduled',
                route: 'obligations',
                segments: [
                    { cls: 'seg-red', pct: (k.dueThisWeekOverdue / dueDenom) * 100 },
                    { cls: 'seg-blue', pct: (k.dueThisWeekOnTrack / dueDenom) * 100 }
                ],
                foot: [
                    { dot: 'dot-red', text: `${k.dueThisWeekOverdue} overdue` },
                    { dot: 'dot-blue', text: `${k.dueThisWeekOnTrack} on track` }
                ]
            },
            {
                dot: 'dot-green',
                label: 'Approved on time',
                value: `${k.approvalOnTimePercent}%`,
                unit: 'approval SLA',
                route: 'approvals',
                segments: [
                    { cls: 'seg-blue', pct: (k.approvedCount / appDenom) * 100 },
                    { cls: 'seg-amber', pct: (k.pendingApprovalCount / appDenom) * 100 }
                ],
                foot: [
                    { dot: 'dot-blue', text: `${k.approvedCount} approved` },
                    { dot: 'dot-amber', text: `${k.pendingApprovalCount} pending` }
                ]
            },
            {
                dot: 'dot-blue',
                label: 'Active contracts',
                value: String(k.activeContractsCount),
                unit: `of ${k.totalContractsCount} live (${fmtCompactMoney(k.activePortfolioValue, currency)})`,
                route: 'contracts',
                segments: [
                    { cls: 'seg-blue', pct: (k.activeContractsCount / ctrDenom) * 100 },
                    { cls: 'seg-gray', pct: ((k.totalContractsCount - k.activeContractsCount) / ctrDenom) * 100 }
                ],
                foot: [
                    { dot: 'dot-blue', text: `${k.activeContractsCount} active` },
                    { dot: 'dot-gray', text: `${k.expiringSoonCount} expiring soon` }
                ]
            },
            {
                dot: 'dot-amber',
                label: 'Obligations open',
                value: String(k.openObligationsCount),
                unit: `of ${k.totalObligationsCount} total`,
                route: 'obligations',
                segments: [
                    { cls: 'seg-blue', pct: (k.completedObligationsCount / obDenom) * 100 },
                    { cls: 'seg-amber', pct: (k.openObligationsCount / obDenom) * 100 }
                ],
                foot: [
                    { dot: 'dot-blue', text: `${k.completedObligationsCount} completed` },
                    { dot: 'dot-amber', text: `${k.openObligationsCount} open` }
                ]
            },
            {
                dot: 'dot-red',
                label: 'Attention needed',
                value: String(k.attentionCount),
                unit: k.oldestOverdueDays > 0 ? `oldest ${k.oldestOverdueDays}d overdue` : 'all current',
                route: 'renewals',
                segments: [
                    { cls: 'seg-blue', pct: k.attentionCount === 0 ? 100 : 65 },
                    { cls: 'seg-red', pct: k.attentionCount === 0 ? 0 : 35 }
                ],
                foot: [
                    { dot: 'dot-amber', text: `${k.expiredCount} expired` },
                    { dot: 'dot-red', text: `${k.overdueObligationsCount} overdue` }
                ]
            }
        ], (item) => onNavigate(item.route));

        const ob = d.obligations;
        const obTotal = Math.max(1, ob.completedCount + ob.outstandingCount);
        const completedBarPct = (ob.completedCount / obTotal) * 100;
        const outstandingBarPct = (ob.outstandingCount / obTotal) * 100;
        const maxDayCount = Math.max(1, ...(ob.dailyProgress || []).map(x => Number(x.count || 0)));
        const roleHome = roleHomeConfig(k);

        container.innerHTML = `
            <div class="page-header">
                <div>
                    <h1 class="page-title">Welcome back, ${esc(firstName)}!</h1>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="dash-export-btn">Export CSV</button>
                    <button type="button" class="btn btn-secondary" id="dash-export-xlsx-btn">Export Excel</button>
                </div>
            </div>

            <div class="card" style="margin-bottom:14px;display:flex;justify-content:space-between;align-items:center;gap:14px;flex-wrap:wrap;padding:14px 18px;">
                <div>
                    <div style="display:flex;align-items:center;gap:8px;margin-bottom:4px;">
                        <span class="pill pill-gray" style="font-size:11px;">${esc(roleHome.badge)}</span>
                        <span class="fw-600" style="font-size:13.5px;">${esc(roleHome.title)}</span>
                    </div>
                    <div class="muted" style="font-size:12.5px;">${esc(roleHome.desc)}</div>
                </div>
                <div style="display:flex;gap:8px;flex-wrap:wrap;">
                    ${roleHome.actions.map(a => `<button type="button" class="btn ${a.cls} btn-sm dash-role-act" data-route="${esc(a.route)}">${esc(a.label)}</button>`).join('')}
                </div>
            </div>

            <div id="dash-kpi-mount">${kpis.html}</div>

            <div class="dash-grid-mid">
                <section class="card">
                    <div class="card-header">
                        <h2 class="card-title">Obligations &amp; renewals timeline</h2>
                        <button type="button" class="btn btn-secondary btn-sm" id="dash-refresh-btn">Refresh</button>
                    </div>
                    <div class="chart-box" id="dash-chart-box"></div>
                    <div class="info-banner" style="margin-top:12px;">
                        <div class="info-banner-title">Lifecycle summary</div>
                        <div>${esc(d.operationalNote)}</div>
                    </div>
                </section>

                <section class="card">
                    <div class="card-header">
                        <h2 class="card-title">Due this week</h2>
                        <div class="search-input-wrap">
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                            <input type="search" class="input search-input" id="due-week-filter" placeholder="Search" style="min-width:150px;">
                        </div>
                    </div>
                    <div id="due-week-list"></div>
                </section>
            </div>

            <div class="dash-grid-bot">
                <section class="card">
                    <div class="card-header">
                        <span class="card-kicker">Outstanding obligations</span>
                        <button type="button" class="btn btn-ghost btn-sm" id="open-ob-btn">View all</button>
                    </div>
                    <div style="display:flex;align-items:baseline;justify-content:space-between;margin-bottom:8px;">
                        <span class="muted" style="font-size:12.5px;">Completion rate</span>
                        <span class="muted tabular" style="font-size:12.5px;"><strong>${ob.completedCount}</strong> of ${ob.completedCount + ob.outstandingCount} obligations</span>
                    </div>
                    <div style="display:flex;align-items:center;gap:10px;margin-bottom:14px;">
                        <span style="font-size:28px;font-weight:600;letter-spacing:-0.02em;" class="tabular">${ob.completionPercent}%</span>
                        <span class="pill pill-green tabular">+${ob.completedThisWeek} this week</span>
                    </div>
                    <div style="display:flex;justify-content:space-between;font-size:12px;margin-bottom:6px;">
                        <span class="kpi-foot-item"><span class="status-dot dot-blue"></span>Completed <strong>${ob.completedCount}</strong></span>
                        <span class="kpi-foot-item"><span class="status-dot dot-red"></span>Outstanding <strong>${ob.outstandingCount}</strong></span>
                    </div>
                    <div class="kpi-bar" style="height:6px;margin-bottom:14px;">
                        <div class="kpi-bar-seg seg-blue" style="width:${completedBarPct}%"></div>
                        <div class="kpi-bar-seg seg-red" style="width:${outstandingBarPct}%"></div>
                    </div>
                    <div style="display:flex;justify-content:space-between;align-items:center;font-size:12px;margin-bottom:14px;padding-bottom:12px;border-bottom:1px solid var(--border-subtle);flex-wrap:wrap;gap:6px;">
                        <span class="muted">Still open with</span>
                        <div style="display:flex;gap:10px;flex-wrap:wrap;">
                            ${(ob.topAssignees || []).length ? ob.topAssignees.map(a => `
                                <span class="owner-cell"><span class="avatar">${esc(initials(a.fullName))}</span><span>${esc(a.fullName.split(' ')[0])} <strong>${a.count}</strong></span></span>
                            `).join('') : '<span class="muted">None</span>'}
                        </div>
                    </div>
                    <div style="display:flex;justify-content:space-between;font-size:12.5px;margin-bottom:10px;">
                        <span class="fw-600">Completed recently</span>
                        <span class="muted tabular">${ob.completedThisWeek} done &middot; ${ob.outstandingCount} to go</span>
                    </div>
                    ${(ob.dailyProgress || []).map(day => `
                        <div class="mini-bar-row">
                            <span class="${day.isToday ? 'fw-600' : 'muted'}">${esc(day.label)}</span>
                            <div class="mini-track"><div class="mini-fill" style="width:${Math.round((day.count / maxDayCount) * 100)}%"></div></div>
                            <span class="tabular" style="text-align:right;font-weight:500;">${day.count}</span>
                        </div>
                    `).join('')}
                </section>

                <section class="card">
                    <div class="card-header">
                        <span class="card-kicker">Deadlines &middot; ${d.deadlines.length} items, soonest first</span>
                        <button type="button" class="btn btn-secondary btn-sm" id="open-renewals-btn">Renewal calendar</button>
                    </div>
                    <div class="table-wrap">
                        <table class="table">
                            <thead>
                                <tr>
                                    <th>Item</th>
                                    <th>Owner</th>
                                    <th>Due</th>
                                    <th>Status</th>
                                    <th></th>
                                </tr>
                            </thead>
                            <tbody>
                                ${d.deadlines.length ? d.deadlines.map(row => `
                                    <tr>
                                        <td class="fw-500">${esc(row.title)}</td>
                                        <td><span class="owner-cell"><span class="avatar">${esc(initials(row.ownerName))}</span><span>${esc(row.ownerName)}</span></span></td>
                                        <td class="tabular muted">${fmtShortDate(row.dueDate)}</td>
                                        <td>${statusPill(row.status === 'Overdue' || row.daysDelta < 0 ? 'OVERDUE' : row.status === 'Waiting approval' ? 'PENDING' : 'ACTIVE')}</td>
                                        <td style="text-align:right;">
                                            <button type="button" class="btn btn-secondary btn-sm open-deadline-btn" data-cid="${esc(row.contractId)}">Open</button>
                                        </td>
                                    </tr>
                                `).join('') : `<tr><td colspan="5" class="muted" style="text-align:center;padding:24px;">No upcoming deadlines. Create a contract to start tracking.</td></tr>`}
                            </tbody>
                        </table>
                    </div>
                </section>
            </div>
        `;

        kpis.bind(document.getElementById('dash-kpi-mount'));
        renderActivityChart(document.getElementById('dash-chart-box'), d.activitySeries);

        const renderDueList = (filterText = '') => {
            const q = filterText.trim().toLowerCase();
            const list = (d.dueThisWeek || []).filter(item =>
                !q || item.title.toLowerCase().includes(q) || item.ownerName.toLowerCase().includes(q)
            );
            const box = document.getElementById('due-week-list');
            if (!box) return;
            if (!list.length) {
                box.innerHTML = `<div class="muted" style="padding:20px 0;text-align:center;">No matching items due.</div>`;
                return;
            }
            box.innerHTML = `
                <table class="table">
                    <thead><tr><th>Agreement / Task</th><th>Owner</th></tr></thead>
                    <tbody>
                        ${list.map(item => `
                            <tr class="due-row-btn" data-cid="${esc(item.contractId)}" style="cursor:pointer;">
                                <td class="fw-500">${esc(item.title)}</td>
                                <td><span class="owner-cell"><span class="avatar">${esc(initials(item.ownerName))}</span><span>${esc(item.ownerName)}</span></span></td>
                            </tr>
                        `).join('')}
                    </tbody>
                </table>
            `;
            box.querySelectorAll('.due-row-btn').forEach(el => {
                el.addEventListener('click', () => onOpenContract(el.dataset.cid));
            });
        };

        renderDueList();
        document.getElementById('due-week-filter')?.addEventListener('input', (e) => renderDueList(e.target.value));
        document.getElementById('dash-refresh-btn')?.addEventListener('click', () => renderDashboardPage(container, { session, onNavigate, onOpenContract, onCalloutUpdate }));
        document.getElementById('open-ob-btn')?.addEventListener('click', () => onNavigate('obligations'));
        document.getElementById('open-renewals-btn')?.addEventListener('click', () => onNavigate('renewals'));
        document.getElementById('dash-export-btn')?.addEventListener('click', async () => {
            try {
                await api.download('/api/v1/analytics/export.csv', 'signatory-contracts-export.csv');
                showToast('Contracts CSV exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('dash-export-xlsx-btn')?.addEventListener('click', async () => {
            try {
                await api.download('/api/v1/analytics/export.xlsx', 'signatory-contracts-report.xlsx');
                showToast('Excel report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        container.querySelectorAll('.open-deadline-btn').forEach(btn => {
            btn.addEventListener('click', () => onOpenContract(btn.dataset.cid));
        });
        container.querySelectorAll('.dash-role-act').forEach(btn => {
            btn.addEventListener('click', () => onNavigate(btn.dataset.route));
        });
    } catch (err) {
        container.innerHTML = `<div class="card"><div class="text-red">${esc(err.message)}</div></div>`;
    }
}
