import { api } from '../api.js';
import { esc, fmtBytes, fmtCompactMoney, fmtDate, fmtDateTime, fmtMoney, statusPill, debounce } from '../utils.js';
import { renderKpiStrip } from '../components/kpiStrip.js';
import { openDrawer, openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';
import { setChatbotContractContext } from '../components/chatbot.js';

export async function renderContractsPage(container, { session, initialFilters = {}, onNavigateToCompare }) {
    const user = session?.user || {};
    const canEdit = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(user.role);
    const canArchive = ['ADMIN', 'LEGAL_MANAGER'].includes(user.role);
    const currency = session?.company?.defaultCurrency || 'USD';

    const state = {
        status: initialFilters.status || '',
        missingData: Boolean(initialFilters.missingData),
        query: initialFilters.query || '',
        page: 0,
        size: 10
    };

    let abortCtrl = null;

    const load = async () => {
        if (abortCtrl) abortCtrl.abort();
        abortCtrl = new AbortController();

        const params = new URLSearchParams({
            page: String(state.page),
            size: String(state.size),
            sortBy: 'updatedAt',
            sortDir: 'desc'
        });
        if (state.status) params.set('status', state.status);
        if (state.missingData) params.set('missingData', 'true');
        if (state.query) params.set('query', state.query);

        try {
            const res = await api.get(`/api/v1/contracts?${params.toString()}`, { signal: abortCtrl.signal });
            render(res.data);
        } catch (err) {
            if (err.name === 'AbortError') return;
            container.innerHTML = `<div class="card text-red">${esc(err.message)}</div>`;
        }
    };

    const render = (bundle) => {
        const s = bundle.stats;
        const page = bundle.contracts;
        const total = Math.max(1, s.totalActivePortfolio);

        const kpis = renderKpiStrip([
            {
                dot: 'dot-gray',
                label: 'Live contracts',
                value: String(s.totalActivePortfolio),
                unit: `${fmtCompactMoney(s.livePortfolioValue, currency)} in value`,
                filter: { status: '', missingData: false },
                segments: [{ cls: 'seg-gray', pct: 100 }],
                foot: []
            },
            {
                dot: 'dot-blue',
                label: 'Active',
                value: String(s.activeCount),
                unit: `${Math.round((s.activeCount / total) * 100)}% of live`,
                filter: { status: 'ACTIVE', missingData: false },
                segments: [{ cls: 'seg-blue', pct: (s.activeCount / total) * 100 }, { cls: 'seg-gray', pct: 100 - (s.activeCount / total) * 100 }],
                foot: []
            },
            {
                dot: 'dot-amber',
                label: 'Pending approval',
                value: String(s.pendingApprovalCount),
                unit: 'awaiting sign-off',
                filter: { status: 'PENDING_APPROVAL', missingData: false },
                segments: [{ cls: 'seg-amber', pct: (s.pendingApprovalCount / total) * 100 }, { cls: 'seg-gray', pct: 100 - (s.pendingApprovalCount / total) * 100 }],
                foot: []
            },
            {
                dot: 'dot-red',
                label: 'Expiring / Expired',
                value: String(s.expiringSoonCount + s.expiredCount),
                unit: `${s.expiringSoonCount} soon, ${s.expiredCount} expired`,
                filter: { status: 'EXPIRING_SOON', missingData: false },
                segments: [{ cls: 'seg-amber', pct: (s.expiringSoonCount / total) * 100 }, { cls: 'seg-red', pct: (s.expiredCount / total) * 100 }],
                foot: []
            },
            {
                dot: 'dot-red',
                label: 'Missing data',
                value: String(s.missingDataCount),
                unit: 'value or dates blank',
                filter: { status: '', missingData: true },
                segments: [{ cls: 'seg-blue', pct: Math.max(0, 100 - (s.missingDataCount / total) * 100) }, { cls: 'seg-red', pct: (s.missingDataCount / total) * 100 }],
                foot: []
            }
        ], (item) => {
            state.status = item.filter.status;
            state.missingData = item.filter.missingData;
            state.page = 0;
            load();
        });

        const pillBtn = (label, count, active, onData) =>
            `<button type="button" class="filter-pill ${active ? 'active' : ''}" ${onData}>${esc(label)} <span class="filter-pill-count tabular">${count}</span></button>`;

        container.innerHTML = `
            <div class="breadcrumb"><span>Contracts</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Register</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Contract register</h1>
                    <p class="page-subtitle">${s.totalActivePortfolio} live contracts. ${s.activeCount} active, ${s.pendingApprovalCount} awaiting approval, and ${s.missingDataCount} missing key dates or value.</p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="ctr-export-btn">Export CSV</button>
                    <button type="button" class="btn btn-secondary" id="ctr-export-xlsx-btn">Export Excel</button>
                    ${canEdit ? `<button type="button" class="btn btn-primary" id="ctr-add-btn">+ Add contract</button>` : ''}
                </div>
            </div>

            <div id="ctr-kpi-mount">${kpis.html}</div>

            <section class="card">
                <div class="card-header" style="margin-bottom:10px;">
                    <span class="card-kicker">Contracts</span>
                </div>

                <div class="toolbar">
                    <div class="filter-pills">
                        ${pillBtn('All', s.totalActivePortfolio, !state.status && !state.missingData, 'data-filter-status="" data-missing="0"')}
                        ${pillBtn('Active', s.activeCount, state.status === 'ACTIVE', 'data-filter-status="ACTIVE" data-missing="0"')}
                        ${pillBtn('Pending approval', s.pendingApprovalCount, state.status === 'PENDING_APPROVAL', 'data-filter-status="PENDING_APPROVAL" data-missing="0"')}
                        ${pillBtn('Expiring soon', s.expiringSoonCount, state.status === 'EXPIRING_SOON', 'data-filter-status="EXPIRING_SOON" data-missing="0"')}
                        ${pillBtn('Missing data', s.missingDataCount, state.missingData, 'data-filter-status="" data-missing="1"')}
                        ${pillBtn('Archived', s.archivedCount, state.status === 'ARCHIVED', 'data-filter-status="ARCHIVED" data-missing="0"')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="ctr-search-input" value="${esc(state.query)}" placeholder="Search titles, numbers, or document text">
                    </div>
                </div>

                ${s.missingDataCount > 0 ? `
                    <div class="info-banner" style="margin-bottom:14px;">
                        <strong>Attention:</strong> ${s.missingDataCount} contract(s) have no expiry date, counterparty, or contract value recorded. Open any contract to update metadata and enable automated renewal reminders.
                    </div>
                ` : ''}

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Contract</th>
                                <th>Counterparty</th>
                                <th>Value</th>
                                <th>Status</th>
                                <th>Signed / Effective</th>
                                <th>Renewal / Expiry</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(c => `
                                <tr>
                                    <td>
                                        <div class="fw-500">${esc(c.title)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(c.contractNumber)} &middot; ${esc(c.contractType.replace(/_/g, ' '))}${c.currentVersionNumber > 0 ? ` &middot; v${c.currentVersionNumber}` : ''}</div>
                                    </td>
                                    <td class="text-secondary">${esc(c.counterpartyName)}</td>
                                    <td class="tabular">${c.contractValue > 0 ? fmtMoney(c.contractValue, c.currency) : '<span class="muted">—</span>'}</td>
                                    <td>${statusPill(c.status)}</td>
                                    <td class="tabular text-secondary">${fmtDate(c.signedDate || c.effectiveDate)}</td>
                                    <td class="tabular ${c.status === 'EXPIRED' ? 'text-red' : c.status === 'EXPIRING_SOON' ? 'text-amber' : 'text-secondary'}">${fmtDate(c.renewalDate || c.expiryDate)}</td>
                                    <td style="text-align:right;">
                                        <button type="button" class="btn btn-secondary btn-sm open-ctr-btn" data-id="${esc(c.id)}">Open</button>
                                    </td>
                                </tr>
                            `).join('') : `
                                <tr><td colspan="7"><div class="empty-state"><h3>No contracts found</h3><p>Adjust your filters or add a new contract to get started.</p></div></td></tr>
                            `}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="ctr-prev-btn" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="ctr-next-btn" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        kpis.bind(document.getElementById('ctr-kpi-mount'));

        container.querySelectorAll('.filter-pill').forEach(btn => {
            btn.addEventListener('click', () => {
                state.status = btn.dataset.filterStatus || '';
                state.missingData = btn.dataset.missing === '1';
                state.page = 0;
                load();
            });
        });

        const searchEl = document.getElementById('ctr-search-input');
        searchEl?.addEventListener('input', debounce((e) => {
            state.query = e.target.value;
            state.page = 0;
            load();
        }, 280));

        document.getElementById('ctr-prev-btn')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('ctr-next-btn')?.addEventListener('click', () => { state.page += 1; load(); });
        document.getElementById('ctr-add-btn')?.addEventListener('click', () => openContractFormModal(null, load));
        document.getElementById('ctr-export-btn')?.addEventListener('click', async () => {
            try {
                await api.download('/api/v1/analytics/export.csv', 'signatory-contracts-export.csv');
                showToast('CSV exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('ctr-export-xlsx-btn')?.addEventListener('click', async () => {
            const p = new URLSearchParams();
            if (state.status) p.set('status', state.status);
            if (state.missingData) p.set('missingData', 'true');
            if (state.query) p.set('query', state.query);
            try {
                await api.download(`/api/v1/analytics/export.xlsx?${p.toString()}`, 'signatory-contracts-report.xlsx');
                showToast('Excel report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        container.querySelectorAll('.open-ctr-btn').forEach(btn => {
            btn.addEventListener('click', () => openContractDetailDrawer(btn.dataset.id, { canEdit, canArchive, onChanged: load, onNavigateToCompare }));
        });
    };

    container.innerHTML = `<div class="boot-loader"><div class="spinner"></div><span>Loading contracts...</span></div>`;
    await load();
}

export async function openContractFormModal(existingContract, onSaved) {
    const [cpRes, usersRes] = await Promise.all([
        api.getCached('/api/v1/counterparties/options', 60000),
        api.getCached('/api/v1/workspace/users/directory', 60000)
    ]);
    const counterparties = cpRes.data || [];
    const users = usersRes.data || [];
    const c = existingContract || {};

    openModal({
        title: c.id ? `Edit ${c.contractNumber}` : 'Add contract',
        maxWidth: '680px',
        bodyHtml: `
            <form id="contract-upsert-form" class="form-grid">
                <div class="form-field full">
                    <label class="form-label">Contract title *</label>
                    <input name="title" class="input" required maxlength="255" value="${esc(c.title || '')}" placeholder="e.g. Enterprise Cloud Hosting MSA">
                </div>
                <div class="form-field">
                    <label class="form-label">Contract number</label>
                    <input name="contractNumber" class="input" maxlength="60" value="${esc(c.contractNumber || '')}" ${c.id ? 'readonly style="background:var(--bg-subtle);"' : ''} placeholder="Auto-generated if blank">
                </div>
                <div class="form-field">
                    <label class="form-label">Contract type *</label>
                    <select name="contractType" class="select" required>
                        ${['MSA', 'NDA', 'SLA', 'SOW', 'VENDOR_AGREEMENT', 'EMPLOYMENT', 'LEASE', 'PARTNERSHIP', 'OTHER'].map(t =>
                            `<option value="${t}" ${c.contractType === t ? 'selected' : ''}>${t.replace(/_/g, ' ')}</option>`
                        ).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Counterparty</label>
                    <select name="counterpartyId" class="select">
                        <option value="">Unassigned</option>
                        ${counterparties.map(cp => `<option value="${esc(cp.id)}" ${c.counterpartyId === cp.id ? 'selected' : ''}>${esc(cp.name)} (${esc(cp.type)})</option>`).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Contract owner</label>
                    <select name="ownerId" class="select">
                        ${users.map(u => `<option value="${esc(u.id)}" ${c.ownerId === u.id ? 'selected' : ''}>${esc(u.fullName)}</option>`).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Contract value *</label>
                    <input type="number" step="0.01" min="0" name="contractValue" class="input" required value="${esc(c.contractValue ?? 0)}">
                </div>
                <div class="form-field">
                    <label class="form-label">Currency</label>
                    <select name="currency" class="select">
                        ${['USD', 'GBP', 'EUR', 'INR', 'CAD', 'AUD'].map(cur => `<option value="${cur}" ${(c.currency || 'USD') === cur ? 'selected' : ''}>${cur}</option>`).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Status</label>
                    <select name="status" class="select">
                        ${['DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED'].map(st =>
                            `<option value="${st}" ${(c.status || 'DRAFT') === st ? 'selected' : ''}>${st.replace(/_/g, ' ')}</option>`
                        ).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Department</label>
                    <input name="department" class="input" maxlength="100" value="${esc(c.department || '')}" placeholder="Legal, Procurement, IT...">
                </div>
                <div class="form-field">
                    <label class="form-label">Effective date</label>
                    <input type="date" name="effectiveDate" class="input" value="${esc(c.effectiveDate || '')}">
                </div>
                <div class="form-field">
                    <label class="form-label">Expiry date</label>
                    <input type="date" name="expiryDate" class="input" value="${esc(c.expiryDate || '')}">
                </div>
                <div class="form-field">
                    <label class="form-label">Renewal type</label>
                    <select name="renewalType" class="select">
                        ${['MANUAL', 'AUTO_RENEW', 'EVERGREEN', 'NONE'].map(r => `<option value="${r}" ${(c.renewalType || 'MANUAL') === r ? 'selected' : ''}>${r.replace(/_/g, ' ')}</option>`).join('')}
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Notice period (days)</label>
                    <input type="number" min="0" max="365" name="noticePeriodDays" class="input" value="${esc(c.noticePeriodDays ?? 30)}">
                </div>
                <div class="form-field full">
                    <label class="form-label">Summary / key terms</label>
                    <textarea name="summary" class="textarea" rows="3" maxlength="4000">${esc(c.summary || '')}</textarea>
                </div>
                ${!c.id ? `
                    <div class="form-field full">
                        <label class="form-label">Attach initial contract document (PDF, DOCX, TXT, MD — max 25MB)</label>
                        <input type="file" name="file" accept=".pdf,.docx,.txt,.md" class="input">
                    </div>
                ` : ''}
            </form>
        `,
        footerHtml: `
            <button type="button" class="btn btn-secondary" id="ctr-form-cancel">Cancel</button>
            <button type="submit" form="contract-upsert-form" class="btn btn-primary" id="ctr-form-save">${c.id ? 'Save changes' : 'Create contract'}</button>
        `,
        onMount() {
            document.getElementById('ctr-form-cancel')?.addEventListener('click', closeOverlay);
            document.getElementById('contract-upsert-form')?.addEventListener('submit', async (e) => {
                e.preventDefault();
                const btn = document.getElementById('ctr-form-save');
                btn.disabled = true;
                const fd = new FormData(e.target);
                const payload = {
                    contractNumber: fd.get('contractNumber') || null,
                    title: fd.get('title'),
                    counterpartyId: fd.get('counterpartyId') || null,
                    ownerId: fd.get('ownerId') || null,
                    contractType: fd.get('contractType'),
                    status: fd.get('status'),
                    contractValue: Number(fd.get('contractValue') || 0),
                    currency: fd.get('currency'),
                    effectiveDate: fd.get('effectiveDate') || null,
                    expiryDate: fd.get('expiryDate') || null,
                    renewalType: fd.get('renewalType'),
                    noticePeriodDays: Number(fd.get('noticePeriodDays') ?? 30),
                    department: fd.get('department') || null,
                    summary: fd.get('summary') || null,
                    version: c.version ?? null
                };

                try {
                    if (c.id) {
                        await api.put(`/api/v1/contracts/${c.id}`, payload);
                        showToast('Contract updated', 'success');
                    } else {
                        const file = fd.get('file');
                        if (file && file.size > 0) {
                            const mp = new FormData();
                            mp.append('contract', new Blob([JSON.stringify(payload)], { type: 'application/json' }));
                            mp.append('file', file);
                            await api.upload('/api/v1/contracts', mp);
                        } else {
                            await api.post('/api/v1/contracts', payload);
                        }
                        showToast('Contract created', 'success');
                    }
                    closeOverlay();
                    if (onSaved) onSaved();
                } catch (err) {
                    showToast(err.message, 'error');
                } finally {
                    btn.disabled = false;
                }
            });
        }
    });
}

export async function openContractDetailDrawer(contractId, { canEdit = true, canArchive = true, onChanged, onNavigateToCompare } = {}) {
    openDrawer({
        title: 'Loading contract...',
        bodyHtml: `<div class="boot-loader" style="min-height:240px;"><div class="spinner"></div></div>`
    });

    try {
        const [ctrRes, appRes, obRes, sigRes, usersRes] = await Promise.all([
            api.get(`/api/v1/contracts/${contractId}`),
            api.get(`/api/v1/approvals/contracts/${contractId}`),
            api.get(`/api/v1/obligations?contractId=${contractId}&size=50`),
            api.get(`/api/v1/signatures/contracts/${contractId}`),
            api.getCached('/api/v1/workspace/users/directory', 60000)
        ]);

        const c = ctrRes.data;
        setChatbotContractContext(c.id, `${c.contractNumber} — ${c.title}`);
        const appData = appRes.data;
        const obligations = obRes.data?.obligations?.items || [];
        const signatures = sigRes.data || [];
        const users = usersRes.data || [];
        let activeTab = 'overview';

        const openDocPreview = async (versionId = null, fileName = 'Document') => {
            try {
                const path = versionId
                    ? `/api/v1/contracts/${c.id}/versions/${versionId}/preview`
                    : `/api/v1/contracts/${c.id}/preview`;
                const { blob, filename, contentType } = await api.fetchBlob(path);
                const isPdf = contentType.includes('pdf') || filename.toLowerCase().endsWith('.pdf');
                const isText = contentType.startsWith('text/') || /\.(txt|md)$/i.test(filename);
                const blobUrl = URL.createObjectURL(blob);
                let textPreview = '';
                if (isText) {
                    textPreview = await blob.text();
                }

                openModal({
                    title: `Preview · ${filename || fileName}`,
                    maxWidth: '860px',
                    bodyHtml: isPdf
                        ? `<iframe src="${blobUrl}" style="width:100%;height:70vh;border:1px solid var(--border-default);border-radius:var(--radius-md);" title="Document preview"></iframe>`
                        : isText
                            ? `<pre style="margin:0;background:var(--bg-subtle);padding:14px;border-radius:var(--radius-md);max-height:70vh;overflow:auto;white-space:pre-wrap;font-family:ui-monospace,monospace;font-size:12.5px;">${esc(textPreview)}</pre>`
                            : `<div class="empty-state"><h3>Inline preview supports PDF, TXT, and MD files</h3><p>Use Download to view ${esc(filename)} in your desktop editor.</p></div>`,
                    footerHtml: `<button type="button" class="btn btn-secondary" id="prev-back-btn">Back to contract</button>`,
                    onMount() {
                        document.getElementById('prev-back-btn')?.addEventListener('click', () => {
                            URL.revokeObjectURL(blobUrl);
                            openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                        });
                    }
                });
            } catch (err) {
                showToast(err.message, 'error');
            }
        };

        const renderDrawer = () => {
            const titleEl = document.querySelector('.drawer-panel .modal-title');
            const subEl = document.querySelector('.drawer-panel .modal-header .muted');
            if (titleEl) titleEl.textContent = c.title;
            if (subEl) subEl.textContent = `${c.contractNumber} · ${c.counterpartyName}`;

            const body = document.getElementById('overlay-body');
            if (!body) return;

            body.innerHTML = `
                <div style="display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:8px;margin-bottom:14px;">
                    <div style="display:flex;align-items:center;gap:8px;">
                        ${statusPill(c.status)}
                        <span class="pill pill-gray">${esc(c.contractType.replace(/_/g, ' '))}</span>
                        <span class="fw-600 tabular">${fmtMoney(c.contractValue, c.currency)}</span>
                    </div>
                    <div style="display:flex;gap:6px;flex-wrap:wrap;">
                        ${c.currentVersionId ? `<button type="button" class="btn btn-secondary btn-sm" id="drw-preview-btn">Preview v${c.currentVersionNumber}</button>` : ''}
                        ${c.currentVersionId ? `<button type="button" class="btn btn-secondary btn-sm" id="drw-download-btn">Download</button>` : ''}
                        ${canEdit ? `<button type="button" class="btn btn-secondary btn-sm" id="drw-edit-btn">Edit</button>` : ''}
                        ${canArchive && c.status !== 'ARCHIVED' ? `<button type="button" class="btn btn-ghost btn-sm text-red" id="drw-archive-btn">Archive</button>` : ''}
                        ${canArchive && c.status === 'ARCHIVED' ? `<button type="button" class="btn btn-secondary btn-sm" id="drw-restore-btn">Restore</button>` : ''}
                    </div>
                </div>

                <div class="tabs" style="overflow-x:auto;">
                    <button type="button" class="tab-btn ${activeTab === 'overview' ? 'active' : ''}" data-tab="overview">Overview</button>
                    <button type="button" class="tab-btn ${activeTab === 'versions' ? 'active' : ''}" data-tab="versions">Versions (${c.versions.length})</button>
                    <button type="button" class="tab-btn ${activeTab === 'approvals' ? 'active' : ''}" data-tab="approvals">Approvals (${appData.approvals.length})</button>
                    <button type="button" class="tab-btn ${activeTab === 'signatures' ? 'active' : ''}" data-tab="signatures">Signatures (${signatures.length})</button>
                    <button type="button" class="tab-btn ${activeTab === 'obligations' ? 'active' : ''}" data-tab="obligations">Obligations (${obligations.length})</button>
                </div>

                <div id="drw-tab-panel"></div>
            `;

            body.querySelectorAll('.tab-btn').forEach(btn => {
                btn.addEventListener('click', () => { activeTab = btn.dataset.tab; renderTabContent(); body.querySelectorAll('.tab-btn').forEach(b => b.classList.toggle('active', b.dataset.tab === activeTab)); });
            });

            document.getElementById('drw-preview-btn')?.addEventListener('click', () => openDocPreview(null, c.contractNumber));

            document.getElementById('drw-download-btn')?.addEventListener('click', async () => {
                try {
                    await api.download(`/api/v1/contracts/${c.id}/download`, `${c.contractNumber}.pdf`);
                } catch (err) {
                    showToast(err.message, 'error');
                }
            });

            document.getElementById('drw-edit-btn')?.addEventListener('click', () => {
                openContractFormModal(c, () => {
                    if (onChanged) onChanged();
                    openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                });
            });

            document.getElementById('drw-archive-btn')?.addEventListener('click', async () => {
                await api.post(`/api/v1/contracts/${c.id}/archive`);
                showToast('Contract archived');
                closeOverlay();
                if (onChanged) onChanged();
            });

            document.getElementById('drw-restore-btn')?.addEventListener('click', async () => {
                await api.post(`/api/v1/contracts/${c.id}/restore`);
                showToast('Contract restored', 'success');
                closeOverlay();
                if (onChanged) onChanged();
            });

            renderTabContent();
        };

        const renderTabContent = () => {
            const panel = document.getElementById('drw-tab-panel');
            if (!panel) return;

            if (activeTab === 'overview') {
                panel.innerHTML = `
                    <div class="form-grid" style="margin-bottom:18px;">
                        <div><div class="muted" style="font-size:12px;">Counterparty</div><div class="fw-500">${esc(c.counterpartyName)}</div></div>
                        <div><div class="muted" style="font-size:12px;">Owner</div><div class="fw-500">${esc(c.ownerName)}</div></div>
                        <div><div class="muted" style="font-size:12px;">Effective Date</div><div class="tabular">${fmtDate(c.effectiveDate)}</div></div>
                        <div><div class="muted" style="font-size:12px;">Expiry Date</div><div class="tabular">${fmtDate(c.expiryDate)}</div></div>
                        <div><div class="muted" style="font-size:12px;">Renewal Date</div><div class="tabular">${fmtDate(c.renewalDate)}</div></div>
                        <div><div class="muted" style="font-size:12px;">Renewal &amp; Notice</div><div>${esc(c.renewalType.replace(/_/g, ' '))} &middot; ${c.noticePeriodDays}d notice</div></div>
                        <div><div class="muted" style="font-size:12px;">Department</div><div>${esc(c.department || '—')}</div></div>
                        <div><div class="muted" style="font-size:12px;">Signed Date</div><div class="tabular">${fmtDate(c.signedDate)}</div></div>
                    </div>
                    <div>
                        <div class="muted" style="font-size:12px;margin-bottom:4px;">Summary &amp; Key Terms</div>
                        <div style="background:var(--bg-subtle);border-radius:var(--radius-md);padding:12px;font-size:13px;white-space:pre-wrap;">${esc(c.summary || 'No summary recorded.')}</div>
                    </div>
                    <div style="margin-top:16px;padding-top:14px;border-top:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;">
                        <span class="muted" style="font-size:12px;">Optional Ollama AI Review (requires AI_ENABLED=true)</span>
                        <button type="button" class="btn btn-secondary btn-sm" id="drw-ai-analyze-btn">Run AI clause check</button>
                    </div>
                    <div id="drw-ai-result" style="margin-top:10px;"></div>
                `;
                document.getElementById('drw-ai-analyze-btn')?.addEventListener('click', async () => {
                    const out = document.getElementById('drw-ai-result');
                    out.innerHTML = `<div class="spinner"></div>`;
                    try {
                        const aiRes = await api.post(`/api/v1/integrations/contracts/${c.id}/analyze`);
                        const r = aiRes.data;
                        out.innerHTML = r.executed
                            ? `<div class="info-banner"><div class="info-banner-title">Ollama (${esc(r.model)})</div><div style="white-space:pre-wrap;">${esc(r.summary)}</div></div>`
                            : `<div class="info-banner">${esc(r.message)}</div>`;
                    } catch (err) {
                        out.innerHTML = `<div class="text-red">${esc(err.message)}</div>`;
                    }
                });
            } else if (activeTab === 'versions') {
                panel.innerHTML = `
                    ${canEdit ? `
                        <form id="upload-version-form" style="border:1px solid var(--border-default);border-radius:var(--radius-md);padding:12px;margin-bottom:14px;">
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Upload new document version</div>
                            <div class="form-grid">
                                <div class="form-field"><input type="file" name="file" required accept=".pdf,.docx,.txt,.md" class="input"></div>
                                <div class="form-field"><input type="text" name="changeSummary" class="input" maxlength="500" placeholder="Summary of changes..."></div>
                            </div>
                            <button type="submit" class="btn btn-primary btn-sm" style="margin-top:8px;">Upload version</button>
                        </form>
                    ` : ''}
                    ${c.versions.length >= 2 && onNavigateToCompare ? `
                        <div style="margin-bottom:12px;display:flex;justify-content:flex-end;">
                            <button type="button" class="btn btn-secondary btn-sm" id="compare-latest-versions-btn">Compare v${c.versions[1].versionNumber} vs v${c.versions[0].versionNumber}</button>
                        </div>
                    ` : ''}
                    ${c.versions.length ? c.versions.map(v => `
                        <div style="display:flex;justify-content:space-between;align-items:center;padding:10px 0;border-bottom:1px solid var(--border-subtle);gap:10px;">
                            <div>
                                <div class="fw-600">Version ${v.versionNumber} &middot; ${esc(v.fileName)}</div>
                                <div class="muted" style="font-size:12px;">${fmtBytes(v.fileSizeBytes)} &middot; Uploaded by ${esc(v.uploadedByName)} &middot; ${fmtDateTime(v.createdAt)}</div>
                                ${v.changeSummary ? `<div style="font-size:12.5px;margin-top:2px;">${esc(v.changeSummary)}</div>` : ''}
                            </div>
                            <div style="display:flex;gap:6px;">
                                <button type="button" class="btn btn-secondary btn-sm prev-ver-btn" data-vid="${esc(v.id)}" data-name="${esc(v.fileName)}">Preview</button>
                                <button type="button" class="btn btn-secondary btn-sm dl-ver-btn" data-vid="${esc(v.id)}" data-name="${esc(v.fileName)}">Download</button>
                            </div>
                        </div>
                    `).join('') : `<div class="empty-state">No document versions uploaded yet.</div>`}
                `;

                document.getElementById('upload-version-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    const file = fd.get('file');
                    const summary = fd.get('changeSummary') || '';
                    const mp = new FormData();
                    mp.append('file', file);
                    try {
                        await api.upload(`/api/v1/contracts/${c.id}/versions?changeSummary=${encodeURIComponent(summary)}`, mp);
                        showToast('New version uploaded', 'success');
                        if (onChanged) onChanged();
                        openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });

                panel.querySelectorAll('.prev-ver-btn').forEach(btn => {
                    btn.addEventListener('click', () => openDocPreview(btn.dataset.vid, btn.dataset.name));
                });

                panel.querySelectorAll('.dl-ver-btn').forEach(btn => {
                    btn.addEventListener('click', () => api.download(`/api/v1/contracts/${c.id}/versions/${btn.dataset.vid}/download`, btn.dataset.name));
                });

                document.getElementById('compare-latest-versions-btn')?.addEventListener('click', () => {
                    closeOverlay();
                    onNavigateToCompare(c.versions[1].id, c.versions[0].id);
                });
            } else if (activeTab === 'approvals') {
                const eligibleApprovers = users.filter(u => ['ADMIN', 'LEGAL_MANAGER', 'APPROVER'].includes(u.role));
                panel.innerHTML = `
                    ${canEdit ? `
                        <form id="assign-approvers-form" style="border:1px solid var(--border-default);border-radius:var(--radius-md);padding:12px;margin-bottom:14px;">
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Request contract approval</div>
                            <div class="form-grid">
                                <div class="form-field">
                                    <label class="form-label">Approver</label>
                                    <select name="approverId" class="select" required>
                                        ${eligibleApprovers.map(u => `<option value="${esc(u.id)}">${esc(u.fullName)} (${esc(u.role)})</option>`).join('')}
                                    </select>
                                </div>
                                <div class="form-field">
                                    <label class="form-label">Due date</label>
                                    <input type="date" name="dueDate" class="input">
                                </div>
                                <div class="form-field full">
                                    <input type="text" name="note" class="input" placeholder="Review note for approver...">
                                </div>
                            </div>
                            <button type="submit" class="btn btn-primary btn-sm" style="margin-top:8px;">Assign approver</button>
                        </form>
                    ` : ''}

                    <div style="margin-bottom:16px;">
                        <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Approval tasks</div>
                        ${appData.approvals.length ? appData.approvals.map(a => `
                            <div style="padding:10px 0;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:10px;">
                                <div>
                                    <div class="fw-500">${esc(a.approverName)} &middot; ${statusPill(a.status)}</div>
                                    <div class="muted" style="font-size:12px;">Due ${fmtDate(a.dueDate)}${a.decisionComment ? ` &middot; "${esc(a.decisionComment)}"` : ''}</div>
                                </div>
                                ${a.status === 'PENDING' && ['ADMIN', 'LEGAL_MANAGER', 'APPROVER'].includes(api.session?.user?.role) ? `
                                    <div style="display:flex;gap:6px;">
                                        <button type="button" class="btn btn-primary btn-sm drw-decide-btn" data-aid="${esc(a.id)}" data-dec="APPROVED">Approve</button>
                                        <button type="button" class="btn btn-secondary btn-sm drw-decide-btn" data-aid="${esc(a.id)}" data-dec="REJECTED">Reject</button>
                                    </div>
                                ` : ''}
                            </div>
                        `).join('') : '<div class="muted">No approvals requested yet.</div>'}
                    </div>

                    <div>
                        <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Approval history &amp; comments</div>
                        <form id="approval-comment-form" style="display:flex;gap:8px;margin-bottom:10px;">
                            <input type="text" name="comment" class="input" required placeholder="Add an approval comment...">
                            <button type="submit" class="btn btn-secondary btn-sm">Post</button>
                        </form>
                        ${appData.history.map(h => `
                            <div style="padding:7px 0;border-bottom:1px solid var(--border-subtle);font-size:12.5px;">
                                <strong>${esc(h.actorName)}</strong> <span class="muted">${esc(h.action.toLowerCase())}</span> &middot; <span class="muted">${fmtDateTime(h.createdAt)}</span>
                                ${h.comment ? `<div style="margin-top:2px;">${esc(h.comment)}</div>` : ''}
                            </div>
                        `).join('')}
                    </div>
                `;

                document.getElementById('assign-approvers-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post(`/api/v1/approvals/contracts/${c.id}/assign`, {
                            approverIds: [fd.get('approverId')],
                            dueDate: fd.get('dueDate') || null,
                            note: fd.get('note') || null
                        });
                        showToast('Approver assigned and notified', 'success');
                        if (onChanged) onChanged();
                        openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });

                panel.querySelectorAll('.drw-decide-btn').forEach(btn => {
                    btn.addEventListener('click', async () => {
                        const dec = btn.dataset.dec;
                        const comment = dec === 'REJECTED'
                            ? window.prompt('Enter rejection reason (required):')
                            : (window.prompt('Optional approval comment:') || '');
                        if (dec === 'REJECTED' && (!comment || !comment.trim())) return;
                        try {
                            await api.post(`/api/v1/approvals/${btn.dataset.aid}/decide`, { decision: dec, comment });
                            showToast(`Contract ${dec.toLowerCase()}`, 'success');
                            if (onChanged) onChanged();
                            openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                        } catch (err) {
                            showToast(err.message, 'error');
                        }
                    });
                });

                document.getElementById('approval-comment-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post(`/api/v1/approvals/contracts/${c.id}/comments`, { comment: fd.get('comment') });
                        openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });
            } else if (activeTab === 'signatures') {
                panel.innerHTML = `
                    ${canEdit ? `
                        <form id="drw-sig-form" style="border:1px solid var(--border-default);border-radius:var(--radius-md);padding:12px;margin-bottom:14px;">
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Request e-signature</div>
                            <div class="form-grid">
                                <div class="form-field"><input name="signerName" class="input" required placeholder="Signer full name"></div>
                                <div class="form-field"><input type="email" name="signerEmail" class="input" required placeholder="signer@company.com"></div>
                            </div>
                            <button type="submit" class="btn btn-primary btn-sm" style="margin-top:8px;">Send signature request</button>
                        </form>
                        <div id="drw-sig-link-box" style="margin-bottom:12px;"></div>
                    ` : ''}
                    ${signatures.length ? signatures.map(s => `
                        <div style="padding:10px 0;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:10px;">
                            <div>
                                <div class="fw-500">${esc(s.signerName)} (${esc(s.signerEmail)}) &middot; ${statusPill(s.status)}</div>
                                <div class="muted" style="font-size:12px;">${s.signedAt ? 'Signed ' + fmtDateTime(s.signedAt) : 'Expires ' + fmtDateTime(s.expiresAt)}${s.signatureNote ? ` &middot; "${esc(s.signatureNote)}"` : ''}</div>
                            </div>
                            ${s.status === 'PENDING' && canEdit ? `<button type="button" class="btn btn-ghost btn-sm text-red drw-cancel-sig" data-sid="${esc(s.id)}">Cancel</button>` : ''}
                        </div>
                    `).join('') : '<div class="muted">No e-signature requests sent for this contract yet.</div>'}
                `;

                document.getElementById('drw-sig-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        const res = await api.post(`/api/v1/signatures/contracts/${c.id}`, {
                            signerName: fd.get('signerName'),
                            signerEmail: fd.get('signerEmail')
                        });
                        showToast('Signature request created', 'success');
                        const previewUrl = res.data?.signingLinkPreview;
                        if (previewUrl) {
                            const box = document.getElementById('drw-sig-link-box');
                            box.innerHTML = `
                                <div class="info-banner" style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;">
                                    <span>Local signing link (SMTP off): <a href="${esc(previewUrl)}" target="_blank" style="text-decoration:underline;">Open signing page</a></span>
                                    <button type="button" class="btn btn-secondary btn-sm" id="copy-sig-link-btn">Copy link</button>
                                </div>
                            `;
                            document.getElementById('copy-sig-link-btn')?.addEventListener('click', () => {
                                navigator.clipboard?.writeText(previewUrl);
                                showToast('Signing link copied', 'success');
                            });
                        } else {
                            openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                        }
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });

                panel.querySelectorAll('.drw-cancel-sig').forEach(btn => {
                    btn.addEventListener('click', async () => {
                        await api.post(`/api/v1/signatures/${btn.dataset.sid}/cancel`);
                        showToast('Signature request cancelled');
                        openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                    });
                });
            } else if (activeTab === 'obligations') {
                panel.innerHTML = `
                    ${canEdit ? `
                        <form id="drw-add-ob-form" style="border:1px solid var(--border-default);border-radius:var(--radius-md);padding:12px;margin-bottom:14px;">
                            <div class="fw-600" style="font-size:13px;margin-bottom:8px;">Add contractual obligation</div>
                            <div class="form-grid">
                                <div class="form-field full"><input name="title" class="input" required placeholder="Obligation title (e.g. Quarterly SLA report)"></div>
                                <div class="form-field">
                                    <select name="assignedTo" class="select">
                                        ${users.map(u => `<option value="${esc(u.id)}">${esc(u.fullName)}</option>`).join('')}
                                    </select>
                                </div>
                                <div class="form-field"><input type="date" name="dueDate" class="input" required></div>
                            </div>
                            <button type="submit" class="btn btn-primary btn-sm" style="margin-top:8px;">Add obligation</button>
                        </form>
                    ` : ''}
                    ${obligations.length ? obligations.map(o => `
                        <div style="padding:10px 0;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;align-items:center;gap:10px;">
                            <div>
                                <div class="fw-500">${esc(o.title)} &middot; ${statusPill(o.status)}</div>
                                <div class="muted" style="font-size:12px;">Assigned to ${esc(o.assignedToName)} &middot; Due ${fmtDate(o.dueDate)} &middot; ${o.progressPercent}%</div>
                            </div>
                            ${o.status !== 'COMPLETED' && api.session?.user?.role !== 'VIEWER' ? `
                                <button type="button" class="btn btn-secondary btn-sm drw-complete-ob" data-oid="${esc(o.id)}">Mark done</button>
                            ` : ''}
                        </div>
                    `).join('') : '<div class="muted">No obligations assigned to this contract yet.</div>'}
                `;

                document.getElementById('drw-add-ob-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post('/api/v1/obligations', {
                            contractId: c.id,
                            title: fd.get('title'),
                            assignedTo: fd.get('assignedTo'),
                            dueDate: fd.get('dueDate')
                        });
                        showToast('Obligation added', 'success');
                        openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });

                panel.querySelectorAll('.drw-complete-ob').forEach(btn => {
                    btn.addEventListener('click', async () => {
                        try {
                            await api.put(`/api/v1/obligations/${btn.dataset.oid}`, { status: 'COMPLETED', progressPercent: 100 });
                            showToast('Obligation completed', 'success');
                            openContractDetailDrawer(c.id, { canEdit, canArchive, onChanged, onNavigateToCompare });
                        } catch (err) {
                            showToast(err.message, 'error');
                        }
                    });
                });
            }
        };

        renderDrawer();
    } catch (err) {
        document.getElementById('overlay-body').innerHTML = `<div class="text-red">${esc(err.message)}</div>`;
    }
}
