import { api } from '../api.js';
import { esc, fmtCompactMoney, fmtDate, fmtDateTime, fmtMoney, statusPill, debounce } from '../utils.js';
import { renderKpiStrip } from '../components/kpiStrip.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderRenewalsPage(container, { session, onOpenContract }) {
    const user = session?.user || {};
    const canRenew = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(user.role);
    const canSweep = ['ADMIN', 'LEGAL_MANAGER'].includes(user.role);
    const currency = session?.company?.defaultCurrency || 'USD';
    const state = { window: 'ALL', query: '', page: 0, size: 15 };

    const load = async () => {
        const params = new URLSearchParams({ window: state.window, page: String(state.page), size: String(state.size) });
        if (state.query) params.set('query', state.query);
        const [renRes, alertRes] = await Promise.all([
            api.get(`/api/v1/renewals?${params.toString()}`),
            api.get('/api/v1/renewals/alerts').catch(() => ({ data: [] }))
        ]);
        render(renRes.data, alertRes.data || []);
    };

    const render = (bundle, alerts) => {
        const s = bundle.stats;
        const page = bundle.renewals;

        const kpis = renderKpiStrip([
            { dot: 'dot-amber', label: 'Due in 30 days', value: String(s.within30Days), unit: 'immediate window', win: '30', segments: [{ cls: 'seg-amber', pct: 100 }], foot: [] },
            { dot: 'dot-blue', label: 'Due in 90 days', value: String(s.within90Days), unit: fmtCompactMoney(s.valueAtRenewal90, currency), win: '90', segments: [{ cls: 'seg-blue', pct: 100 }], foot: [] },
            { dot: 'dot-red', label: 'In notice period', value: String(s.inNoticePeriod), unit: 'action window open', win: 'NOTICE', segments: [{ cls: 'seg-red', pct: 100 }], foot: [] },
            { dot: 'dot-red', label: 'Expired', value: String(s.expiredCount), unit: 'past expiry date', win: 'EXPIRED', segments: [{ cls: 'seg-red', pct: 100 }], foot: [] },
            { dot: 'dot-green', label: 'Tracked total', value: String(page.totalElements), unit: 'with renewal/expiry dates', win: 'ALL', segments: [{ cls: 'seg-green', pct: 100 }], foot: [] }
        ], (item) => {
            state.window = item.win;
            state.page = 0;
            load();
        });

        container.innerHTML = `
            <div class="breadcrumb"><span>Lifecycle</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Renewals &amp; Expiry</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Renewal &amp; expiry tracking</h1>
                    <p class="page-subtitle">Monitor contract expiry dates, notice period deadlines, and trigger timely renewals.</p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="ren-export-xlsx-btn">Export Excel</button>
                    ${canSweep ? `<button type="button" class="btn btn-secondary" id="ren-sweep-btn">Run reminder check</button>` : ''}
                </div>
            </div>

            <div id="ren-kpi-mount">${kpis.html}</div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${[
                            ['ALL', 'All tracked'],
                            ['30', 'Next 30 days'],
                            ['60', 'Next 60 days'],
                            ['90', 'Next 90 days'],
                            ['NOTICE', 'Notice active'],
                            ['EXPIRED', 'Expired']
                        ].map(([w, lbl]) => `
                            <button type="button" class="filter-pill ${state.window === w ? 'active' : ''}" data-win="${w}">${lbl}</button>
                        `).join('')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="ren-search" value="${esc(state.query)}" placeholder="Search contract or counterparty">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Contract</th>
                                <th>Counterparty</th>
                                <th>Value</th>
                                <th>Renewal Type</th>
                                <th>Notice Deadline</th>
                                <th>Expiry / Renewal</th>
                                <th>Timeline</th>
                                <th>Status</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(r => {
                                const daysTxt = r.daysRemaining < 0 ? `${Math.abs(r.daysRemaining)}d overdue` : `${r.daysRemaining}d left`;
                                return `
                                    <tr>
                                        <td>
                                            <div class="fw-500">${esc(r.title)}</div>
                                            <div class="muted" style="font-size:12px;">${esc(r.contractNumber)} &middot; ${esc(r.ownerName)}</div>
                                        </td>
                                        <td class="text-secondary">${esc(r.counterpartyName)}</td>
                                        <td class="tabular">${fmtMoney(r.contractValue, r.currency)}</td>
                                        <td><span class="pill pill-gray">${esc(r.renewalType.replace(/_/g, ' '))}</span></td>
                                        <td class="tabular text-secondary">${fmtDate(r.noticeDeadline)} (${r.noticePeriodDays}d)</td>
                                        <td class="tabular fw-500">${fmtDate(r.renewalDate || r.expiryDate)}</td>
                                        <td class="tabular ${r.daysRemaining < 0 ? 'text-red fw-600' : r.daysRemaining <= 30 ? 'text-amber fw-600' : 'text-secondary'}">${daysTxt}</td>
                                        <td>${statusPill(r.status)}</td>
                                        <td style="text-align:right;white-space:nowrap;">
                                            <button type="button" class="btn btn-secondary btn-sm ren-open-btn" data-cid="${esc(r.contractId)}">Open</button>
                                            ${canRenew ? `<button type="button" class="btn btn-primary btn-sm ren-renew-btn" data-cid="${esc(r.contractId)}" data-title="${esc(r.title)}" data-val="${esc(r.contractValue)}">Renew</button>` : ''}
                                        </td>
                                    </tr>
                                `;
                            }).join('') : `<tr><td colspan="9"><div class="empty-state"><h3>No renewals in this window</h3><p>Contracts with expiry or renewal dates will appear here.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="ren-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="ren-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>

            <section class="card" style="margin-top:18px;">
                <div class="section-head" style="margin-bottom:12px;">
                    <div>
                        <h2 style="margin:0;font-size:15px;">Renewal &amp; Expiry Alert History (90 / 60 / 30 / 7d)</h2>
                        <p class="muted" style="margin:2px 0 0;font-size:12.5px;">Idempotent automated reminders with Admin escalation at 7 days or unacknowledged notices.</p>
                    </div>
                    <span class="pill pill-gray tabular">${alerts.length} alerts</span>
                </div>
                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr><th>Contract</th><th>Window</th><th>Recipient</th><th>Target Date</th><th>Status</th><th>Sent</th><th></th></tr>
                        </thead>
                        <tbody>
                            ${alerts.length ? alerts.map(a => `
                                <tr>
                                    <td>
                                        <div class="fw-500">${esc(a.contractTitle)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(a.contractNumber)}${a.ackNote ? ` &middot; "${esc(a.ackNote)}"` : ''}</div>
                                    </td>
                                    <td>
                                        <span class="pill ${a.reminderWindowDays <= 7 ? 'pill-red' : 'pill-amber'} tabular">${a.reminderWindowDays}d</span>
                                        ${a.escalationLevel > 0 ? `<span class="pill pill-red" style="margin-left:4px;font-size:10.5px;">ESCALATED</span>` : ''}
                                    </td>
                                    <td class="text-secondary">${esc(a.recipientEmail)}</td>
                                    <td class="tabular">${fmtDate(a.targetDate)}</td>
                                    <td>
                                        ${statusPill(a.status)}
                                        ${a.snoozedUntil ? `<div class="muted" style="font-size:11px;">Until ${fmtDate(a.snoozedUntil)}</div>` : ''}
                                    </td>
                                    <td class="tabular muted" style="font-size:12px;">${fmtDateTime(a.sentAt)}</td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        ${user.role !== 'VIEWER' && a.status !== 'ACKNOWLEDGED' ? `
                                            <button type="button" class="btn btn-secondary btn-sm ren-ack-btn" data-aid="${esc(a.id)}">Acknowledge</button>
                                            <button type="button" class="btn btn-ghost btn-sm ren-snooze-btn" data-aid="${esc(a.id)}">Snooze 7d</button>
                                        ` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="7"><div class="empty-state"><p>No automated renewal alerts have fired yet. Use "Run reminder check" to evaluate active expiries.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>
            </section>
        `;

        kpis.bind(document.getElementById('ren-kpi-mount'));
        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => { state.window = b.dataset.win; state.page = 0; load(); }));
        document.getElementById('ren-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.page = 0; load(); }, 260));
        document.getElementById('ren-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('ren-next')?.addEventListener('click', () => { state.page += 1; load(); });
        document.getElementById('ren-export-xlsx-btn')?.addEventListener('click', async () => {
            const p = new URLSearchParams({ window: state.window });
            if (state.query) p.set('query', state.query);
            try {
                await api.download(`/api/v1/renewals/export.xlsx?${p.toString()}`, 'signatory-renewals-report.xlsx');
                showToast('Excel report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('ren-sweep-btn')?.addEventListener('click', async () => {
            try {
                const res = await api.post('/api/v1/renewals/run-checks');
                showToast(res.message, 'success');
                load();
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        container.querySelectorAll('.ren-open-btn').forEach(b => b.addEventListener('click', () => onOpenContract(b.dataset.cid)));
        container.querySelectorAll('.ren-renew-btn').forEach(b => b.addEventListener('click', () => openRenewModal(b.dataset)));
        container.querySelectorAll('.ren-ack-btn').forEach(b => b.addEventListener('click', async () => {
            await api.post(`/api/v1/renewals/alerts/${b.dataset.aid}/acknowledge`, { note: 'Acknowledged in Renewals centre' });
            showToast('Alert acknowledged', 'success');
            load();
        }));
        container.querySelectorAll('.ren-snooze-btn').forEach(b => b.addEventListener('click', async () => {
            await api.post(`/api/v1/renewals/alerts/${b.dataset.aid}/snooze`, { snoozeDays: 7, note: 'Snoozed 7 days during renewal review' });
            showToast('Alert snoozed for 7 days', 'success');
            load();
        }));
    };

    const openRenewModal = (ds) => {
        const nextYear = new Date();
        nextYear.setFullYear(nextYear.getFullYear() + 1);
        const defaultExp = nextYear.toISOString().slice(0, 10);

        openModal({
            title: `Renew agreement · ${ds.title}`,
            maxWidth: '460px',
            bodyHtml: `
                <form id="renew-form" class="form-grid">
                    <div class="form-field">
                        <label class="form-label">New effective date</label>
                        <input type="date" name="newEffectiveDate" class="input" value="${new Date().toISOString().slice(0, 10)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">New expiry date *</label>
                        <input type="date" name="newExpiryDate" class="input" required value="${defaultExp}">
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Updated contract value</label>
                        <input type="number" step="0.01" min="0" name="newContractValue" class="input" value="${esc(ds.val || 0)}">
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="ren-cancel">Cancel</button>
                <button type="submit" form="renew-form" class="btn btn-primary">Confirm renewal</button>
            `,
            onMount() {
                document.getElementById('ren-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('renew-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post(`/api/v1/renewals/${ds.cid}/renew`, {
                            newEffectiveDate: fd.get('newEffectiveDate') || null,
                            newExpiryDate: fd.get('newExpiryDate'),
                            newRenewalDate: fd.get('newExpiryDate'),
                            newContractValue: Number(fd.get('newContractValue') || 0)
                        });
                        showToast('Contract renewed', 'success');
                        closeOverlay();
                        load();
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });
            }
        });
    };

    await load();
}
