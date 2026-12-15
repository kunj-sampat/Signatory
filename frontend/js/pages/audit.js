import { api } from '../api.js';
import { esc, fmtDateTime } from '../utils.js';

export async function renderAuditPage(container) {
    const state = { entityType: '', page: 0, size: 20 };

    const load = async () => {
        const params = new URLSearchParams({ page: String(state.page), size: String(state.size) });
        if (state.entityType) params.set('entityType', state.entityType);
        const res = await api.get(`/api/v1/audit-logs?${params.toString()}`);
        render(res.data);
    };

    const render = (page) => {
        container.innerHTML = `
            <div class="breadcrumb"><span>Compliance</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Audit Logs</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Audit log</h1>
                    <p class="page-subtitle">Immutable activity trail of user logins, contract changes, approvals, and downloads.</p>
                </div>
            </div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${['', 'CONTRACT', 'COUNTERPARTY', 'OBLIGATION', 'USER', 'COMPANY'].map(et => `
                            <button type="button" class="filter-pill ${state.entityType === et ? 'active' : ''}" data-et="${et}">${et || 'All activity'}</button>
                        `).join('')}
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
                                </tr>
                            `).join('') : `<tr><td colspan="5"><div class="empty-state"><h3>No audit logs</h3></div></td></tr>`}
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

        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => { state.entityType = b.dataset.et; state.page = 0; load(); }));
        document.getElementById('aud-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('aud-next')?.addEventListener('click', () => { state.page += 1; load(); });
    };

    await load();
}
