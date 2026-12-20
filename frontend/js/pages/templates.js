import { api } from '../api.js';
import { esc, fmtDateTime, fmtMoney, statusPill, debounce } from '../utils.js';
import { openModal, closeOverlay } from '../components/modal.js';
import { showToast } from '../components/toast.js';

const CLAUSE_CATEGORIES = [
    'Payment', 'Termination', 'Liability', 'Confidentiality',
    'Governing Law', 'Data Privacy', 'SLA', 'Indemnification', 'General'
];

export async function renderTemplatesPage(container, { session, onNavigate, onOpenContract }) {
    const role = session?.user?.role;
    const canManage = ['ADMIN', 'LEGAL_MANAGER'].includes(role);
    const canUse = ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(role);

    const state = {
        tab: 'templates',
        tplType: '',
        tplQuery: '',
        tplPage: 0,
        clCategory: '',
        clRisk: '',
        clQuery: '',
        clPage: 0
    };

    const load = async () => {
        if (state.tab === 'templates') {
            const p = new URLSearchParams({ page: String(state.tplPage), size: '12' });
            if (state.tplType) p.set('contractType', state.tplType);
            if (state.tplQuery) p.set('query', state.tplQuery);
            const res = await api.get(`/api/v1/templates?${p.toString()}`);
            renderTemplates(res.data);
        } else {
            const p = new URLSearchParams({ page: String(state.clPage), size: '15' });
            if (state.clCategory) p.set('category', state.clCategory);
            if (state.clRisk) p.set('riskLevel', state.clRisk);
            if (state.clQuery) p.set('query', state.clQuery);
            const res = await api.get(`/api/v1/clauses?${p.toString()}`);
            renderClauses(res.data);
        }
    };

    const headerHtml = () => `
        <div class="breadcrumb"><span>Contracts</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Templates &amp; Clause Library</span></div>
        <div class="page-header">
            <div>
                <h1 class="page-title">Templates &amp; Clause Library</h1>
                <p class="page-subtitle">Standardize agreements with versioned contract templates and legal-approved reusable clauses.</p>
            </div>
            <div class="header-actions">
                ${canManage && state.tab === 'templates' ? `<button type="button" class="btn btn-primary" id="tpl-new-btn">+ New template</button>` : ''}
                ${canManage && state.tab === 'clauses' ? `<button type="button" class="btn btn-primary" id="cl-new-btn">+ Add approved clause</button>` : ''}
            </div>
        </div>
        <div class="tabs" style="margin-bottom:18px;">
            <button type="button" class="tab-btn ${state.tab === 'templates' ? 'active' : ''}" data-main-tab="templates">Contract Templates</button>
            <button type="button" class="tab-btn ${state.tab === 'clauses' ? 'active' : ''}" data-main-tab="clauses">Approved Clause Library</button>
        </div>
    `;

    const bindMainTabs = () => {
        container.querySelectorAll('[data-main-tab]').forEach(b => {
            b.addEventListener('click', () => {
                state.tab = b.dataset.mainTab;
                load();
            });
        });
    };

    const renderTemplates = (page) => {
        container.innerHTML = `
            ${headerHtml()}
            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        ${['', 'MSA', 'NDA', 'SLA', 'SOW', 'VENDOR_AGREEMENT'].map(t => `
                            <button type="button" class="filter-pill ${state.tplType === t ? 'active' : ''}" data-tpl-type="${t}">
                                ${t ? t.replace(/_/g, ' ') : 'All types'}
                            </button>
                        `).join('')}
                    </div>
                    <div class="search-input-wrap">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                        <input type="search" class="input search-input" id="tpl-search" value="${esc(state.tplQuery)}" placeholder="Search contract templates">
                    </div>
                </div>

                ${page.items.length ? `
                    <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(310px,1fr));gap:14px;">
                        ${page.items.map(t => `
                            <div class="card" style="padding:18px;display:flex;flex-direction:column;justify-content:space-between;gap:12px;">
                                <div>
                                    <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px;margin-bottom:8px;">
                                        <span class="pill pill-blue">${esc(t.contractType.replace(/_/g, ' '))}</span>
                                        <span class="pill pill-gray tabular">v${(t.version ?? 0) + 1}</span>
                                    </div>
                                    <div class="fw-600" style="font-size:15px;margin-bottom:4px;">${esc(t.name)}</div>
                                    <p class="muted" style="font-size:12.5px;margin:0 0 10px;line-height:1.45;">${esc(t.description || 'Standard workspace agreement template.')}</p>
                                    <div style="display:flex;gap:10px;font-size:12px;color:var(--text-secondary);margin-bottom:8px;">
                                        <span class="tabular">${t.defaultValue > 0 ? fmtMoney(t.defaultValue, t.defaultCurrency) : esc(t.defaultCurrency)}</span>
                                        <span>&middot;</span>
                                        <span>${t.defaultNoticeDays}d notice</span>
                                    </div>
                                    ${(t.variables || []).length ? `
                                        <div style="display:flex;gap:5px;flex-wrap:wrap;">
                                            ${t.variables.slice(0, 5).map(v => `<code style="font-size:11px;padding:2px 6px;background:var(--bg-subtle);border-radius:4px;">{{${esc(v)}}}</code>`).join('')}
                                        </div>
                                    ` : ''}
                                </div>
                                <div style="display:flex;gap:6px;flex-wrap:wrap;padding-top:10px;border-top:1px solid var(--border-subtle);">
                                    ${canUse ? `<button type="button" class="btn btn-primary btn-sm tpl-use-btn" data-id="${esc(t.id)}">Use template</button>` : ''}
                                    ${canManage ? `<button type="button" class="btn btn-secondary btn-sm tpl-edit-btn" data-id="${esc(t.id)}">Edit</button>` : ''}
                                    ${canManage ? `<button type="button" class="btn btn-secondary btn-sm tpl-dup-btn" data-id="${esc(t.id)}">Duplicate</button>` : ''}
                                    ${canManage ? `<button type="button" class="btn btn-ghost btn-sm text-red tpl-arch-btn" data-id="${esc(t.id)}">Archive</button>` : ''}
                                </div>
                            </div>
                        `).join('')}
                    </div>
                ` : `<div class="empty-state"><h3>No contract templates yet</h3><p>${canManage ? 'Create a template here or save any existing contract as a reusable template.' : 'No published templates are available yet.'}</p></div>`}

                <div class="table-footer" style="margin-top:16px;">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="tpl-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="tpl-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        bindMainTabs();
        container.querySelectorAll('[data-tpl-type]').forEach(b => b.addEventListener('click', () => { state.tplType = b.dataset.tplType; state.tplPage = 0; load(); }));
        document.getElementById('tpl-search')?.addEventListener('input', debounce(e => { state.tplQuery = e.target.value; state.tplPage = 0; load(); }, 250));
        document.getElementById('tpl-prev')?.addEventListener('click', () => { state.tplPage = Math.max(0, state.tplPage - 1); load(); });
        document.getElementById('tpl-next')?.addEventListener('click', () => { state.tplPage += 1; load(); });
        document.getElementById('tpl-new-btn')?.addEventListener('click', () => openTemplateEditor(null));

        container.querySelectorAll('.tpl-use-btn').forEach(b => b.addEventListener('click', () => {
            const tpl = page.items.find(x => x.id === b.dataset.id);
            if (tpl) openInstantiateModal(tpl);
        }));
        container.querySelectorAll('.tpl-edit-btn').forEach(b => b.addEventListener('click', () => {
            const tpl = page.items.find(x => x.id === b.dataset.id);
            if (tpl) openTemplateEditor(tpl);
        }));
        container.querySelectorAll('.tpl-dup-btn').forEach(b => b.addEventListener('click', async () => {
            await api.post(`/api/v1/templates/${b.dataset.id}/duplicate`);
            showToast('Template duplicated', 'success');
            load();
        }));
        container.querySelectorAll('.tpl-arch-btn').forEach(b => b.addEventListener('click', async () => {
            await api.del(`/api/v1/templates/${b.dataset.id}`);
            showToast('Template archived');
            load();
        }));
    };

    const openTemplateEditor = (tpl) => {
        const d = tpl || {};
        openModal({
            title: d.id ? `Edit template: ${d.name}` : 'Create contract template',
            maxWidth: '720px',
            bodyHtml: `
                <form id="tpl-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Template name *</label>
                        <input name="name" class="input" required maxlength="160" value="${esc(d.name || '')}" placeholder="e.g. Standard Enterprise SaaS MSA">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Contract type *</label>
                        <select name="contractType" class="select">
                            ${['MSA', 'NDA', 'SLA', 'SOW', 'VENDOR_AGREEMENT', 'EMPLOYMENT', 'LEASE', 'PARTNERSHIP', 'OTHER'].map(t =>
                                `<option value="${t}" ${d.contractType === t ? 'selected' : ''}>${t.replace(/_/g, ' ')}</option>`
                            ).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Default notice period (days)</label>
                        <input type="number" min="0" max="365" name="defaultNoticeDays" class="input" value="${esc(d.defaultNoticeDays ?? 30)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Default contract value</label>
                        <input type="number" step="0.01" min="0" name="defaultValue" class="input" value="${esc(d.defaultValue ?? 0)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Default currency</label>
                        <select name="defaultCurrency" class="select">
                            ${['USD', 'GBP', 'EUR', 'INR', 'CAD', 'AUD'].map(c =>
                                `<option value="${c}" ${(d.defaultCurrency || 'USD') === c ? 'selected' : ''}>${c}</option>`
                            ).join('')}
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Description</label>
                        <input name="description" class="input" maxlength="500" value="${esc(d.description || '')}" placeholder="When legal or sales teams should use this template...">
                    </div>
                    <div class="form-field full">
                        <div style="display:flex;justify-content:space-between;align-items:center;">
                            <label class="form-label">Agreement template body * <span class="muted">(supports {{partyName}}, {{value}}, {{currency}}, {{startDate}}, {{endDate}}, {{owner}})</span></label>
                            <button type="button" class="btn btn-secondary btn-sm" id="tpl-insert-clause-btn">+ Insert approved clause</button>
                        </div>
                        <textarea name="bodyTemplate" id="tpl-body-input" class="textarea" rows="9" required placeholder="Master Agreement between {{partyName}} and Company...">${esc(d.bodyTemplate || '')}</textarea>
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="tpl-cancel-btn">Cancel</button>
                <button type="submit" form="tpl-form" class="btn btn-primary" id="tpl-save-btn">${d.id ? 'Save version' : 'Create template'}</button>
            `,
            onMount() {
                document.getElementById('tpl-cancel-btn')?.addEventListener('click', closeOverlay);
                document.getElementById('tpl-insert-clause-btn')?.addEventListener('click', () => {
                    const ta = document.getElementById('tpl-body-input');
                    const saved = ta ? ta.value : '';
                    openClausePickerModal({
                        templateId: d.id || null,
                        onInsert: (clause) => {
                            openTemplateEditor({
                                ...d,
                                bodyTemplate: (saved ? saved + '\n\n' : '') + `${clause.title.toUpperCase()}\n${clause.standardText}`
                            });
                        }
                    });
                });
                document.getElementById('tpl-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    const payload = {
                        name: fd.get('name'),
                        contractType: fd.get('contractType'),
                        description: fd.get('description'),
                        defaultNoticeDays: Number(fd.get('defaultNoticeDays') || 30),
                        defaultValue: Number(fd.get('defaultValue') || 0),
                        defaultCurrency: fd.get('defaultCurrency') || 'USD',
                        bodyTemplate: fd.get('bodyTemplate')
                    };
                    try {
                        if (d.id) {
                            await api.put(`/api/v1/templates/${d.id}`, payload);
                            showToast('Template updated', 'success');
                        } else {
                            await api.post('/api/v1/templates', payload);
                            showToast('Template created', 'success');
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

    const openInstantiateModal = async (tpl) => {
        const [cpRes, usersRes] = await Promise.all([
            api.getCached('/api/v1/counterparties/options', 60000),
            api.getCached('/api/v1/workspace/users/directory', 60000)
        ]);
        const counterparties = cpRes.data || [];
        const users = usersRes.data || [];
        const builtinKeys = new Set(['partyName', 'counterparty', 'partner', 'value', 'currency', 'startDate', 'endDate', 'owner']);
        const customVars = (tpl.variables || []).filter(v => !builtinKeys.has(v));

        openModal({
            title: `Create contract from "${tpl.name}"`,
            maxWidth: '640px',
            bodyHtml: `
                <form id="tpl-inst-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">New contract title *</label>
                        <input name="title" class="input" required maxlength="255" placeholder="e.g. Acme Corp — ${esc(tpl.contractType)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Counterparty</label>
                        <select name="counterpartyId" id="inst-cp-select" class="select">
                            <option value="">Select existing counterparty...</option>
                            ${counterparties.map(cp => `<option value="${esc(cp.id)}" data-name="${esc(cp.name)}">${esc(cp.name)}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Party name (auto-fills {{partyName}})</label>
                        <input name="partyName" id="inst-party-input" class="input" placeholder="Counterparty legal name">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Contract value</label>
                        <input type="number" step="0.01" min="0" name="contractValue" class="input" value="${esc(tpl.defaultValue ?? 0)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Currency</label>
                        <select name="currency" class="select">
                            ${['USD', 'GBP', 'EUR', 'INR', 'CAD', 'AUD'].map(c =>
                                `<option value="${c}" ${(tpl.defaultCurrency || 'USD') === c ? 'selected' : ''}>${c}</option>`
                            ).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Start / effective date</label>
                        <input type="date" name="effectiveDate" class="input" value="${new Date().toISOString().slice(0, 10)}">
                    </div>
                    <div class="form-field">
                        <label class="form-label">End / expiry date</label>
                        <input type="date" name="expiryDate" class="input">
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Contract owner</label>
                        <select name="ownerId" class="select">
                            ${users.map(u => `<option value="${esc(u.id)}" ${u.id === session?.user?.id ? 'selected' : ''}>${esc(u.fullName)}</option>`).join('')}
                        </select>
                    </div>
                    ${customVars.map(v => `
                        <div class="form-field">
                            <label class="form-label">Variable: <code>{{${esc(v)}}}</code></label>
                            <input name="var_${esc(v)}" class="input" placeholder="Value for ${esc(v)}">
                        </div>
                    `).join('')}
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="inst-cancel-btn">Cancel</button>
                <button type="submit" form="tpl-inst-form" class="btn btn-primary" id="inst-submit-btn">Create contract &amp; document</button>
            `,
            onMount() {
                document.getElementById('inst-cancel-btn')?.addEventListener('click', closeOverlay);
                const cpSel = document.getElementById('inst-cp-select');
                const partyInp = document.getElementById('inst-party-input');
                cpSel?.addEventListener('change', () => {
                    const opt = cpSel.options[cpSel.selectedIndex];
                    if (opt?.dataset?.name && !partyInp.value) {
                        partyInp.value = opt.dataset.name;
                    }
                });
                document.getElementById('tpl-inst-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const btn = document.getElementById('inst-submit-btn');
                    btn.disabled = true;
                    const fd = new FormData(e.target);
                    const variableValues = {};
                    customVars.forEach(v => { variableValues[v] = fd.get(`var_${v}`) || ''; });

                    try {
                        const res = await api.post(`/api/v1/templates/${tpl.id}/instantiate`, {
                            title: fd.get('title'),
                            counterpartyId: fd.get('counterpartyId') || null,
                            partyName: fd.get('partyName') || null,
                            ownerId: fd.get('ownerId') || null,
                            contractValue: Number(fd.get('contractValue') || 0),
                            currency: fd.get('currency') || 'USD',
                            effectiveDate: fd.get('effectiveDate') || null,
                            expiryDate: fd.get('expiryDate') || null,
                            variableValues
                        });
                        showToast('Draft contract generated from template', 'success');
                        closeOverlay();
                        if (onOpenContract && res.data?.id) {
                            onOpenContract(res.data.id);
                        } else if (onNavigate) {
                            onNavigate('contracts');
                        }
                    } catch (err) {
                        showToast(err.message, 'error');
                        btn.disabled = false;
                    }
                });
            }
        });
    };

    const renderClauses = (page) => {
        container.innerHTML = `
            ${headerHtml()}
            <section class="card">
                <div class="toolbar">
                    <div class="filter-pills">
                        <button type="button" class="filter-pill ${!state.clCategory ? 'active' : ''}" data-cl-cat="">All</button>
                        ${CLAUSE_CATEGORIES.slice(0, 6).map(cat => `
                            <button type="button" class="filter-pill ${state.clCategory === cat ? 'active' : ''}" data-cl-cat="${esc(cat)}">${esc(cat)}</button>
                        `).join('')}
                    </div>
                    <div style="display:flex;gap:8px;align-items:center;">
                        <select class="select" id="cl-risk-filter" style="width:auto;">
                            <option value="">All risks</option>
                            <option value="LOW" ${state.clRisk === 'LOW' ? 'selected' : ''}>Low risk</option>
                            <option value="MEDIUM" ${state.clRisk === 'MEDIUM' ? 'selected' : ''}>Medium risk</option>
                            <option value="HIGH" ${state.clRisk === 'HIGH' ? 'selected' : ''}>High risk</option>
                        </select>
                        <div class="search-input-wrap">
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
                            <input type="search" class="input search-input" id="cl-search" value="${esc(state.clQuery)}" placeholder="Search clauses or language">
                        </div>
                    </div>
                </div>

                ${page.items.length ? page.items.map(cl => `
                    <div style="border:1px solid var(--border-default);border-radius:var(--radius-lg);padding:16px;margin-bottom:12px;background:#fff;">
                        <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:12px;flex-wrap:wrap;margin-bottom:8px;">
                            <div>
                                <div class="fw-600" style="font-size:15px;">${esc(cl.title)}</div>
                                <div style="display:flex;gap:8px;align-items:center;margin-top:4px;flex-wrap:wrap;">
                                    <span class="pill pill-gray">${esc(cl.category)}</span>
                                    ${statusPill(cl.riskLevel)}
                                    <span class="pill pill-blue tabular">v${(cl.version ?? 0) + 1}</span>
                                    <span class="muted tabular" style="font-size:12px;">Used ${cl.usageCount} time(s)</span>
                                    ${cl.approvedByName ? `<span class="pill pill-green" style="font-size:11px;">Approved by ${esc(cl.approvedByName)}</span>` : ''}
                                </div>
                            </div>
                            <div style="display:flex;gap:6px;">
                                <button type="button" class="btn btn-secondary btn-sm cl-copy-btn" data-id="${esc(cl.id)}">Copy clause</button>
                                ${canManage ? `<button type="button" class="btn btn-secondary btn-sm cl-edit-btn" data-id="${esc(cl.id)}">Approve / Edit</button>` : ''}
                                ${canManage ? `<button type="button" class="btn btn-ghost btn-sm text-red cl-del-btn" data-id="${esc(cl.id)}">Delete</button>` : ''}
                            </div>
                        </div>
                        <div style="background:var(--bg-subtle);border-radius:var(--radius-md);padding:11px 13px;font-size:13px;white-space:pre-wrap;line-height:1.5;">${esc(cl.standardText)}</div>
                        ${cl.guidance ? `<div class="muted" style="font-size:12px;margin-top:7px;"><strong>Guidance:</strong> ${esc(cl.guidance)}</div>` : ''}
                    </div>
                `).join('') : `<div class="empty-state"><h3>No approved clauses yet</h3><p>${canManage ? 'Add standardized payment, liability, termination, and confidentiality clauses.' : 'Approved clauses added by Legal or Admin will appear here.'}</p></div>`}

                <div class="table-footer">
                    <span class="tabular">Showing ${page.items.length} of ${page.totalElements}</span>
                    <div style="display:flex;gap:8px;">
                        <button type="button" class="btn btn-secondary btn-sm" id="cl-prev" ${page.hasPrevious ? '' : 'disabled'}>Previous</button>
                        <button type="button" class="btn btn-secondary btn-sm" id="cl-next" ${page.hasNext ? '' : 'disabled'}>Next page</button>
                    </div>
                </div>
            </section>
        `;

        bindMainTabs();
        container.querySelectorAll('[data-cl-cat]').forEach(b => b.addEventListener('click', () => { state.clCategory = b.dataset.clCat; state.clPage = 0; load(); }));
        document.getElementById('cl-risk-filter')?.addEventListener('change', e => { state.clRisk = e.target.value; state.clPage = 0; load(); });
        document.getElementById('cl-search')?.addEventListener('input', debounce(e => { state.clQuery = e.target.value; state.clPage = 0; load(); }, 250));
        document.getElementById('cl-prev')?.addEventListener('click', () => { state.clPage = Math.max(0, state.clPage - 1); load(); });
        document.getElementById('cl-next')?.addEventListener('click', () => { state.clPage += 1; load(); });
        document.getElementById('cl-new-btn')?.addEventListener('click', () => openClauseEditor(null));

        container.querySelectorAll('.cl-copy-btn').forEach(b => b.addEventListener('click', async () => {
            const cl = page.items.find(x => x.id === b.dataset.id);
            if (!cl) return;
            await navigator.clipboard?.writeText(cl.standardText).catch(() => {});
            await api.post(`/api/v1/clauses/${cl.id}/record-use`, {}).catch(() => {});
            showToast('Clause copied to clipboard', 'success');
            load();
        }));
        container.querySelectorAll('.cl-edit-btn').forEach(b => b.addEventListener('click', () => {
            const cl = page.items.find(x => x.id === b.dataset.id);
            if (cl) openClauseEditor(cl);
        }));
        container.querySelectorAll('.cl-del-btn').forEach(b => b.addEventListener('click', async () => {
            await api.del(`/api/v1/clauses/${b.dataset.id}`);
            showToast('Clause removed');
            load();
        }));
    };

    const openClauseEditor = (cl) => {
        const d = cl || {};
        openModal({
            title: d.id ? `Edit approved clause: ${d.title}` : 'Add approved clause',
            maxWidth: '640px',
            bodyHtml: `
                <form id="cl-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Clause title *</label>
                        <input name="title" class="input" required maxlength="180" value="${esc(d.title || '')}" placeholder="e.g. Standard Limitation of Liability">
                    </div>
                    <div class="form-field">
                        <label class="form-label">Category *</label>
                        <select name="category" class="select">
                            ${CLAUSE_CATEGORIES.map(cat => `<option value="${esc(cat)}" ${d.category === cat ? 'selected' : ''}>${esc(cat)}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field">
                        <label class="form-label">Risk rating</label>
                        <select name="riskLevel" class="select">
                            ${['LOW', 'MEDIUM', 'HIGH'].map(r => `<option value="${r}" ${(d.riskLevel || 'LOW') === r ? 'selected' : ''}>${r}</option>`).join('')}
                        </select>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Approved standard text *</label>
                        <textarea name="standardText" class="textarea" rows="5" required>${esc(d.standardText || '')}</textarea>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Fallback / negotiation position (optional)</label>
                        <textarea name="fallbackText" class="textarea" rows="2">${esc(d.fallbackText || '')}</textarea>
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Legal playbook guidance</label>
                        <input name="guidance" class="input" maxlength="600" value="${esc(d.guidance || '')}" placeholder="When reps may accept fallback terms...">
                    </div>
                </form>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="cl-cancel-btn">Cancel</button>
                <button type="submit" form="cl-form" class="btn btn-primary">${d.id ? 'Approve &amp; save version' : 'Save &amp; approve clause'}</button>
            `,
            onMount() {
                document.getElementById('cl-cancel-btn')?.addEventListener('click', closeOverlay);
                document.getElementById('cl-form')?.addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const fd = new FormData(e.target);
                    const payload = {
                        title: fd.get('title'),
                        category: fd.get('category'),
                        riskLevel: fd.get('riskLevel'),
                        standardText: fd.get('standardText'),
                        fallbackText: fd.get('fallbackText'),
                        guidance: fd.get('guidance')
                    };
                    try {
                        if (d.id) {
                            await api.put(`/api/v1/clauses/${d.id}`, payload);
                            showToast('Clause updated & approved', 'success');
                        } else {
                            await api.post('/api/v1/clauses', payload);
                            showToast('Approved clause added', 'success');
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

    container.innerHTML = `<div class="boot-loader"><div class="spinner"></div><span>Loading templates &amp; clauses...</span></div>`;
    await load();
}

export async function openClausePickerModal({ contractId = null, templateId = null, onInsert }) {
    const res = await api.get('/api/v1/clauses?page=0&size=50');
    const items = res.data?.items || [];

    openModal({
        title: 'Insert approved clause',
        maxWidth: '640px',
        bodyHtml: `
            <div style="margin-bottom:12px;">
                <input type="search" class="input" id="cl-pick-search" placeholder="Filter clauses by title or category...">
            </div>
            <div id="cl-pick-list" style="max-height:360px;overflow-y:auto;display:flex;flex-direction:column;gap:8px;">
                ${items.length ? items.map(cl => `
                    <div class="cl-pick-card" data-search="${esc((cl.title + ' ' + cl.category).toLowerCase())}" style="border:1px solid var(--border-default);border-radius:8px;padding:10px 12px;">
                        <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px;">
                            <div>
                                <strong style="font-size:13.5px;">${esc(cl.title)}</strong>
                                <span class="pill pill-gray" style="margin-left:6px;font-size:11px;">${esc(cl.category)}</span>
                            </div>
                            <button type="button" class="btn btn-primary btn-sm cl-pick-use" data-id="${esc(cl.id)}">Insert</button>
                        </div>
                        <div class="muted" style="font-size:12px;line-height:1.45;">${esc(cl.standardText.slice(0, 200))}${cl.standardText.length > 200 ? '...' : ''}</div>
                    </div>
                `).join('') : `<div class="empty-state"><p>No approved clauses available yet. Create them in Templates &amp; Clauses.</p></div>`}
            </div>
        `,
        footerHtml: `<button type="button" class="btn btn-secondary" id="cl-pick-close">Close</button>`,
        onMount() {
            document.getElementById('cl-pick-close')?.addEventListener('click', closeOverlay);
            document.getElementById('cl-pick-search')?.addEventListener('input', (e) => {
                const q = e.target.value.trim().toLowerCase();
                document.querySelectorAll('.cl-pick-card').forEach(card => {
                    card.style.display = !q || card.dataset.search.includes(q) ? 'block' : 'none';
                });
            });
            document.querySelectorAll('.cl-pick-use').forEach(btn => {
                btn.addEventListener('click', async () => {
                    const cl = items.find(x => x.id === btn.dataset.id);
                    if (!cl) return;
                    await api.post(`/api/v1/clauses/${cl.id}/record-use`, { contractId, templateId }).catch(() => {});
                    closeOverlay();
                    showToast(`Inserted "${cl.title}"`, 'success');
                    if (onInsert) onInsert(cl);
                });
            });
        }
    });
}
