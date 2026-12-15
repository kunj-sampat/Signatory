import { api } from '../api.js';
import { esc, fmtCompactMoney, statusPill, debounce } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderCounterpartiesPage(container, { session }) {
    const canEdit = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(session?.user?.role);
    const currency = session?.company?.defaultCurrency || 'USD';
    const state = { type: '', query: '', page: 0, size: 15 };

    const load = async () => {
        const params = new URLSearchParams({ page: String(state.page), size: String(state.size) });
        if (state.type) params.set('type', state.type);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/counterparties?${params.toString()}`);
        render(res.data);
    };

    const render = (page) => {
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
                                        <div class="fw-500">${esc(cp.name)}</div>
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
                                    <td style="text-align:right;">
                                        ${canEdit ? `<button type="button" class="btn btn-secondary btn-sm cp-edit-btn" data-id="${esc(cp.id)}">Edit</button>` : ''}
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
        container.querySelectorAll('.cp-edit-btn').forEach(b => b.addEventListener('click', async () => {
            const res = await api.get(`/api/v1/counterparties/${b.dataset.id}`);
            openCpModal(res.data);
        }));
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
