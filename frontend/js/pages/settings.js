import { api } from '../api.js';
import { esc, fmtDateTime, statusPill } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderSettingsPage(container, { session, onSessionRefresh }) {
    const user = session?.user || {};
    const isAdmin = user.role === 'ADMIN';
    const canViewUsers = ['ADMIN', 'LEGAL_MANAGER'].includes(user.role);

    const [compRes, usersRes] = await Promise.all([
        api.get('/api/v1/workspace/company'),
        canViewUsers ? api.get('/api/v1/workspace/users?size=50') : Promise.resolve({ data: { items: [] } })
    ]);

    const company = compRes.data;
    const members = usersRes.data?.items || [];

    container.innerHTML = `
        <div class="breadcrumb"><span>Workspace</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Settings</span></div>
        <div class="page-header">
            <div>
                <h1 class="page-title">Workspace settings &amp; roles</h1>
                <p class="page-subtitle">Configure company workspace defaults and manage team member permissions.</p>
            </div>
        </div>

        <div class="grid-2" style="align-items:start;">
            <section class="card">
                <div class="card-header"><h2 class="card-title">Company profile</h2></div>
                <form id="ws-company-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Company name</label>
                        <input name="name" class="input" required value="${esc(company.name)}" ${isAdmin ? '' : 'disabled'}>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Industry</label>
                        <input name="industry" class="input" value="${esc(company.industry || '')}" ${isAdmin ? '' : 'disabled'}>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Default currency</label>
                        <select name="defaultCurrency" class="select" ${isAdmin ? '' : 'disabled'}>
                            ${['USD', 'GBP', 'EUR', 'INR', 'CAD', 'AUD'].map(c => `<option value="${c}" ${company.defaultCurrency === c ? 'selected' : ''}>${c}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Fiscal year start month</label>
                        <input type="number" min="1" max="12" name="fiscalYearStartMonth" class="input" value="${company.fiscalYearStartMonth}" ${isAdmin ? '' : 'disabled'}>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Default notice period (days)</label>
                        <input type="number" min="0" max="365" name="defaultNoticeDays" class="input" value="${company.defaultNoticeDays}" ${isAdmin ? '' : 'disabled'}>
                    </div>
                    ${isAdmin ? `
                        <div class="form-field full" style="margin-top:4px;">
                            <button type="submit" class="btn btn-primary">Save workspace settings</button>
                        </div>
                    ` : ''}
                </form>
            </section>

            <section class="card">
                <div class="card-header">
                    <h2 class="card-title">Role permissions matrix</h2>
                </div>
                <table class="table" style="font-size:12.5px;">
                    <thead><tr><th>Role</th><th>Capabilities</th></tr></thead>
                    <tbody>
                        <tr><td><span class="pill pill-blue">ADMIN</span></td><td>Full workspace, users, roles, contracts, approvals, and audit access</td></tr>
                        <tr><td><span class="pill pill-green">LEGAL MANAGER</span></td><td>Manage contracts, counterparties, approvals, obligations, and reports</td></tr>
                        <tr><td><span class="pill pill-amber">APPROVER</span></td><td>Review contracts, approve/reject assigned approvals, view audit logs</td></tr>
                        <tr><td><span class="pill pill-gray">EMPLOYEE</span></td><td>Create/edit own contracts, upload versions, manage assigned obligations</td></tr>
                        <tr><td><span class="pill pill-gray">VIEWER</span></td><td>Read-only access to contracts, obligations, renewals, and reports</td></tr>
                    </tbody>
                </table>
            </section>
        </div>

        ${canViewUsers ? `
            <section class="card" style="margin-top:14px;">
                <div class="card-header">
                    <h2 class="card-title">Team members (${members.length})</h2>
                    ${isAdmin ? `<button type="button" class="btn btn-primary btn-sm" id="add-member-btn">+ Add member</button>` : ''}
                </div>
                <div class="table-wrap">
                    <table class="table">
                        <thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Status</th><th>Last Login</th><th></th></tr></thead>
                        <tbody>
                            ${members.map(m => `
                                <tr>
                                    <td><div class="fw-500">${esc(m.fullName)}</div><div class="muted" style="font-size:12px;">${esc(m.jobTitle || '—')}</div></td>
                                    <td class="text-secondary">${esc(m.email)}</td>
                                    <td><span class="pill pill-gray">${esc(m.role.replace(/_/g, ' '))}</span></td>
                                    <td>${statusPill(m.status)}</td>
                                    <td class="tabular muted">${fmtDateTime(m.lastLoginAt)}</td>
                                    <td style="text-align:right;">
                                        ${isAdmin ? `<button type="button" class="btn btn-secondary btn-sm edit-member-btn" data-id="${esc(m.id)}" data-name="${esc(m.fullName)}" data-title="${esc(m.jobTitle || '')}" data-role="${esc(m.role)}" data-status="${esc(m.status)}">Manage</button>` : ''}
                                    </td>
                                </tr>
                            `).join('')}
                        </tbody>
                    </table>
                </div>
            </section>
        ` : ''}
    `;

    document.getElementById('ws-company-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        try {
            await api.put('/api/v1/workspace/company', {
                name: fd.get('name'),
                industry: fd.get('industry'),
                defaultCurrency: fd.get('defaultCurrency'),
                fiscalYearStartMonth: Number(fd.get('fiscalYearStartMonth')),
                defaultNoticeDays: Number(fd.get('defaultNoticeDays'))
            });
            showToast('Workspace updated', 'success');
            if (onSessionRefresh) await onSessionRefresh();
            renderSettingsPage(container, { session: api.session, onSessionRefresh });
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    document.getElementById('add-member-btn')?.addEventListener('click', () => {
        openModal({
            title: 'Add workspace member',
            maxWidth: '480px',
            bodyHtml: `
                <form id="add-member-form" class="form-grid">
                    <div class="form-field full"><label class="form-label">Full name *</label><input name="fullName" class="input" required></div>
                    <div class="form-field full"><label class="form-label">Work email *</label><input type="email" name="email" class="input" required></div>
                    <div class="form-field"><label class="form-label">Job title</label><input name="jobTitle" class="input"></div>
                    <div class="form-field">
                        <label class="form-label">Role *</label>
                        <select name="role" class="select">
                            ${['ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE', 'VIEWER'].map(r => `<option value="${r}" ${r === 'EMPLOYEE' ? 'selected' : ''}>${r.replace(/_/g, ' ')}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field full"><label class="form-label">Temporary password (min 8 chars) *</label><input type="password" name="temporaryPassword" class="input" required minlength="8"></div>
                </form>
            `,
            footerHtml: `<button type="button" class="btn btn-secondary" id="am-cancel">Cancel</button><button type="submit" form="add-member-form" class="btn btn-primary">Create member</button>`,
            onMount() {
                document.getElementById('am-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('add-member-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        await api.post('/api/v1/workspace/users', Object.fromEntries(fd.entries()));
                        showToast('Member added to workspace', 'success');
                        closeOverlay();
                        renderSettingsPage(container, { session, onSessionRefresh });
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });
            }
        });
    });

    container.querySelectorAll('.edit-member-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            const d = btn.dataset;
            openModal({
                title: `Manage · ${d.name}`,
                maxWidth: '440px',
                bodyHtml: `
                    <form id="edit-member-form" class="form-grid">
                        <div class="form-field full"><label class="form-label">Full name *</label><input name="fullName" class="input" required value="${esc(d.name)}"></div>
                        <div class="form-field full"><label class="form-label">Job title</label><input name="jobTitle" class="input" value="${esc(d.title)}"></div>
                        <div class="form-field">
                            <label class="form-label">Role</label>
                            <select name="role" class="select">
                                ${['ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE', 'VIEWER'].map(r => `<option value="${r}" ${d.role === r ? 'selected' : ''}>${r.replace(/_/g, ' ')}</option>`).join('')}
                            </select>
                        </div>
                        <div class="form-field">
                            <label class="form-label">Status</label>
                            <select name="status" class="select">
                                ${['ACTIVE', 'SUSPENDED'].map(s => `<option value="${s}" ${d.status === s ? 'selected' : ''}>${s}</option>`).join('')}
                            </select>
                        </div>
                    </form>
                `,
                footerHtml: `<button type="button" class="btn btn-secondary" id="em-cancel">Cancel</button><button type="submit" form="edit-member-form" class="btn btn-primary">Save</button>`,
                onMount() {
                    document.getElementById('em-cancel')?.addEventListener('click', closeOverlay);
                    document.getElementById('edit-member-form')?.addEventListener('submit', async (e) => {
                        e.preventDefault();
                        const fd = new FormData(e.target);
                        try {
                            await api.put(`/api/v1/workspace/users/${d.id}`, Object.fromEntries(fd.entries()));
                            showToast('Member updated', 'success');
                            closeOverlay();
                            renderSettingsPage(container, { session, onSessionRefresh });
                        } catch (err) {
                            showToast(err.message, 'error');
                        }
                    });
                }
            });
        });
    });
}
