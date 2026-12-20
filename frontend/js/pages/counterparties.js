import { api } from '../api.js';
import { esc, fmtCompactMoney, fmtDate, fmtDateTime, fmtMoney, statusPill, debounce } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderCounterpartiesPage(container, { session, onOpenContract, initialCounterpartyId = null }) {
    const canEdit = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(session?.user?.role);
    const currency = session?.company?.defaultCurrency || 'USD';
    const state = { type: '', query: '', page: 0, size: 15, activeWorkspaceId: initialCounterpartyId };

    const load = async () => {
        if (state.activeWorkspaceId) {
            await loadWorkspace(state.activeWorkspaceId);
            return;
        }
        const params = new URLSearchParams({ page: String(state.page), size: String(state.size) });
        if (state.type) params.set('type', state.type);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/counterparties?${params.toString()}`);
        renderList(res.data);
    };

    const loadWorkspace = async (cpId) => {
        container.innerHTML = `<div class="boot-loader"><div class="spinner"></div><span>Loading counterparty workspace...</span></div>`;
        try {
            const res = await api.get(`/api/v1/counterparties/${cpId}/workspace`);
            renderWorkspace(res.data);
        } catch (err) {
            container.innerHTML = `<div class="card text-red">${esc(err.message)}</div>`;
        }
    };

    const renderList = (page) => {
        container.innerHTML = `
            <div class="breadcrumb"><span>Workspace</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Counterparties</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Counterparties</h1>
                    <p class="page-subtitle">Manage clients, suppliers, vendors, and strategic partners across your agreements.</p>
                </div>
                <div class="header-actions">
                    ${canEdit ? `<button type="button" class="btn btn-primary" id="cp-add-btn">+ Add counterparty</button>` : ''}
                </div>
            </div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${['', 'CLIENT', 'SUPPLIER', 'VENDOR', 'PARTNER'].map(t => `
                            <button type="button" class="filter-pill ${state.type === t ? 'active' : ''}" data-type="${t}">
                                ${t ? t.charAt(0) + t.slice(1).toLowerCase() + 's' : 'All'}
                            </button>
                        `).join('')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="cp-search" value="${esc(state.query)}" placeholder="Search counterparties or contacts">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Organization</th>
                                <th>Type</th>
                                <th>Primary Contact</th>
                                <th>Contracts</th>
                                <th>Portfolio Value</th>
                                <th>Risk</th>
                                <th>Status</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(cp => `
                                <tr>
                                    <td>
                                        <button type="button" class="btn btn-ghost btn-sm cp-open-ws-btn" data-id="${esc(cp.id)}" style="padding:0;font-weight:600;color:var(--text-primary);text-align:left;">
                                            ${esc(cp.name)}
                                        </button>
                                        <div class="muted" style="font-size:12px;">${esc(cp.country || '—')}</div>
                                    </td>
                                    <td><span class="pill pill-gray">${esc(cp.type)}</span></td>
                                    <td>
                                        <div>${esc(cp.primaryContactName || '—')}</div>
                                        <div class="muted" style="font-size:12px;">${esc(cp.primaryContactEmail || '')}</div>
                                    </td>
                                    <td class="tabular">${cp.contractCount}</td>
                                    <td class="tabular">${fmtCompactMoney(cp.totalValue, currency)}</td>
                                    <td>${statusPill(cp.riskRating)}</td>
                                    <td>${statusPill(cp.status)}</td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        <button type="button" class="btn btn-secondary btn-sm cp-open-ws-btn" data-id="${esc(cp.id)}">View 360&deg;</button>
                                        ${canEdit ? `<button type="button" class="btn btn-ghost btn-sm cp-edit-btn" data-id="${esc(cp.id)}">Edit</button>` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="8"><div class="empty-state"><h3>No counterparties yet</h3><p>Add clients, suppliers, or vendors to link them to contracts.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="cp-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="cp-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => { state.type = b.dataset.type; state.page = 0; load(); }));
        document.getElementById('cp-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.page = 0; load(); }, 260));
        document.getElementById('cp-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('cp-next')?.addEventListener('click', () => { state.page += 1; load(); });
        document.getElementById('cp-add-btn')?.addEventListener('click', () => openCpModal(null));
        container.querySelectorAll('.cp-open-ws-btn').forEach(b => b.addEventListener('click', () => {
            state.activeWorkspaceId = b.dataset.id;
            load();
        }));
        container.querySelectorAll('.cp-edit-btn').forEach(b => b.addEventListener('click', async () => {
            const res = await api.get(`/api/v1/counterparties/${b.dataset.id}`);
            openCpModal(res.data);
        }));
    };

    const renderWorkspace = (ws) => {
        const cp = ws.counterparty;
        const risk = ws.riskIndicators || {};
        const totalsTxt = (ws.totalsByCurrency || []).length
            ? ws.totalsByCurrency.map(t => `${fmtCompactMoney(t.totalValue, t.currency)} (${t.currency})`).join(' · ')
            : fmtCompactMoney(0, currency);

        container.innerHTML = `
            <div class="breadcrumb">
                <button type="button" class="btn btn-ghost btn-sm" id="cp-back-btn" style="padding:0 4px;">&larr; Counterparties</button>
                <span>/</span>
                <span class="fw-500" style="color:var(--text-primary);">${esc(cp.name)}</span>
            </div>
            <div class="page-header">
                <div>
                    <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap;">
                        <h1 class="page-title">${esc(cp.name)}</h1>
                        <span class="pill pill-gray">${esc(cp.type)}</span>
                        ${statusPill(cp.status)}
                        ${statusPill(risk.overallRiskLevel || cp.riskRating)}
                    </div>
                    <p class="page-subtitle">
                        ${esc(cp.primaryContactName || 'No primary contact')}
                        ${cp.primaryContactEmail ? ` &middot; ${esc(cp.primaryContactEmail)}` : ''}
                        ${cp.country ? ` &middot; ${esc(cp.country)}` : ''}
                    </p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="cp-ws-list-btn">All counterparties</button>
                    ${canEdit ? `<button type="button" class="btn btn-primary" id="cp-ws-edit-btn">Edit profile</button>` : ''}
                </div>
            </div>

            <div class="kpi-strip" style="margin-bottom:18px;">
                <div class="kpi-card">
                    <div class="kpi-head"><span class="kpi-label"><span class="status-dot dot-blue"></span>Portfolio value</span></div>
                    <div class="kpi-value-row"><span class="kpi-value tabular" style="font-size:19px;">${esc(totalsTxt)}</span></div>
                    <div class="kpi-foot">${ws.contracts.length} total agreement(s)</div>
                </div>
                <div class="kpi-card">
                    <div class="kpi-head"><span class="kpi-label"><span class="status-dot dot-amber"></span>Open obligations</span></div>
                    <div class="kpi-value-row"><span class="kpi-value tabular">${ws.openObligations.length}</span></div>
                    <div class="kpi-foot ${risk.overdueObligationsCount > 0 ? 'text-red' : ''}">${risk.overdueObligationsCount || 0} overdue</div>
                </div>
                <div class="kpi-card">
                    <div class="kpi-head"><span class="kpi-label"><span class="status-dot dot-red"></span>Expiring (90d)</span></div>
                    <div class="kpi-value-row"><span class="kpi-value tabular">${ws.expiringSoonContracts.length}</span></div>
                    <div class="kpi-foot">${risk.expiringWithoutRenewalPlanCount || 0} missing renewal plan</div>
                </div>
                <div class="kpi-card">
                    <div class="kpi-head"><span class="kpi-label"><span class="status-dot dot-green"></span>Pending signatures</span></div>
                    <div class="kpi-value-row"><span class="kpi-value tabular">${risk.unsignedPendingCount || 0}</span></div>
                    <div class="kpi-foot">Computed risk: ${esc(risk.overallRiskLevel || 'LOW')}</div>
                </div>
            </div>

            ${(risk.alerts || []).length ? `
                <div class="info-banner" style="margin-bottom:18px;border-color:#fde68a;background:#fffbeb;color:#92400e;">
                    <strong>Risk indicators:</strong> ${risk.alerts.map(a => esc(a)).join(' &bull; ')}
                </div>
            ` : ''}

            <div class="dashboard-grid" style="margin-bottom:18px;">
                <section class="card">
                    <div class="section-head" style="margin-bottom:12px;">
                        <h2 style="margin:0;font-size:15px;">Contracts with ${esc(cp.name)}</h2>
                        <span class="pill pill-gray tabular">${ws.contracts.length}</span>
                    </div>
                    <div class="table-wrap">
                        <table class="table">
                            <thead>
                                <tr><th>Agreement</th><th>Value</th><th>Expiry / Renewal</th><th>Status</th><th></th></tr>
                            </thead>
                            <tbody>
                                ${ws.contracts.length ? ws.contracts.map(c => `
                                    <tr>
                                        <td>
                                            <div class="fw-500">${esc(c.title)}</div>
                                            <div class="muted" style="font-size:12px;">${esc(c.contractNumber)} &middot; ${esc(c.contractType)}${c.pendingSignatureCount > 0 ? ` &middot; <span class="text-amber">${c.pendingSignatureCount} unsigned</span>` : ''}</div>
                                        </td>
                                        <td class="tabular">${fmtMoney(c.contractValue, c.currency)}</td>
                                        <td class="tabular text-secondary">${fmtDate(c.renewalDate || c.expiryDate)}</td>
                                        <td>${statusPill(c.status)}</td>
                                        <td style="text-align:right;"><button type="button" class="btn btn-secondary btn-sm cp-open-ctr" data-cid="${esc(c.id)}">Open</button></td>
                                    </tr>
                                `).join('') : `<tr><td colspan="5"><div class="empty-state"><p>No contracts linked to this counterparty yet.</p></div></td></tr>`}
                            </tbody>
                        </table>
                    </div>
                </section>

                <section class="card">
                    <div class="section-head" style="margin-bottom:12px;">
                        <h2 style="margin:0;font-size:15px;">Open Obligations</h2>
                        <span class="pill pill-gray tabular">${ws.openObligations.length}</span>
                    </div>
                    ${ws.openObligations.length ? ws.openObligations.map(o => `
                        <div style="padding:10px 0;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:8px;">
                            <div>
                                <div class="fw-500">${esc(o.title)}</div>
                                <div class="muted" style="font-size:12px;">${esc(o.contractNumber)} &middot; ${esc(o.assignedToName)} &middot; Due ${fmtDate(o.dueDate)}</div>
                            </div>
                            ${statusPill(o.status)}
                        </div>
                    `).join('') : `<div class="muted" style="font-size:13px;">No open obligations across linked contracts.</div>`}
                </section>
            </div>

            <section class="card">
                <div class="section-head" style="margin-bottom:12px;">
                    <h2 style="margin:0;font-size:15px;">Counterparty Activity &amp; History Timeline</h2>
                    <span class="pill pill-gray tabular">${ws.activityTimeline.length} events</span>
                </div>
                ${ws.activityTimeline.length ? ws.activityTimeline.map(ev => `
                    <div style="padding:9px 0;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;">
                        <div>
                            <span class="pill pill-gray" style="font-size:11px;margin-right:6px;">${esc(ev.action.replace(/_/g, ' '))}</span>
                            <span class="fw-500">${esc(ev.entityLabel || ev.entityType)}</span>
                            <span class="muted" style="font-size:12px;"> &middot; by ${esc(ev.actorName || 'System')}</span>
                        </div>
                        <span class="muted tabular" style="font-size:12px;">${fmtDateTime(ev.createdAt)}</span>
                    </div>
                `).join('') : `<div class="muted" style="font-size:13px;">No audit activity recorded yet.</div>`}
            </section>
        `;

        const goBack = () => { state.activeWorkspaceId = null; load(); };
        document.getElementById('cp-back-btn')?.addEventListener('click', goBack);
        document.getElementById('cp-ws-list-btn')?.addEventListener('click', goBack);
        document.getElementById('cp-ws-edit-btn')?.addEventListener('click', () => openCpModal(cp));
        container.querySelectorAll('.cp-open-ctr').forEach(b => b.addEventListener('click', () => onOpenContract && onOpenContract(b.dataset.cid)));
    };

    const openCpModal = (cp) => {
        const d = cp || {};
        openModal({
            title: d.id ? `Edit ${d.name}` : 'Add counterparty',
            maxWidth: '620px',
            bodyHtml: `
                <form id="cp-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Organization name *</label>
                        <input name="name" class="input" required maxlength="200" value="${esc(d.name || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Type *</label>
                        <select name="type" class="select">
                            ${['CLIENT', 'SUPPLIER', 'VENDOR', 'PARTNER'].map(t => `<option value="${t}" ${d.type === t ? 'selected' : ''}>${t}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Risk rating</label>
                        <select name="riskRating" class="select">
                            ${['LOW', 'MEDIUM', 'HIGH'].map(r => `<option value="${r}" ${(d.riskRating || 'LOW') === r ? 'selected' : ''}>${r}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Primary contact name</label>
                        <input name="primaryContactName" class="input" value="${esc(d.primaryContactName || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Primary contact email</label>
                        <input type="email" name="primaryContactEmail" class="input" value="${esc(d.primaryContactEmail || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Phone</label>
                        <input name="primaryContactPhone" class="input" value="${esc(d.primaryContactPhone || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Country</label>
                        <input name="country" class="input" value="${esc(d.country || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Registration / Tax ID</label>
                        <input name="registrationNumber" class="input" value="${esc(d.registrationNumber || '')}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Status</label>
                        <select name="status" class="select">
                            <option value="ACTIVE" ${(d.status || 'ACTIVE') === 'ACTIVE' ? 'selected' : ''}>ACTIVE</option>
                            <option value="INACTIVE" ${d.status === 'INACTIVE' ? 'selected' : ''}>INACTIVE</option>
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Notes</label>
                        <textarea name="notes" class="textarea" rows="2">${esc(d.notes || '')}</textarea>
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="cp-cancel">Cancel</button>
                <button type="submit" form="cp-form" class="btn btn-primary">${d.id ? 'Save' : 'Create'}</button>
            `,
            onMount() {
                document.getElementById('cp-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('cp-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    const payload = Object.fromEntries(fd.entries());
                    try {
                        if (d.id) {
                            await api.put(`/api/v1/counterparties/${d.id}`, payload);
                            showToast('Counterparty updated', 'success');
                        } else {
                            await api.post('/api/v1/counterparties', payload);
                            showToast('Counterparty added', 'success');
                        }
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
