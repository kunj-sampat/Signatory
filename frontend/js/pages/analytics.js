import { api } from '../api.js';
import { esc, fmtCompactMoney, statusPill } from '../utils.js';
import { showToast } from '../components/toast.js';

export async function renderAnalyticsPage(container, { session, onOpenContract }) {
    const currency = session?.company?.defaultCurrency || 'USD';
    container.innerHTML = `<div class="boot-loader"><div class="spinner"></div><span>Generating analytics report...</span></div>`;

    try {
        const [res, riskRes] = await Promise.all([
            api.get('/api/v1/analytics'),
            api.get('/api/v1/analytics/risk-dashboard').catch(() => ({ data: null }))
        ]);
        const r = res.data;
        const rk = riskRes.data;

        const maxStatusVal = Math.max(1, ...(r.contractsByStatus || []).map(x => Number(x.totalValue || 0)));
        const maxTypeVal = Math.max(1, ...(r.contractsByType || []).map(x => Number(x.totalValue || 0)));
        const maxMonthVal = Math.max(1, ...(r.expiryForecast || []).map(x => Number(x.totalValue || 0)));

        container.innerHTML = `
            <div class="breadcrumb"><span>Workspace</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Reports &amp; Analytics</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Analytics &amp; reports</h1>
                    <p class="page-subtitle">Portfolio value distribution, renewal exposure forecast, and obligation compliance metrics.</p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="rep-export-btn">Export CSV</button>
                    <button type="button" class="btn btn-primary" id="rep-export-xlsx-btn">Export Excel Report</button>
                </div>
            </div>

            ${rk ? `
                <section class="card" style="margin-bottom:14px;">
                    <div class="card-header">
                        <div>
                            <span class="card-kicker">Risk Intelligence</span>
                            <h2 class="card-title" style="margin-top:2px;">Portfolio risk &amp; exposure posture</h2>
                        </div>
                        <span class="pill ${rk.riskIndex >= 60 ? 'pill-red' : rk.riskIndex >= 30 ? 'pill-amber' : 'pill-green'} tabular">
                            Risk Index: ${rk.riskIndex}/100
                        </span>
                    </div>
                    <div class="kpi-strip" style="margin-bottom:14px;">
                        <div class="kpi-card">
                            <div class="kpi-label"><span class="status-dot dot-amber"></span>Expiring (No Plan)</div>
                            <div class="kpi-value-row"><span class="kpi-number tabular">${rk.expiringWithoutRenewalPlanCount}</span><span class="kpi-unit">next 60d manual</span></div>
                        </div>
                        <div class="kpi-card">
                            <div class="kpi-label"><span class="status-dot dot-red"></span>Overdue Obligations</div>
                            <div class="kpi-value-row"><span class="kpi-number tabular">${rk.overdueObligationsCount}</span><span class="kpi-unit">past due date</span></div>
                        </div>
                        <div class="kpi-card">
                            <div class="kpi-label"><span class="status-dot dot-red"></span>Breached Approval SLAs</div>
                            <div class="kpi-value-row"><span class="kpi-number tabular">${rk.breachedApprovalsCount}</span><span class="kpi-unit">needs sign-off</span></div>
                        </div>
                        <div class="kpi-card">
                            <div class="kpi-label"><span class="status-dot dot-blue"></span>Pending E-Signatures</div>
                            <div class="kpi-value-row"><span class="kpi-number tabular">${rk.pendingSignaturesCount}</span><span class="kpi-unit">awaiting signer</span></div>
                        </div>
                        <div class="kpi-card">
                            <div class="kpi-label"><span class="status-dot dot-amber"></span>High-Risk Items</div>
                            <div class="kpi-value-row"><span class="kpi-number tabular">${rk.highRiskClausesCount + rk.highRiskCounterpartiesCount}</span><span class="kpi-unit">${rk.highRiskClausesCount} clauses &middot; ${rk.highRiskCounterpartiesCount} vendors</span></div>
                        </div>
                    </div>

                    <div class="grid-2">
                        <div>
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Expiring without renewal plan</div>
                            ${(rk.expiringContracts || []).length ? rk.expiringContracts.map(ec => `
                                <div style="display:flex;justify-content:space-between;align-items:center;padding:6px 0;border-bottom:1px solid var(--border-subtle);font-size:13px;">
                                    <div>
                                        <span class="fw-500">${esc(ec.title)}</span>
                                        <div class="muted" style="font-size:11.5px;">${esc(ec.contractNumber)} &middot; ${esc(ec.counterpartyName)} &middot; Due ${esc(ec.targetDate || '—')}</div>
                                    </div>
                                    ${onOpenContract ? `<button type="button" class="btn btn-secondary btn-sm rk-open-ctr" data-cid="${esc(ec.id)}">Review</button>` : ''}
                                </div>
                            `).join('') : '<div class="muted" style="font-size:12.5px;">All expiring contracts are covered.</div>'}
                        </div>
                        <div>
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Overdue obligations &amp; pending signatures</div>
                            ${[
                                ...(rk.overdueObligations || []).map(o => ({ cid: o.contractId, title: o.title, meta: `Obligation · ${o.contractNumber} · Due ${o.dueDate}`, badge: o.priority })),
                                ...(rk.pendingSignatures || []).map(s => ({ cid: s.contractId, title: `Signature: ${s.signerName}`, meta: `${s.contractNumber} · ${s.signerEmail}`, badge: 'PENDING' }))
                            ].slice(0, 6).map(item => `
                                <div style="display:flex;justify-content:space-between;align-items:center;padding:6px 0;border-bottom:1px solid var(--border-subtle);font-size:13px;">
                                    <div>
                                        <span class="fw-500">${esc(item.title)}</span> ${statusPill(item.badge)}
                                        <div class="muted" style="font-size:11.5px;">${esc(item.meta)}</div>
                                    </div>
                                    ${onOpenContract ? `<button type="button" class="btn btn-secondary btn-sm rk-open-ctr" data-cid="${esc(item.cid)}">Open</button>` : ''}
                                </div>
                            `).join('') || '<div class="muted" style="font-size:12.5px;">No overdue obligations or pending signatures.</div>'}
                        </div>
                    </div>
                </section>
            ` : ''}

            <div class="grid-2" style="margin-bottom:14px;">
                <section class="card">
                    <div class="card-header"><h2 class="card-title">Contract portfolio by status</h2></div>
                    ${(r.contractsByStatus || []).length ? r.contractsByStatus.map(s => `
                        <div style="margin-bottom:12px;">
                            <div style="display:flex;justify-content:space-between;font-size:13px;margin-bottom:4px;">
                                <span>${statusPill(s.label)}</span>
                                <span class="tabular fw-500">${s.count} contracts &middot; ${fmtCompactMoney(s.totalValue, currency)}</span>
                            </div>
                            <div class="mini-track"><div class="mini-fill" style="width:${Math.max(4, Math.round((Number(s.totalValue || 0) / maxStatusVal) * 100))}%"></div></div>
                        </div>
                    `).join('') : '<div class="muted">No contracts recorded yet.</div>'}
                </section>

                <section class="card">
                    <div class="card-header"><h2 class="card-title">Value by agreement type</h2></div>
                    ${(r.contractsByType || []).length ? r.contractsByType.map(t => `
                        <div style="margin-bottom:12px;">
                            <div style="display:flex;justify-content:space-between;font-size:13px;margin-bottom:4px;">
                                <span class="fw-500">${esc(t.label.replace(/_/g, ' '))}</span>
                                <span class="tabular text-secondary">${t.count} &middot; ${fmtCompactMoney(t.totalValue, currency)}</span>
                            </div>
                            <div class="mini-track"><div class="mini-fill green" style="width:${Math.max(4, Math.round((Number(t.totalValue || 0) / maxTypeVal) * 100))}%"></div></div>
                        </div>
                    `).join('') : '<div class="muted">No active agreements.</div>'}
                </section>
            </div>

            <div class="grid-2" style="margin-bottom:14px;">
                <section class="card">
                    <div class="card-header"><h2 class="card-title">6-month renewal &amp; expiry exposure</h2></div>
                    ${(r.expiryForecast || []).map(m => `
                        <div style="margin-bottom:12px;">
                            <div style="display:flex;justify-content:space-between;font-size:13px;margin-bottom:4px;">
                                <span class="fw-500">${esc(m.monthLabel)}</span>
                                <span class="tabular text-secondary">${m.contractCount} contracts &middot; ${fmtCompactMoney(m.totalValue, currency)}</span>
                            </div>
                            <div class="mini-track"><div class="mini-fill amber" style="width:${m.contractCount > 0 ? Math.max(6, Math.round((Number(m.totalValue || 0) / maxMonthVal) * 100)) : 0}%"></div></div>
                        </div>
                    `).join('')}
                </section>

                <section class="card">
                    <div class="card-header"><h2 class="card-title">Obligation compliance by priority</h2></div>
                    ${(r.obligationsByPriority || []).length ? `
                        <table class="table">
                            <thead><tr><th>Priority</th><th>Total</th><th>Completed</th><th>Overdue</th></tr></thead>
                            <tbody>
                                ${r.obligationsByPriority.map(o => `
                                    <tr>
                                        <td>${statusPill(o.priority)}</td>
                                        <td class="tabular">${o.totalCount}</td>
                                        <td class="tabular text-green fw-500">${o.completedCount}</td>
                                        <td class="tabular ${o.overdueCount > 0 ? 'text-red fw-600' : 'muted'}">${o.overdueCount}</td>
                                    </tr>
                                `).join('')}
                            </tbody>
                        </table>
                    ` : '<div class="muted">No obligations recorded yet.</div>'}
                </section>
            </div>

            <section class="card">
                <div class="card-header"><h2 class="card-title">Top counterparties by contract value</h2></div>
                <div class="table-wrap">
                    <table class="table">
                        <thead><tr><th>Counterparty</th><th>Type</th><th>Risk</th><th>Live Contracts</th><th>Total Value</th></tr></thead>
                        <tbody>
                            ${(r.topCounterparties || []).length ? r.topCounterparties.map(cp => `
                                <tr>
                                    <td class="fw-500">${esc(cp.name)}</td>
                                    <td><span class="pill pill-gray">${esc(cp.type)}</span></td>
                                    <td>${statusPill(cp.riskRating)}</td>
                                    <td class="tabular">${cp.contractCount}</td>
                                    <td class="tabular fw-600">${fmtCompactMoney(cp.totalValue, currency)}</td>
                                </tr>
                            `).join('') : `<tr><td colspan="5" class="muted" style="text-align:center;padding:20px;">No counterparty contract value recorded yet.</td></tr>`}
                        </tbody>
                    </table>
                </div>
            </section>
        `;

        document.getElementById('rep-export-btn')?.addEventListener('click', async () => {
            try {
                await api.download('/api/v1/analytics/export.csv', 'signatory-contracts-export.csv');
                showToast('CSV exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('rep-export-xlsx-btn')?.addEventListener('click', async () => {
            try {
                await api.download('/api/v1/analytics/report.xlsx', 'signatory-analytics-report.xlsx');
                showToast('Excel analytics report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        container.querySelectorAll('.rk-open-ctr').forEach(btn => {
            btn.addEventListener('click', () => onOpenContract && onOpenContract(btn.dataset.cid));
        });
    } catch (err) {
        container.innerHTML = `<div class="card text-red">${esc(err.message)}</div>`;
    }
}
