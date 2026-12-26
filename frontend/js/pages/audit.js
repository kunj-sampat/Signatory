import { api } from '../api.js';
import { esc, fmtDateTime, debounce } from '../utils.js';
import { showToast } from '../components/toast.js';

export async function renderAuditPage(container) {
    const state = { entityType: '', query: '', cursorStack: [null], cursorIdx: 0, size: 20, verifyResult: null };

    const load = async () => {
        const currentCursor = state.cursorStack[state.cursorIdx] || null;
        const params = new URLSearchParams({ page: String(state.cursorIdx), size: String(state.size) });
        if (currentCursor) params.set('cursor', currentCursor);
        if (state.entityType) params.set('entityType', state.entityType);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/audit-logs?${params.toString()}`);
        render(res.data);
    };

    const runVerify = async () => {
        try {
            const res = await api.get('/api/v1/audit-logs/verify');
            state.verifyResult = res.data;
            renderCurrentOrReload();
        } catch (err) {
            showToast(err.message, 'error');
        }
    };

    let lastPageData = null;
    const renderCurrentOrReload = () => {
        if (lastPageData) render(lastPageData);
        else load();
    };

    const render = (page) => {
        lastPageData = page;
        const v = state.verifyResult;
        const canVerify = ['ADMIN', 'LEGAL_MANAGER', 'APPROVER'].includes(api.session?.user?.role);

        container.innerHTML = `
            <div class="breadcrumb"><span>Compliance</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Audit Logs</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Audit log</h1>
                    <p class="page-subtitle">Tamper-evident SHA-256 hash-chained trail of logins, contract updates, approvals, signatures, and downloads.</p>
                </div>
                <div class="header-actions">
                    <button type="button" class="btn btn-secondary" id="aud-export-csv-btn">Export CSV</button>
                    <button type="button" class="btn btn-secondary" id="aud-export-xlsx-btn">Export Excel</button>
                    ${canVerify ? `<button type="button" class="btn btn-secondary" id="aud-verify-btn">Verify chain integrity</button>` : ''}
                </div>
            </div>

            ${v ? `
                <div class="info-banner" style="margin-bottom:14px;${v.valid ? '' : 'background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;'}">
                    <strong>${v.valid ? 'Audit Chain Verified:' : 'Integrity Warning:'}</strong>
                    ${esc(v.message)}
                    ${v.latestHash ? `<span class="muted" style="margin-left:8px;font-family:ui-monospace,monospace;">Latest SHA-256: ${esc(v.latestHash.slice(0, 14))}…</span>` : ''}
                </div>
            ` : ''}

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${['', 'CONTRACT', 'COUNTERPARTY', 'OBLIGATION', 'USER', 'COMPANY'].map(et => `
                            <button type="button" class="filter-pill ${state.entityType === et ? 'active' : ''}" data-et="${et}">${et || 'All activity'}</button>
                        `).join('')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="aud-search" value="${esc(state.query)}" placeholder="Filter actor, action, or target">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Timestamp</th>
                                <th>Actor</th>
                                <th>Action</th>
                                <th>Entity</th>
                                <th>Target</th>
                                <th>Chain Hash</th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(a => `
                                <tr>
                                    <td class="tabular muted" style="white-space:nowrap;">${fmtDateTime(a.createdAt)}</td>
                                    <td>
                                        <div class="fw-500">${esc(a.actorName || 'System')}</div>
                                        <div class="muted" style="font-size:12px;">${esc(a.actorEmail || '')}</div>
                                    </td>
                                    <td><span class="pill pill-gray">${esc(a.action.replace(/_/g, ' '))}</span></td>
                                    <td class="muted">${esc(a.entityType)}</td>
                                    <td class="fw-500">${esc(a.entityLabel || '—')}</td>
                                    <td class="muted" style="font-family:ui-monospace,monospace;font-size:11.5px;">${a.entryHash ? esc(a.entryHash.slice(0, 10)) + '…' : 'legacy'}</td>
                                </tr>
                            `).join('') : `<tr><td colspan="6"><div class="empty-state"><h3>No audit logs</h3></div></td></tr>`}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="aud-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="aud-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => { state.entityType = b.dataset.et; state.cursorStack = [null]; state.cursorIdx = 0; load(); }));
        document.getElementById('aud-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.cursorStack = [null]; state.cursorIdx = 0; load(); }, 260));
        document.getElementById('aud-verify-btn')?.addEventListener('click', runVerify);
        document.getElementById('aud-export-csv-btn')?.addEventListener('click', async () => {
            const p = new URLSearchParams();
            if (state.entityType) p.set('entityType', state.entityType);
            if (state.query) p.set('query', state.query);
            try {
                await api.download(`/api/v1/audit-logs/export.csv?${p.toString()}`, 'signatory-audit-export.csv');
                showToast('Audit CSV exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('aud-export-xlsx-btn')?.addEventListener('click', async () => {
            const p = new URLSearchParams();
            if (state.entityType) p.set('entityType', state.entityType);
            if (state.query) p.set('query', state.query);
            try {
                await api.download(`/api/v1/audit-logs/export.xlsx?${p.toString()}`, 'signatory-audit-report.xlsx');
                showToast('Audit Excel report exported', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('aud-prev')?.addEventListener('click', () => {
            if (state.cursorIdx > 0) { state.cursorIdx -= 1; load(); }
        });
        document.getElementById('aud-next')?.addEventListener('click', () => {
            if (page.nextCursor) {
                state.cursorIdx += 1;
                state.cursorStack[state.cursorIdx] = page.nextCursor;
                load();
            }
        });
    };

    await load();
}
