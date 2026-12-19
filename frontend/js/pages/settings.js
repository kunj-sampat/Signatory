import { api } from '../api.js';
import { esc, fmtDateTime, statusPill } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

export async function renderSettingsPage(container, { session, onSessionRefresh }) {
    const user = session?.user || {};
    const isAdmin = user.role === 'ADMIN';
    const canViewUsers = ['ADMIN', 'LEGAL_MANAGER'].includes(user.role);

    const [compRes, usersRes, invitesRes, intRes] = await Promise.all([
        api.get('/api/v1/workspace/company'),
        canViewUsers ? api.get('/api/v1/workspace/users?size=50') : Promise.resolve({ data: { items: [] } }),
        canViewUsers ? api.get('/api/v1/workspace/invitations') : Promise.resolve({ data: [] }),
        canViewUsers ? api.get('/api/v1/integrations/status').catch(() => ({ data: null })) : Promise.resolve({ data: null })
    ]);

    const company = compRes.data;
    const members = usersRes.data?.items || [];
    const invitations = invitesRes.data || [];
    const integrations = intRes.data;

    container.innerHTML = `
        <div class="breadcrumb"><span>Workspace</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Settings</span></div>
        <div class="page-header">
            <div>
                <h1 class="page-title">Workspace settings &amp; roles</h1>
                <p class="page-subtitle">Manage your account password, company workspace defaults, team invitations, and integrations.</p>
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
                <div class="card-header"><h2 class="card-title">Your account &amp; security</h2></div>
                <div style="margin-bottom:14px;font-size:13px;">
                    <div class="fw-600">${esc(user.fullName)}</div>
                    <div class="muted">${esc(user.email)} &middot; <span class="pill pill-blue">${esc(user.role?.replace(/_/g, ' '))}</span></div>
                </div>
                <form id="change-password-form" class="form-grid">
                    <div class="form-field">
                        <label class="form-label">Current password</label>
                        <input type="password" name="currentPassword" class="input" required>
                    </div>
                    <div class="form-field">
                        <label class="form-label">New password (min 8 chars)</label>
                        <input type="password" name="newPassword" class="input" required minlength="8" maxlength="128">
                    </div>
                    <div class="form-field full">
                        <button type="submit" class="btn btn-secondary">Update password</button>
                    </div>
                </form>
            </section>
        </div>

        <section class="card" style="margin-top:14px;">
            <div class="card-header"><h2 class="card-title">Role permissions matrix</h2></div>
            <div class="table-wrap">
                <table class="table" style="font-size:12.5px;">
                    <thead><tr><th>Role</th><th>Capabilities</th></tr></thead>
                    <tbody>
                        <tr><td><span class="pill pill-blue">ADMIN</span></td><td>Full workspace, users, invitations, contracts, approvals, signatures, audit verification, and integrations</td></tr>
                        <tr><td><span class="pill pill-green">LEGAL MANAGER</span></td><td>Manage contracts, counterparties, approvals, signatures, obligations, renewals, and audit logs</td></tr>
                        <tr><td><span class="pill pill-amber">APPROVER</span></td><td>Review contracts, approve/reject assigned approvals, verify/read audit logs</td></tr>
                        <tr><td><span class="pill pill-gray">EMPLOYEE</span></td><td>Create/edit own contracts, upload versions, request signatures/approvals, manage obligations</td></tr>
                        <tr><td><span class="pill pill-gray">VIEWER</span></td><td>Read-only access to contracts, obligations, renewals, comparisons, and reports</td></tr>
                    </tbody>
                </table>
            </div>
        </section>

        ${canViewUsers ? `
            <section class="card" style="margin-top:14px;">
                <div class="card-header">
                    <h2 class="card-title">Team members (${members.length})</h2>
                    <div style="display:flex;gap:8px;flex-wrap:wrap;">
                        ${isAdmin ? `<button type="button" class="btn btn-secondary btn-sm" id="invite-member-btn">Invite by email</button>` : ''}
                        ${isAdmin ? `<button type="button" class="btn btn-primary btn-sm" id="add-member-btn">+ Add member</button>` : ''}
                    </div>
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

            <section class="card" style="margin-top:14px;">
                <div class="card-header"><h2 class="card-title">Team invitations (${invitations.length})</h2></div>
                <div id="invite-preview-box" style="margin-bottom:10px;"></div>
                <div class="table-wrap">
                    <table class="table">
                        <thead><tr><th>Invitee</th><th>Role</th><th>Status</th><th>Expires</th><th></th></tr></thead>
                        <tbody>
                            ${invitations.length ? invitations.map(inv => `
                                <tr>
                                    <td><div class="fw-500">${esc(inv.fullName)}</div><div class="muted" style="font-size:12px;">${esc(inv.email)}</div></td>
                                    <td><span class="pill pill-gray">${esc(inv.role.replace(/_/g, ' '))}</span></td>
                                    <td>${statusPill(inv.status)}</td>
                                    <td class="tabular muted">${fmtDateTime(inv.expiresAt)}</td>
                                    <td style="text-align:right;">
                                        ${isAdmin && inv.status === 'PENDING' ? `<button type="button" class="btn btn-ghost btn-sm text-red revoke-inv-btn" data-id="${esc(inv.id)}">Revoke</button>` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="5" class="muted" style="text-align:center;padding:16px;">No invitations sent yet.</td></tr>`}
                        </tbody>
                    </table>
                </div>
            </section>

            ${integrations ? `
                <section class="card" style="margin-top:14px;">
                    <div class="card-header"><h2 class="card-title">Infrastructure &amp; Phase 2 integration status</h2></div>
                    <div style="display:flex;gap:12px;flex-wrap:wrap;font-size:13px;">
                        <span class="pill pill-blue">Storage: ${esc(integrations.storageProvider.toUpperCase())}</span>
                        <span class="pill ${integrations.mailEnabled ? 'pill-green' : 'pill-amber'}">SMTP Email: ${integrations.mailEnabled ? 'Enabled' : 'Local Outbox Fallback'}</span>
                        <span class="pill ${integrations.aiEnabled ? 'pill-green' : 'pill-gray'}">Ollama AI: ${integrations.aiEnabled ? esc(integrations.ollamaModel) : 'Disabled (Phase 2)'}</span>
                        <span class="pill ${integrations.n8nEnabled ? 'pill-green' : 'pill-gray'}">n8n Webhooks: ${integrations.n8nEnabled ? 'Enabled' : 'Disabled (Phase 2)'}</span>
                    </div>
                </section>
            ` : ''}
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

    document.getElementById('change-password-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        try {
            const res = await api.post('/api/v1/auth/change-password', Object.fromEntries(fd.entries()));
            showToast(res.message || 'Password updated', 'success');
            e.target.reset();
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    document.getElementById('invite-member-btn')?.addEventListener('click', () => {
        openModal({
            title: 'Invite team member',
            maxWidth: '480px',
            bodyHtml: `
                <form id="invite-member-form" class="form-grid">
                    <div class="form-field full"><label class="form-label">Full name *</label><input name="fullName" class="input" required></div>
                    <div class="form-field full"><label class="form-label">Work email *</label><input type="email" name="email" class="input" required></div>
                    <div class="form-field"><label class="form-label">Job title</label><input name="jobTitle" class="input"></div>
                    <div class="form-field">
                        <label class="form-label">Role *</label>
                        <select name="role" class="select">
                            ${['ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE', 'VIEWER'].map(r => `<option value="${r}" ${r === 'EMPLOYEE' ? 'selected' : ''}>${r.replace(/_/g, ' ')}</option>`).join('')}
                        </select>
                    </div>
                </form>
            `,
            footerHtml: `<button type="button" class="btn btn-secondary" id="inv-cancel">Cancel</button><button type="submit" form="invite-member-form" class="btn btn-primary">Send invitation</button>`,
            onMount() {
                document.getElementById('inv-cancel')?.addEventListener('click', closeOverlay);
                document.getElementById('invite-member-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    try {
                        const res = await api.post('/api/v1/workspace/invitations', Object.fromEntries(fd.entries()));
                        showToast('Invitation sent', 'success');
                        closeOverlay();
                        await renderSettingsPage(container, { session, onSessionRefresh });
                        const link = res.data?.inviteLinkPreview;
                        if (link) {
                            const box = document.getElementById('invite-preview-box');
                            if (box) {
                                box.innerHTML = `
                                    <div class="info-banner" style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;">
                                        <span>Local invite link (SMTP off): <a href="${esc(link)}" target="_blank" style="text-decoration:underline;">Open invitation</a></span>
                                        <button type="button" class="btn btn-secondary btn-sm" id="copy-inv-link-btn">Copy link</button>
                                    </div>
                                `;
                                document.getElementById('copy-inv-link-btn')?.addEventListener('click', () => {
                                    navigator.clipboard?.writeText(link);
                                    showToast('Invite link copied', 'success');
                                });
                            }
                        }
                    } catch (err) {
                        showToast(err.message, 'error');
                    }
                });
            }
        });
    });

    container.querySelectorAll('.revoke-inv-btn').forEach(btn => {
        btn.addEventListener('click', async () => {
            try {
                await api.del(`/api/v1/workspace/invitations/${btn.dataset.id}`);
                showToast('Invitation revoked');
                renderSettingsPage(container, { session, onSessionRefresh });
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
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
