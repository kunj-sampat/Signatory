import { api } from '../api.js';
import { esc } from '../utils.js';
import { showToast } from '../components/toast.js';

export async function renderComparePage(container, { preselectVersions = null } = {}) {
    container.innerHTML = `<div class="boot-loader"><div class="spinner"></div><span>Loading comparable contracts...</span></div>`;

    const res = await api.get('/api/v1/contracts/comparable-options');
    const options = res.data || [];

    const state = {
        mode: preselectVersions ? 'versions' : 'contracts',
        viewMode: 'side-by-side',
        onlyChanges: false,
        leftContractId: options[0]?.id || '',
        rightContractId: options[1]?.id || options[0]?.id || '',
        selectedContractForVersions: options[0]?.id || '',
        versionsList: [],
        leftVersionId: preselectVersions?.leftVersionId || '',
        rightVersionId: preselectVersions?.rightVersionId || '',
        result: null
    };

    const loadVersionsForContract = async (cid) => {
        if (!cid) { state.versionsList = []; return; }
        const vRes = await api.get(`/api/v1/contracts/${cid}/versions`);
        state.versionsList = vRes.data || [];
        if (state.versionsList.length >= 2) {
            state.leftVersionId = state.versionsList[1].id;
            state.rightVersionId = state.versionsList[0].id;
        } else if (state.versionsList.length === 1) {
            state.leftVersionId = state.versionsList[0].id;
            state.rightVersionId = state.versionsList[0].id;
        } else {
            state.leftVersionId = '';
            state.rightVersionId = '';
        }
    };

    const runCompare = async () => {
        try {
            let url = '/api/v1/contracts/compare?';
            if (state.mode === 'versions') {
                if (!state.leftVersionId || !state.rightVersionId) {
                    showToast('Select two versions to compare', 'error');
                    return;
                }
                url += `leftVersionId=${encodeURIComponent(state.leftVersionId)}&rightVersionId=${encodeURIComponent(state.rightVersionId)}`;
            } else {
                if (!state.leftContractId || !state.rightContractId) {
                    showToast('Select two contracts with uploaded documents', 'error');
                    return;
                }
                url += `leftContractId=${encodeURIComponent(state.leftContractId)}&rightContractId=${encodeURIComponent(state.rightContractId)}`;
            }
            const cmpRes = await api.get(url);
            state.result = cmpRes.data;
            render();
        } catch (err) {
            showToast(err.message, 'error');
        }
    };

    const render = () => {
        const r = state.result;
        const rows = (r?.rows || []).filter(row => !state.onlyChanges || row.type !== 'UNCHANGED');

        container.innerHTML = `
            <div class="breadcrumb"><span>Intelligence</span><span>/</span><span class="fw-500" style="color:var(--text-primary);">Contract Comparison</span></div>
            <div class="page-header">
                <div>
                    <h1 class="page-title">Contract comparison</h1>
                    <p class="page-subtitle">Compare two contracts or document versions line-by-line to spot added, removed, and modified clauses.</p>
                </div>
            </div>

            <section class="card" style="margin-bottom:14px;">
                <div class="toolbar">
                    <div class="filter-pills">
                        <button type="button" class="filter-pill ${state.mode === 'contracts' ? 'active' : ''}" id="cmp-mode-ctr">Compare two contracts</button>
                        <button type="button" class="filter-pill ${state.mode === 'versions' ? 'active' : ''}" id="cmp-mode-ver">Compare versions of a contract</button>
                    </div>
                    <div style="display:flex;gap:8px;align-items:center;">
                        <label style="font-size:12.5px;display:inline-flex;align-items:center;gap:6px;cursor:pointer;">
                            <input type="checkbox" id="cmp-only-changes" ${state.onlyChanges ? 'checked' : ''}> Show changes only
                        </label>
                    </div>
                </div>

                ${options.length === 0 ? `
                    <div class="empty-state"><h3>No contract documents uploaded yet</h3><p>Upload PDF, DOCX, TXT, or MD documents to at least one contract to compare versions or agreements.</p></div>
                ` : state.mode === 'contracts' ? `
                    <div class="form-grid" style="align-items:end;">
                        <div class="form-field">
                            <label class="form-label">Base contract (Left)</label>
                            <select id="cmp-left-ctr" class="select">
                                ${options.map(o => `<option value="${esc(o.id)}" ${state.leftContractId === o.id ? 'selected' : ''}>${esc(o.contractNumber)} — ${esc(o.title)} (v${o.currentVersionNumber})</option>`).join('')}
                            </select>
                        </div>
                        <div class="form-field">
                            <label class="form-label">Target contract (Right)</label>
                            <select id="cmp-right-ctr" class="select">
                                ${options.map(o => `<option value="${esc(o.id)}" ${state.rightContractId === o.id ? 'selected' : ''}>${esc(o.contractNumber)} — ${esc(o.title)} (v${o.currentVersionNumber})</option>`).join('')}
                            </select>
                        </div>
                    </div>
                    <div style="margin-top:12px;">
                        <button type="button" class="btn btn-primary" id="cmp-run-btn">Compare agreements</button>
                    </div>
                ` : `
                    <div class="form-grid" style="align-items:end;">
                        <div class="form-field full">
                            <label class="form-label">Select contract</label>
                            <select id="cmp-ver-ctr" class="select">
                                ${options.map(o => `<option value="${esc(o.id)}" ${state.selectedContractForVersions === o.id ? 'selected' : ''}>${esc(o.contractNumber)} — ${esc(o.title)} (${o.currentVersionNumber} versions)</option>`).join('')}
                            </select>
                        </div>
                        <div class="form-field">
                            <label class="form-label">Baseline version (Left)</label>
                            <select id="cmp-left-ver" class="select">
                                ${state.versionsList.map(v => `<option value="${esc(v.id)}" ${state.leftVersionId === v.id ? 'selected' : ''}>v${v.versionNumber} — ${esc(v.fileName)}</option>`).join('')}
                            </select>
                        </div>
                        <div class="form-field">
                            <label class="form-label">Updated version (Right)</label>
                            <select id="cmp-right-ver" class="select">
                                ${state.versionsList.map(v => `<option value="${esc(v.id)}" ${state.rightVersionId === v.id ? 'selected' : ''}>v${v.versionNumber} — ${esc(v.fileName)}</option>`).join('')}
                            </select>
                        </div>
                    </div>
                    <div style="margin-top:12px;">
                        <button type="button" class="btn btn-primary" id="cmp-run-btn">Compare versions</button>
                    </div>
                `}
            </section>

            ${r ? `
                <section class="card" style="margin-bottom:14px;">
                    <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;margin-bottom:12px;">
                        <div style="display:flex;gap:8px;flex-wrap:wrap;">
                            <span class="pill pill-green tabular">+${r.stats.addedLines} added</span>
                            <span class="pill pill-red tabular">-${r.stats.removedLines} removed</span>
                            <span class="pill pill-amber tabular">~${r.stats.modifiedLines} modified</span>
                            <span class="pill pill-gray tabular">${r.stats.unchangedLines} unchanged</span>
                        </div>
                        <div class="muted" style="font-size:12.5px;">
                            ${esc(r.left.contractNumber)} (v${r.left.versionNumber}) &rarr; ${esc(r.right.contractNumber)} (v${r.right.versionNumber})
                        </div>
                    </div>

                    ${r.metadataDiffs?.length ? `
                        <div style="margin-bottom:16px;">
                            <div class="card-kicker" style="margin-bottom:8px;">Contract metadata comparison</div>
                            <div class="table-wrap">
                                <table class="table">
                                    <thead><tr><th>Field</th><th>${esc(r.left.contractNumber)}</th><th>${esc(r.right.contractNumber)}</th></tr></thead>
                                    <tbody>
                                        ${r.metadataDiffs.map(m => `
                                            <tr style="${m.changed ? 'background:#fffbeb;' : ''}">
                                                <td class="fw-500">${esc(m.field)}</td>
                                                <td>${esc(m.leftValue)}</td>
                                                <td class="${m.changed ? 'fw-600' : ''}">${esc(m.rightValue)}</td>
                                            </tr>
                                        `).join('')}
                                    </tbody>
                                </table>
                            </div>
                        </div>
                    ` : ''}

                    <div class="table-wrap" style="border:1px solid var(--border-subtle);border-radius:var(--radius-md);max-height:520px;overflow:auto;">
                        <table class="diff-table">
                            <thead>
                                <tr style="background:#fafaf9;border-bottom:1px solid var(--border-default);">
                                    <th style="width:42px;padding:6px 8px;">#</th>
                                    <th style="width:48%;padding:6px 8px;text-align:left;">${esc(r.left.fileName)} (v${r.left.versionNumber})</th>
                                    <th style="width:42px;padding:6px 8px;">#</th>
                                    <th style="width:48%;padding:6px 8px;text-align:left;">${esc(r.right.fileName)} (v${r.right.versionNumber})</th>
                                </tr>
                            </thead>
                            <tbody>
                                ${rows.length ? rows.map(row => {
                                    const lCls = row.type === 'REMOVED' ? 'diff-removed' : row.type === 'MODIFIED' ? 'diff-modified-left' : '';
                                    const rCls = row.type === 'ADDED' ? 'diff-added' : row.type === 'MODIFIED' ? 'diff-modified-right' : '';
                                    return `
                                        <tr>
                                            <td class="diff-line-no">${row.leftLine ?? ''}</td>
                                            <td class="${lCls}">${esc(row.leftText)}</td>
                                            <td class="diff-line-no">${row.rightLine ?? ''}</td>
                                            <td class="${rCls}">${esc(row.rightText)}</td>
                                        </tr>
                                    `;
                                }).join('') : `<tr><td colspan="4" class="muted" style="text-align:center;padding:24px;">No textual differences found between the selected documents.</td></tr>`}
                            </tbody>
                        </table>
                    </div>
                </section>
            ` : ''}
        `;

        document.getElementById('cmp-mode-ctr')?.addEventListener('click', () => { state.mode = 'contracts'; render(); });
        document.getElementById('cmp-mode-ver')?.addEventListener('click', async () => {
            state.mode = 'versions';
            await loadVersionsForContract(state.selectedContractForVersions);
            render();
        });
        document.getElementById('cmp-only-changes')?.addEventListener('change', (e) => { state.onlyChanges = e.target.checked; render(); });
        document.getElementById('cmp-left-ctr')?.addEventListener('change', (e) => { state.leftContractId = e.target.value; });
        document.getElementById('cmp-right-ctr')?.addEventListener('change', (e) => { state.rightContractId = e.target.value; });
        document.getElementById('cmp-ver-ctr')?.addEventListener('change', async (e) => {
            state.selectedContractForVersions = e.target.value;
            await loadVersionsForContract(e.target.value);
            render();
        });
        document.getElementById('cmp-left-ver')?.addEventListener('change', (e) => { state.leftVersionId = e.target.value; });
        document.getElementById('cmp-right-ver')?.addEventListener('change', (e) => { state.rightVersionId = e.target.value; });
        document.getElementById('cmp-run-btn')?.addEventListener('click', runCompare);
    };

    if (preselectVersions) {
        await runCompare();
    } else {
        render();
    }
}
