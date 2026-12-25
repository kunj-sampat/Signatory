import { api } from '../api.js';
import { esc, fmtDate, initials, statusPill, debounce } from '../utils.js';
import { renderKpiStrip } from '../components/kpiStrip.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderObligationsPage(container, { session, onOpenContract }) {
    const user = session?.user || {};
    const canCreate = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(user.role);
    const canUpdate = user.role !== 'VIEWER';
    const state = { status: '', mineOnly: false, query: '', page: 0, size: 15 };

    const load = async () => {
        const params = new URLSearchParams({
            page: String(state.page),
            size: String(state.size),
            mineOnly: String(state.mineOnly)
        });
        if (state.status) params.set('status', state.status);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/obligations?${params.toString()}`);
        render(res.data);
    };

    const render = (bundle) => {
        const s = bundle.stats;
        const page = bundle.obligations;
        const total = Math.max(1, s.totalCount);

        const kpis = renderKpiStrip([
            { dot: 'dot-gray', label: 'Total obligations', value: String(s.totalCount), unit: 'tracked', status: '', segments: [{ cls: 'seg-gray', pct: 100 }], foot: [] },
            { dot: 'dot-blue', label: 'Due this week', value: String(s.dueThisWeekCount), unit: 'next 7 days', status: 'OPEN', segments: [{ cls: 'seg-blue', pct: (s.dueThisWeekCount / total) * 100 }], foot: [] },
            { dot: 'dot-amber', label: 'On track', value: String(s.onTrackCount), unit: 'open / in progress', status: 'IN_PROGRESS', segments: [{ cls: 'seg-amber', pct: (s.onTrackCount / total) * 100 }], foot: [] },
            { dot: 'dot-red', label: 'Overdue', value: String(s.overdueCount), unit: 'past deadline', status: 'OVERDUE', segments: [{ cls: 'seg-red', pct: (s.overdueCount / total) * 100 }], foot: [] },
            { dot: 'dot-green', label: 'Completed', value: String(s.completedCount), unit: `${Math.round((s.completedCount / total) * 100)}% done`, status: 'COMPLETED', segments: [{ cls: 'seg-green', pct: (s.completedCount / total) * 100 }], foot: [] }
        ], (item) => {
            state.status = item.status;
            state.page = 0;
            load();
        });

        container.innerHTML = `
            <div class="breadcrumb"><span>Lifecycle</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Obligations</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Obligation tracker</h1>
                    <p class="page-subtitle">Assign contractual deliverables, monitor completion progress, and catch overdue commitments early.</p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="ob-export-xlsx-btn">Export Excel</button>
                    ${canCreate ? `<button type="button" class="btn btn-primary" id="ob-add-btn">+ Add obligation</button>` : ''}
                </div>
            </div>

            <div id="ob-kpi-mount">${kpis.html}</div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        <button type="button" class="filter-pill ${!state.status && !state.mineOnly ? 'active' : ''}" data-st="" data-mine="0">All</button>
                        <button type="button" class="filter-pill ${state.mineOnly ? 'active' : ''}" data-st="" data-mine="1">Assigned to me</button>
                        <button type="button" class="filter-pill ${state.status === 'OVERDUE' ? 'active' : ''}" data-st="OVERDUE" data-mine="0">Overdue</button>
                        <button type="button" class="filter-pill ${state.status === 'OPEN' ? 'active' : ''}" data-st="OPEN" data-mine="0">Open</button>
                        <button type="button" class="filter-pill ${state.status === 'IN_PROGRESS' ? 'active' : ''}" data-st="IN_PROGRESS" data-mine="0">In progress</button>
                        <button type="button" class="filter-pill ${state.status === 'COMPLETED' ? 'active' : ''}" data-st="COMPLETED" data-mine="0">Completed</button>
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="ob-search" value="${esc(state.query)}" placeholder="Search obligation or contract">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Obligation</th>
                                <th>Contract</th>
                                <th>Assignee</th>
                                <th>Due date</th>
                                <th>Priority</th>
                                <th>Progress</th>
                                <th>Status</th>
                                <th>Evidence</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(o => `
                                <tr>
                                    <td>
                                        <div class="fw-500">${esc(o.title)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(o.obligationType)}</div>
                                    </td>
                                    <td>
                                        <a href="#" class="ob-ctr-link fw-500" data-cid="${esc(o.contractId)}">${esc(o.contractTitle)}</a>
                                        <div class="muted" style="font-size:12px;">${esc(o.contractNumber)}</div>
                                    </td>
                                    <td><span class="owner-cell"><span class="avatar">${esc(initials(o.assignedToName))}</span><span>${esc(o.assignedToName)}</span></span></td>
                                    <td class="tabular ${o.status === 'OVERDUE' ? 'text-red fw-500' : 'text-secondary'}">${fmtDate(o.dueDate)}</td>
                                    <td>${statusPill(o.priority)}</td>
                                    <td class="tabular" style="min-width:90px;">
                                        <div style="display:flex;align-items:center;gap:6px;">
                                            <div class="mini-track" style="flex:1;"><div class="mini-fill ${o.status === 'COMPLETED' ? 'green' : ''}" style="width:${o.progressPercent}%"></div></div>
                                            <span style="font-size:12px;">${o.progressPercent}%</span>
                                        </div>
                                    </td>
                                    <td>${statusPill(o.status)}</td>
                                    <td style="white-space:nowrap;">
                                        ${o.evidenceFileName ? `<button type="button" class="btn btn-ghost btn-sm ob-ev-dl-btn" data-id="${esc(o.id)}" data-name="${esc(o.evidenceFileName)}" style="color:var(--accent-blue);padding:2px 6px;">${esc(o.evidenceFileName.length > 18 ? o.evidenceFileName.slice(0, 15) + '…' : o.evidenceFileName)}</button>` : '<span class="muted" style="font-size:12px;">—</span>'}
                                        ${canUpdate ? `<button type="button" class="btn btn-secondary btn-sm ob-ev-up-btn" data-id="${esc(o.id)}" style="margin-left:4px;">${o.evidenceFileName ? 'Replace' : 'Upload'}</button>` : ''}
                                    </td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        ${canUpdate ? `<button type="button" class="btn btn-secondary btn-sm ob-upd-btn" data-id="${esc(o.id)}" data-status="${esc(o.status)}" data-prog="${o.progressPercent}" data-title="${esc(o.title)}">Update</button>` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="9"><div class="empty-state"><h3>No obligations found</h3><p>Create contractual obligations from here or inside any contract.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>
                <input type="file" id="ob-ev-file-input" accept=".pdf,.docx,.png,.jpg,.jpeg,.txt,.md" hidden>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="ob-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="ob-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        kpis.bind(document.getElementById('ob-kpi-mount'));
        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => {
            state.status = b.dataset.st;
            state.mineOnly = b.dataset.mine === '1';
            state.page = 0;
            load();
        }));
        document.getElementById('ob-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.page = 0; load(); }, 260));
        document.getElementById('ob-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('ob-next')?.addEventListener('click', () => { state.page += 1; load(); });
        document.getElementById('ob-add-btn')?.addEventListener('click', openCreateModal);
        document.getElementById('ob-export-xlsx-btn')?.addEventListener('click', async () => {
            const p = new URLSearchParams({ mineOnly: String(state.mineOnly) });
            if (state.status) p.set('status', state.status);
            if (state.query) p.set('query', state.query);
            try {
                await api.download(`/api/v1/obligations/export.xlsx?${p.toString()}`, 'signatory-obligations-report.xlsx');
                showToast('Excel report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        container.querySelectorAll('.ob-ctr-link').forEach(a => a.addEventListener('click', (e) => { e.preventDefault(); onOpenContract(a.dataset.cid); }));
        container.querySelectorAll('.ob-upd-btn').forEach(b => b.addEventListener('click', () => openUpdateModal(b.dataset)));
        container.querySelectorAll('.ob-ev-dl-btn').forEach(b => b.addEventListener('click', async () => {
            try {
                await api.download(`/api/v1/obligations/${b.dataset.id}/evidence/download`, b.dataset.name || 'evidence');
            } catch (err) {
                showToast(err.message, 'error');
            }
        }));
        let activeUploadObId = null;
        const fileEl = document.getElementById('ob-ev-file-input');
        container.querySelectorAll('.ob-ev-up-btn').forEach(b => b.addEventListener('click', () => {
            activeUploadObId = b.dataset.id;
            if (fileEl) { fileEl.value = ''; fileEl.click(); }
        }));
        fileEl?.addEventListener('change', async () => {
            const file = fileEl.files?.[0];
            if (!file || !activeUploadObId) return;
            const fd = new FormData();
            fd.append('file', file);
            try {
                await api.upload(`/api/v1/obligations/${activeUploadObId}/evidence`, fd);
                showToast('Completion evidence uploaded', 'success');
                load();
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
    };

    const openCreateModal = async () => {
        const [ctrRes, usrRes] = await Promise.all([
            api.get('/api/v1/contracts?size=100'),
            api.getCached('/api/v1/workspace/users/directory', 60000)
        ]);
        const contracts = ctrRes.data?.contracts?.items || [];
        const users = usrRes.data || [];

        openModal({
            title: 'Add obligation',
            maxWidth: '540px',
            bodyHtml: `
                <form id="ob-create-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Contract *</label>
                        <select name="contractId" class="select" required>
                            ${contracts.map(c => `<option value="${esc(c.id)}">${esc(c.contractNumber)} — ${esc(c.title)}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Obligation title *</label>
                        <input name="title" class="input" required maxlength="255" placeholder="e.g. Deliver SOC2 compliance attestation">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Type</label>
                        <select name="obligationType" class="select">
                            ${['DELIVERABLE', 'PAYMENT', 'COMPLIANCE', 'REPORTING', 'SLA', 'OTHER'].map(t => `<option value="${t}">${t}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Priority</label>
                        <select name="priority" class="select">
                            ${['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map(p => `<option value="${p}" ${p === 'MEDIUM' ? 'selected' : ''}>${p}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Assigned to *</label>
                        <select name="assignedTo" class="select" required>
                            ${users.map(u => `<option value="${esc(u.id)}">${esc(u.fullName)}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Due date *</label>
                        <input type="date" name="dueDate" class="input" required>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Description</label>
                        <textarea name="description" class="textarea" rows="2"></textarea>
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="ob-c-cancel">Cancel</button>
                <button type="submit" form="ob-create-form" class="btn btn-primary">Create obligation</button>
            `,
            onMount() {
                document.getElementById('ob-c-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('ob-create-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post('/api/v1/obligations', Object.fromEntries(fd.entries()));
                        showToast('Obligation created', 'success');
                        closeOverlay();
                        load();
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });
            }
        });
    };

    const openUpdateModal = (ds) => {
        openModal({
            title: `Update · ${ds.title}`,
            maxWidth: '440px',
            bodyHtml: `
                <form id="ob-upd-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Status</label>
                        <select name="status" class="select">
                            ${['OPEN', 'IN_PROGRESS', 'COMPLETED', 'WAIVED'].map(st => `<option value="${st}" ${ds.status === st ? 'selected' : ''}>${st.replace(/_/g, ' ')}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Progress (%)</label>
                        <input type="number" name="progressPercent" class="input" min="0" max="100" value="${esc(ds.prog)}">
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="ob-u-cancel">Cancel</button>
                <button type="submit" form="ob-upd-form" class="btn btn-primary">Save progress</button>
            `,
            onMount() {
                document.getElementById('ob-u-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('ob-upd-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.put(`/api/v1/obligations/${ds.id}`, {
                            status: fd.get('status'),
                            progressPercent: Number(fd.get('progressPercent') || 0)
                        });
                        showToast('Obligation updated', 'success');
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
