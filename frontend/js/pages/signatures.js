import { api } from '../api.js';
import { esc, fmtDateTime, statusPill, debounce } from '../utils.js';
import { showToast } from '../components/toast.js';

export async function renderSignaturesPage(container, { session, onOpenContract }) {
    const canManage = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(session?.user?.role);
    const state = { status: '', query: '', page: 0, size: 15 };

    const load = async () => {
        const params = new URLSearchParams({ page: String(state.page), size: String(state.size) });
        if (state.status) params.set('status', state.status);
        if (state.query) params.set('query', state.query);
        const res = await api.get(`/api/v1/signatures?${params.toString()}`);
        render(res.data);
    };

    const render = (page) => {
        container.innerHTML = `
            <div class="breadcrumb"><span>Workflow</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">E-Signatures</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">E-signature requests</h1>
                    <p class="page-subtitle">Track internal and counterparty signing links, execution timestamps, and declined requests.</p>
                </div>
            </div>

            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${['', 'PENDING', 'SIGNED', 'DECLINED', 'CANCELLED'].map(st => `
                            <button type="button" class="filter-pill ${state.status === st ? 'active' : ''}" data-st="${st}">${st || 'All'}</button>
                        `).join('')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="sig-search" value="${esc(state.query)}" placeholder="Search contract or signer">
                    </div>
                </div>

                <div class="table-wrap">
                    <table class="table">
                        <thead>
                            <tr>
                                <th>Contract</th>
                                <th>Signer</th>
                                <th>Requested by</th>
                                <th>Status</th>
                                <th>Signed / Expires</th>
                                <th></th>
                            </tr>
                        </thead>
                        <tbody>
                            ${page.items.length ? page.items.map(s => `
                                <tr>
                                    <td>
                                        <div class="fw-500">${esc(s.contractTitle)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(s.contractNumber)} &middot; ${esc(s.counterpartyName)}</div>
                                    </td>
                                    <td>
                                        <div class="fw-500">${esc(s.signerName)}</div>
                                        <div class="muted" style="font-size:12px;">${esc(s.signerEmail)}</div>
                                    </td>
                                    <td class="text-secondary">${esc(s.requestedByName)}</td>
                                    <td>${statusPill(s.status)}</td>
                                    <td class="tabular muted">${s.signedAt ? fmtDateTime(s.signedAt) : 'Exp ' + fmtDateTime(s.expiresAt)}</td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        <button type="button" class="btn btn-secondary btn-sm sig-open-btn" data-cid="${esc(s.contractId)}">Open</button>
                                        ${s.status === 'PENDING' && canManage ? `<button type="button" class="btn btn-secondary btn-sm sig-remind-btn" data-id="${esc(s.id)}">Remind</button>` : ''}
                                        ${s.status === 'SIGNED' ? `<button type="button" class="btn btn-primary btn-sm sig-cert-btn" data-id="${esc(s.id)}" data-num="${esc(s.contractNumber)}">Certificate PDF</button>` : ''}
                                        ${s.status === 'PENDING' && canManage ? `<button type="button" class="btn btn-ghost btn-sm text-red sig-cancel-btn" data-id="${esc(s.id)}">Cancel</button>` : ''}
                                    </td>
                                </tr>
                            `).join('') : `<tr><td colspan="6"><div class="empty-state"><h3>No signature requests</h3><p>Open any contract and go to the Signatures tab to send an e-signature request.</p></div></td></tr>`}
                        </tbody>
                    </table>
                </div>

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="sig-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="sig-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        container.querySelectorAll('.filter-pill').forEach(b => b.addEventListener('click', () => { state.status = b.dataset.st; state.page = 0; load(); }));
        document.getElementById('sig-search')?.addEventListener('input', debounce((e) => { state.query = e.target.value; state.page = 0; load(); }, 260));
        document.getElementById('sig-prev')?.addEventListener('click', () => { state.page = Math.max(0, state.page - 1); load(); });
        document.getElementById('sig-next')?.addEventListener('click', () => { state.page += 1; load(); });
        container.querySelectorAll('.sig-open-btn').forEach(b => b.addEventListener('click', () => onOpenContract(b.dataset.cid)));
        container.querySelectorAll('.sig-remind-btn').forEach(b => b.addEventListener('click', async () => {
            try {
                const res = await api.post(`/api/v1/signatures/${b.dataset.id}/remind`);
                showToast('Signature reminder sent', 'success');
                if (res.data?.signingLinkPreview) {
                    navigator.clipboard?.writeText(res.data.signingLinkPreview).catch(() => {});
                }
                load();
            } catch (err) {
                showToast(err.message, 'error');
            }
        }));
        container.querySelectorAll('.sig-cert-btn').forEach(b => b.addEventListener('click', async () => {
            try {
                await api.download(`/api/v1/signatures/${b.dataset.id}/certificate.pdf`, `signatory-certificate-${b.dataset.num || 'signed'}.pdf`);
                showToast('Completion certificate downloaded', 'success');
            } catch (err) {
                showToast(err.message, 'error');
            }
        }));
        container.querySelectorAll('.sig-cancel-btn').forEach(b => b.addEventListener('click', async () => {
            try {
                await api.post(`/api/v1/signatures/${b.dataset.id}/cancel`);
                showToast('Signature request cancelled');
                load();
            } catch (err) {
                showToast(err.message, 'error');
            }
        }));
    };

    await load();
}

export async function renderPublicSignPage(root, { token, onDone }) {
    root.innerHTML = `<div class="auth-shell"><div class="auth-card" style="max-width:640px;"><div class="boot-loader" style="min-height:180px;"><div class="spinner"></div><span>Loading signing package...</span></div></div></div>`;

    if (!token) {
        root.innerHTML = `<div class="auth-shell"><div class="auth-card"><h1 class="auth-title">Signing link missing</h1><p class="auth-subtitle">No signature token was provided.</p><a href="#login" class="btn btn-secondary">Go to Signatory</a></div></div>`;
        return;
    }

    try {
        const res = await fetch(`/api/v1/signatures/public/${encodeURIComponent(token)}`);
        const json = await res.json();
        if (!res.ok) throw new Error(json.message || 'Invalid signing link');
        const d = json.data;

        root.innerHTML = `
            <div class="auth-shell">
                <div class="auth-card" style="max-width:680px;">
                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:18px;flex-wrap:wrap;gap:8px;">
                        <div class="brand-lockup">
                            <img src="/assets/logo-mark.svg" alt="Signatory" width="28" height="28">
                            <div>
                                <div class="brand-name">${esc(d.companyName)}</div>
                                <div class="muted" style="font-size:12px;">Signatory Electronic Signature</div>
                            </div>
                        </div>
                        ${statusPill(d.status)}
                    </div>

                    <h1 class="auth-title">${esc(d.contractTitle)}</h1>
                    <p class="auth-subtitle">${esc(d.contractNumber)} &middot; ${esc(d.counterpartyName)} &middot; ${esc(d.contractType.replace(/_/g, ' '))}</p>

                    ${d.summary ? `<div style="margin-bottom:14px;font-size:13.5px;">${esc(d.summary)}</div>` : ''}

                    ${d.documentExcerpt ? `
                        <div style="margin-bottom:16px;">
                            <div class="muted" style="font-size:12px;margin-bottom:6px;">Document preview (${esc(d.fileName || 'v' + d.versionNumber)})</div>
                            <pre style="margin:0;background:var(--bg-subtle);border:1px solid var(--border-default);border-radius:var(--radius-md);padding:12px;max-height:220px;overflow:auto;font-size:12px;white-space:pre-wrap;font-family:ui-monospace,monospace;">${esc(d.documentExcerpt)}</pre>
                        </div>
                    ` : ''}

                    ${d.status === 'PENDING' ? `
                        <form id="public-sign-form" class="form-grid" style="border-top:1px solid var(--border-subtle);padding-top:16px;">
                            <div class="form-field">
                                <label class="form-label">Type full legal name to sign *</label>
                                <input type="text" name="signedName" class="input" required minlength="2" maxlength="150" value="${esc(d.signerName)}">
                            </div>
                            <div class="form-field">
                                <label class="form-label">Signer email</label>
                                <input type="text" class="input" readonly value="${esc(d.signerEmail)}" style="background:var(--bg-subtle);">
                            </div>
                            <div class="form-field full">
                                <label class="form-label">Optional note</label>
                                <input type="text" name="note" class="input" maxlength="500" placeholder="Title or signing note">
                            </div>
                            <div class="form-field full" style="display:flex;flex-direction:row;gap:10px;justify-content:flex-end;margin-top:4px;">
                                <button type="button" class="btn btn-secondary" id="pub-decline-btn">Decline</button>
                                <button type="submit" class="btn btn-primary" id="pub-sign-btn">Accept &amp; sign agreement</button>
                            </div>
                        </form>
                    ` : `
                        <div class="info-banner">
                            ${d.status === 'SIGNED'
                                ? `Signed by <strong>${esc(d.signedName)}</strong> on ${fmtDateTime(d.signedAt)}.`
                                : `This signature request is <strong>${esc(d.status.toLowerCase())}</strong>.`}
                        </div>
                        <div style="margin-top:16px;"><button type="button" class="btn btn-secondary" id="pub-back-btn">Open Signatory</button></div>
                    `}
                </div>
            </div>
        `;

        document.getElementById('pub-back-btn')?.addEventListener('click', onDone);
        document.getElementById('public-sign-form')?.addEventListener('submit', async (e) => {
            e.preventDefault();
            const fd = new FormData(e.target);
            const btn = document.getElementById('pub-sign-btn');
            btn.disabled = true;
            try {
                const sRes = await fetch(`/api/v1/signatures/public/${encodeURIComponent(token)}/sign`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ signedName: fd.get('signedName'), note: fd.get('note') })
                });
                const sJson = await sRes.json();
                if (!sRes.ok) throw new Error(sJson.message || 'Signing failed');
                showToast('Agreement signed', 'success');
                renderPublicSignPage(root, { token, onDone });
            } catch (err) {
                showToast(err.message, 'error');
                btn.disabled = false;
            }
        });

        document.getElementById('pub-decline-btn')?.addEventListener('click', async () => {
            const reason = window.prompt('Reason for declining (optional):') || '';
            try {
                const dRes = await fetch(`/api/v1/signatures/public/${encodeURIComponent(token)}/decline`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ reason })
                });
                if (!dRes.ok) throw new Error('Could not decline signature request');
                showToast('Signature declined');
                renderPublicSignPage(root, { token, onDone });
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
    } catch (err) {
        root.innerHTML = `<div class="auth-shell"><div class="auth-card"><div class="pill pill-red" style="margin-bottom:12px;">Unavailable</div><h1 class="auth-title">Signing link invalid</h1><p class="auth-subtitle">${esc(err.message)}</p><a href="#login" class="btn btn-secondary">Go to Signatory</a></div></div>`;
    }
}
