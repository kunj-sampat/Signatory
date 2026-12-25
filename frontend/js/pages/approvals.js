import { api } from '../api.js';
import { esc, fmtDate, fmtMoney, initials, statusPill, debounce } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderApprovalsPage(container, { session, onOpenContract }) {
    const canDecide = ['ADMIN', 'LEGAL_MANAGER', 'APPROVER'].includes(session?.user?.role);
    const canSweepSla = ['ADMIN', 'LEGAL_MANAGER'].includes(session?.user?.role);
    const state = { status: 'PENDING', mineOnly: session?.user?.role === 'APPROVER', query: '', page: 0, size: 15 };

    const slaPill = (slaStatus, slaHours) => {
        const st = slaStatus || 'ON_TIME';
        const map = {
            ON_TIME: ['pill-green', `${slaHours || 72}h SLA · On time`],
            AT_RISK: ['pill-amber', `${slaHours || 72}h SLA · At risk`],
            BREACHED: ['pill-red', 'SLA Breached'],
            ESCALATED: ['pill-red', 'Escalated'],
            MET: ['pill-blue', 'SLA Met'],
            CLOSED_LATE: ['pill-amber', 'Closed late'],
            CANCELLED: ['pill-gray', 'Cancelled']
        };
        const [cls, label] = map[st] || ['pill-gray', st];
        return `<span class="pill ${cls}">${esc(label)}</span>`;
    };

    const load = async () => {
        const params = new URLSearchParams({
            page: String(state.page),
            size: String(state.size),
            mineOnly: String(state.mineOnly)
        });
        if (state.status) params.set('status', state.status);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/approvals?${params.toString()}`);
        render(res.data);
    };

    const render = (page) => {
        container.innerHTML = `
            <div class="breadcrumb"><span>Workflow</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Approvals</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Approval queue</h1>
                    <p class="page-subtitle">Review contract sign-offs, monitor SLA deadlines &amp; escalations, and maintain audit-ready approval history.</p>
                </div>
                <div class="header-actions">
                    ${canSweepSla ? `<button type="button" class="btn btn-secondary" id="app-sla-check-btn">Run SLA check</button>` : ''}
                </div>
            </div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        <button type="button" class="filter-pill ${state.status === 'PENDING' && state.mineOnly ? 'active' : ''}" data-st="PENDING" data-mine="1">Assigned to me</button>
                        <button type="button" class="filter-pill ${state.status === 'PENDING' && !state.mineOnly ? 'active' : ''}" data-st="PENDING" data-mine="0">All pending</button>
                        <button type="button" class="filter-pill ${state.status === 'APPROVED' ? 'active' : ''}" data-st="APPROVED" data-mine="0">Approved</button>
                        <button type="button" class="filter-pill ${state.status === 'REJECTED' ? 'active' : ''}" data-st="REJECTED" data-mine="0">Rejected</button>
                        <button type="button" class="filter-pill ${state.status === '' ? 'active' : ''}" data-st="" data-mine="0">All history</button>
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="app-search" value="${esc(state.query)}" placeholder="Search contract or approver">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Contract</th>
                                <th>Counterparty</th>
                                <th>Value</th>
                                <th>Approver</th>
                                <th>Due</th>
                                <th>SLA</th>
                                <th>Status</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(a => `
                                <tr>
                                    <td>
                                        <div class="fw-500">${esc(a.contractTitle)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(a.contractNumber)} &middot; Requested by ${esc(a.assignedByName)}</div>
                                    </td>
                                    <td class="text-secondary">${esc(a.counterpartyName)}</td>
                                    <td class="tabular">${fmtMoney(a.contractValue, a.currency)}</td>
                                    <td><span class="owner-cell"><span class="avatar">${esc(initials(a.approverName))}</span><span>${esc(a.approverName)}</span></span></td>
                                    <td class="tabular text-secondary">${fmtDate(a.dueDate)}</td>
                                    <td>${slaPill(a.slaStatus, a.slaHours)}</td>
                                    <td>${statusPill(a.status)}</td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        <button type="button" class="btn btn-secondary btn-sm app-open-btn" data-cid="${esc(a.contractId)}">Open</button>
                                        ${a.status === 'PENDING' && canDecide ? `
                                            <button type="button" class="btn btn-primary btn-sm app-decide-btn" data-id="${esc(a.id)}" data-title="${esc(a.contractTitle)}">Review</button>
                                        ` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="8"><div class="empty-state"><h3>No approval items</h3><p>Nothing matches the selected approval filter.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="app-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="app-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => {
            state.status = b.dataset.st;
            state.mineOnly = b.dataset.mine === '1';
            state.page = 0;
            load();
        }));
        document.getElementById('app-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.page = 0; load(); }, 260));
        document.getElementById('app-sla-check-btn')?.addEventListener('click', async () => {
            try {
                const res = await api.post('/api/v1/approvals/run-sla-check');
                showToast(res.message || 'SLA check finished', 'success');
                load();
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
        document.getElementById('app-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('app-next')?.addEventListener('click', () => { state.page += 1; load(); });
        container.querySelectorAll('.app-open-btn').forEach(b => b.addEventListener('click', () => onOpenContract(b.dataset.cid)));
        container.querySelectorAll('.app-decide-btn').forEach(b => b.addEventListener('click', () => openDecisionModal(b.dataset.id, b.dataset.title)));
    };

    const openDecisionModal = (approvalId, contractTitle) => {
        openModal({
            title: `Approval decision · ${contractTitle}`,
            maxWidth: '480px',
            bodyHtml: `
                <form id="app-decide-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Decision *</label>
                        <select name="decision" class="select" required>
                            <option value="APPROVED">Approve agreement</option>
                            <option value="REJECTED">Reject &amp; return to draft</option>
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Comment (required when rejecting)</label>
                        <textarea name="comment" class="textarea" rows="3" placeholder="Add review notes or conditions..."></textarea>
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="dec-cancel">Cancel</button>
                <button type="submit" form="app-decide-form" class="btn btn-primary">Submit decision</button>
            `,
            onMount() {
                document.getElementById('dec-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('app-decide-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post(`/api/v1/approvals/${approvalId}/decide`, {
                            decision: fd.get('decision'),
                            comment: fd.get('comment')
                        });
                        showToast('Decision recorded', 'success');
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
