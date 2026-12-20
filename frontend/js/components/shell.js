import { api } from '../api.js';
import { esc, fmtDateTime } from '../utils.js';
import { openModal, closeOverlay } from './modal.js';
import { showToast } from './toast.js';

const ICONS = {
    search: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>`,
    reports: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M4 20h16M7 16v-5M12 16V7M17 16v-8"/></svg>`,
    audit: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/></svg>`,
    today: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg>`,
    contracts: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6M8 13h8M8 17h5"/></svg>`,
    templates: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18M9 21V9"/></svg>`,
    counterparties: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>`,
    obligations: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M9 11l3 3L22 4"/><path d="M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11"/></svg>`,
    approvals: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/><path d="m9 12 2 2 4-4"/></svg>`,
    signatures: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>`,
    renewals: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/></svg>`,
    compare: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M16 3h5v5M4 20 21 3M21 16v5h-5M15 15l6 6M4 4l5 5"/></svg>`,
    settings: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.77 1.02 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>`,
    bell: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>`
};

export function renderShell({ route, session, savedViews = [], unreadCount = 0, callout = null, onNavigate, onOpenContract, onRefreshShell }) {
    const companyName = session?.company?.name || 'Signatory';
    const user = session?.user || {};
    const canViewAudit = ['ADMIN', 'LEGAL_MANAGER', 'APPROVER', 'EMPLOYEE'].includes(user.role);
    const calloutDismissed = sessionStorage.getItem('sig_callout_dismissed') === '1';

    const navItem = (id, label, icon, extra = '') => `
        <button type="button" class="nav-item ${route === id ? 'active' : ''}" data-route="${esc(id)}">
            <span class="nav-item-left">${icon}<span>${esc(label)}</span></span>
            ${extra}
        </button>
    `;

    return `
        <div class="app-shell">
            <div class="sidebar-backdrop" id="sidebar-backdrop"></div>
            <aside class="sidebar" id="app-sidebar">
                <div class="workspace-switcher" id="workspace-switcher-btn" title="${esc(user.email || '')}">
                    <span class="workspace-brand">
                        <img src="/assets/logo-mark.svg" alt="Signatory" class="brand-mark-img">
                        <span class="brand-name">${esc(companyName)}</span>
                    </span>
                    <span class="muted" style="font-size:12px;">&#8964;</span>
                </div>

                <div class="nav-section">
                    <button type="button" class="nav-item" id="quick-search-btn">
                        <span class="nav-item-left">${ICONS.search}<span>Search</span></span>
                        <span class="kbd-badge">/</span>
                    </button>
                    <button type="button" class="nav-item" id="notif-center-btn">
                        <span class="nav-item-left">${ICONS.bell}<span>Notifications</span></span>
                        ${unreadCount > 0 ? `<span class="nav-count-badge tabular">${unreadCount}</span>` : ''}
                    </button>
                    ${navItem('analytics', 'Reports', ICONS.reports)}
                    ${canViewAudit ? navItem('audit', 'Audit Logs', ICONS.audit) : ''}
                </div>

                <div class="nav-divider"></div>

                <div class="nav-section">
                    ${navItem('today', 'Today', ICONS.today)}
                    ${navItem('contracts', 'Contracts', ICONS.contracts)}
                    ${navItem('templates', 'Templates & Clauses', ICONS.templates)}
                    ${navItem('counterparties', 'Counterparties', ICONS.counterparties)}
                    ${navItem('obligations', 'Obligations', ICONS.obligations)}
                    ${navItem('approvals', 'Approvals', ICONS.approvals)}
                    ${navItem('signatures', 'Signatures', ICONS.signatures)}
                    ${navItem('renewals', 'Renewals', ICONS.renewals)}
                    ${navItem('compare', 'Compare', ICONS.compare)}
                    ${navItem('settings', 'Settings', ICONS.settings)}
                </div>

                <div class="nav-divider"></div>

                <div class="nav-section" id="saved-views-list">
                    ${savedViews.map(v => `
                        <div class="saved-view-row">
                            <button type="button" class="nav-item saved-view-btn" data-view-id="${esc(v.id)}" style="flex:1;">
                                <span class="nav-item-left">
                                    <span class="folder-dot ${esc(v.color || 'blue')}"></span>
                                    <span>${esc(v.name)}</span>
                                </span>
                            </button>
                            ${user.role !== 'VIEWER' ? `<button type="button" class="saved-view-del" data-del-view="${esc(v.id)}" title="Delete view">&times;</button>` : ''}
                        </div>
                    `).join('')}
                    ${user.role !== 'VIEWER' ? `
                        <button type="button" class="nav-item" id="create-view-btn" style="color:var(--text-muted);">
                            <span class="nav-item-left">
                                <span style="width:16px;text-align:center;font-size:15px;">+</span>
                                <span>Create view</span>
                            </span>
                        </button>
                    ` : ''}
                </div>

                <div class="sidebar-spacer"></div>

                ${callout && !calloutDismissed ? `
                    <div class="sidebar-callout" id="sidebar-callout">
                        <button type="button" class="sidebar-callout-close" id="dismiss-callout-btn" aria-label="Dismiss">&times;</button>
                        <div class="sidebar-callout-icon">
                            <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
                                <path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/>
                            </svg>
                        </div>
                        <p class="sidebar-callout-title">${esc(callout.heading)}</p>
                        <p class="sidebar-callout-desc">${esc(callout.description)}</p>
                        <button type="button" class="btn btn-secondary btn-sm btn-block" id="callout-open-btn">Open agreement</button>
                    </div>
                ` : ''}
            </aside>

            <div class="main-wrapper">
                <div class="topbar-mobile">
                    <button type="button" class="btn btn-secondary btn-sm" id="mobile-menu-btn">Menu</button>
                    <span class="fw-600">${esc(companyName)}</span>
                    <button type="button" class="btn btn-ghost btn-sm" id="mobile-notif-btn">
                        Alerts ${unreadCount > 0 ? `(${unreadCount})` : ''}
                    </button>
                </div>
                <main class="page-container" id="page-content">
                    <div class="boot-loader"><div class="spinner"></div><span>Loading workspace...</span></div>
                </main>
            </div>
        </div>
    `;
}

export function bindShellEvents({ session, savedViews = [], callout = null, onNavigate, onApplySavedView, onOpenContract, onLogout, onRefreshShell }) {
    const sidebar = document.getElementById('app-sidebar');
    const backdrop = document.getElementById('sidebar-backdrop');
    const toggleMobile = (open) => {
        sidebar?.classList.toggle('open', open);
        backdrop?.classList.toggle('open', open);
    };

    document.getElementById('mobile-menu-btn')?.addEventListener('click', () => toggleMobile(true));
    backdrop?.addEventListener('click', () => toggleMobile(false));

    document.querySelectorAll('.nav-item[data-route]').forEach(btn => {
        btn.addEventListener('click', () => {
            toggleMobile(false);
            onNavigate(btn.dataset.route);
        });
    });

    document.querySelectorAll('.saved-view-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            const view = savedViews.find(v => v.id === btn.dataset.viewId);
            if (view) {
                toggleMobile(false);
                onApplySavedView(view);
            }
        });
    });

    document.querySelectorAll('.saved-view-del').forEach(btn => {
        btn.addEventListener('click', async (e) => {
            e.stopPropagation();
            try {
                await api.del(`/api/v1/workspace/saved-views/${btn.dataset.delView}`);
                showToast('Saved view removed');
                onRefreshShell();
            } catch (err) {
                showToast(err.message, 'error');
            }
        });
    });

    document.getElementById('create-view-btn')?.addEventListener('click', () => {
        openCreateViewModal(onRefreshShell);
    });

    document.getElementById('dismiss-callout-btn')?.addEventListener('click', () => {
        sessionStorage.setItem('sig_callout_dismissed', '1');
        document.getElementById('sidebar-callout')?.remove();
    });

    document.getElementById('callout-open-btn')?.addEventListener('click', () => {
        if (callout?.contractId) onOpenContract(callout.contractId);
    });

    document.getElementById('quick-search-btn')?.addEventListener('click', () => openQuickSearchModal(onOpenContract));
    document.getElementById('notif-center-btn')?.addEventListener('click', () => openNotificationsModal(onOpenContract, onRefreshShell));
    document.getElementById('mobile-notif-btn')?.addEventListener('click', () => openNotificationsModal(onOpenContract, onRefreshShell));

    document.getElementById('workspace-switcher-btn')?.addEventListener('click', () => {
        const u = session?.user || {};
        openModal({
            title: 'Workspace & Session',
            maxWidth: '420px',
            bodyHtml: `
                <div style="display:flex;flex-direction:column;gap:10px;">
                    <div><div class="muted" style="font-size:12px;">Company Workspace</div><div class="fw-600">${esc(session?.company?.name)}</div></div>
                    <div><div class="muted" style="font-size:12px;">Signed in as</div><div class="fw-500">${esc(u.fullName)} (${esc(u.email)})</div></div>
                    <div><div class="muted" style="font-size:12px;">Workspace Role</div><div><span class="pill pill-blue">${esc(u.role?.replace(/_/g, ' '))}</span></div></div>
                </div>
            `,
            footerHtml: `
                <button type="button" class="btn btn-secondary" id="ws-settings-go">Workspace settings</button>
                <button type="button" class="btn btn-danger" id="ws-logout-btn">Sign out</button>
            `,
            onMount() {
                document.getElementById('ws-settings-go')?.addEventListener('click', () => {
                    closeOverlay();
                    onNavigate('settings');
                });
                document.getElementById('ws-logout-btn')?.addEventListener('click', () => {
                    closeOverlay();
                    onLogout();
                });
            }
        });
    });
}

export function openQuickSearchModal(onOpenContract) {
    openModal({
        title: 'Quick search',
        maxWidth: '560px',
        bodyHtml: `
            <div class="form-field" style="margin-bottom:12px;">
                <input type="search" id="global-search-input" class="input" placeholder="Search contracts by title, number, counterparty, or document text..." autofocus>
            </div>
            <div id="global-search-results" class="muted" style="font-size:13px;">Type at least 2 characters to search across metadata and extracted contract text.</div>
        `,
        onMount() {
            const input = document.getElementById('global-search-input');
            const resultsBox = document.getElementById('global-search-results');
            let timer = null;
            input?.focus();
            input?.addEventListener('input', () => {
                clearTimeout(timer);
                const q = input.value.trim();
                if (q.length < 2) {
                    resultsBox.innerHTML = `<span class="muted">Type at least 2 characters to search...</span>`;
                    return;
                }
                resultsBox.innerHTML = `<div class="spinner"></div>`;
                timer = setTimeout(async () => {
                    try {
                        const res = await api.get(`/api/v1/contracts?query=${encodeURIComponent(q)}&size=8`);
                        const items = res.data?.contracts?.items || [];
                        if (items.length === 0) {
                            resultsBox.innerHTML = `<div class="muted">No matching contracts found.</div>`;
                            return;
                        }
                        resultsBox.innerHTML = items.map(c => `
                            <div class="table-row-link" data-cid="${esc(c.id)}" style="display:flex;justify-content:space-between;align-items:center;padding:9px 8px;border-bottom:1px solid var(--border-subtle);cursor:pointer;">
                                <div>
                                    <div class="fw-600" style="color:var(--text-primary);">${esc(c.title)}</div>
                                    <div class="muted" style="font-size:12px;">${esc(c.contractNumber)} &middot; ${esc(c.counterpartyName)}</div>
                                </div>
                                <span class="btn btn-secondary btn-sm">Open</span>
                            </div>
                        `).join('');
                        resultsBox.querySelectorAll('[data-cid]').forEach(row => {
                            row.addEventListener('click', () => {
                                closeOverlay();
                                onOpenContract(row.dataset.cid);
                            });
                        });
                    } catch (err) {
                        resultsBox.innerHTML = `<span class="text-red">${esc(err.message)}</span>`;
                    }
                }, 220);
            });
        }
    });
}

async function openNotificationsModal(onOpenContract, onRefreshShell) {
    openModal({
        title: 'Notification centre',
        maxWidth: '580px',
        bodyHtml: `<div id="notif-modal-body"><div class="spinner"></div></div>`,
        footerHtml: `<button type="button" class="btn btn-secondary btn-sm" id="mark-all-read-btn">Mark all as read</button>`,
        async onMount() {
            const box = document.getElementById('notif-modal-body');
            const load = async () => {
                const res = await api.get('/api/v1/notifications?size=25');
                const items = res.data?.notifications?.items || [];
                if (items.length === 0) {
                    box.innerHTML = `<div class="empty-state"><h3>You're all caught up</h3><p>No notifications right now.</p></div>`;
                    return;
                }
                box.innerHTML = items.map(n => `
                    <div style="padding:10px 8px;border-bottom:1px solid var(--border-subtle);display:flex;justify-content:space-between;gap:12px;background:${n.read ? 'transparent' : '#fafaf8'};">
                        <div>
                            <div style="display:flex;align-items:center;gap:6px;">
                                ${!n.read ? '<span class="status-dot dot-blue"></span>' : ''}
                                <strong style="font-size:13px;">${esc(n.title)}</strong>
                                <span class="pill pill-gray" style="font-size:11px;">${esc(n.category)}</span>
                            </div>
                            <div class="text-secondary" style="font-size:12.5px;margin-top:3px;">${esc(n.message)}</div>
                            <div class="muted" style="font-size:11.5px;margin-top:4px;">${fmtDateTime(n.createdAt)}</div>
                        </div>
                        <div style="display:flex;flex-direction:column;gap:4px;align-items:flex-end;">
                            ${n.entityId && n.entityType === 'CONTRACT' ? `<button type="button" class="btn btn-secondary btn-sm notif-open" data-nid="${esc(n.id)}" data-cid="${esc(n.entityId)}">Open</button>` : ''}
                            ${!n.read ? `<button type="button" class="btn btn-ghost btn-sm notif-read" data-nid="${esc(n.id)}">Read</button>` : ''}
                        </div>
                    </div>
                `).join('');

                box.querySelectorAll('.notif-open').forEach(btn => {
                    btn.addEventListener('click', async () => {
                        await api.patch(`/api/v1/notifications/${btn.dataset.nid}/read`).catch(() => {});
                        closeOverlay();
                        onRefreshShell();
                        onOpenContract(btn.dataset.cid);
                    });
                });
                box.querySelectorAll('.notif-read').forEach(btn => {
                    btn.addEventListener('click', async () => {
                        await api.patch(`/api/v1/notifications/${btn.dataset.nid}/read`);
                        await load();
                        onRefreshShell();
                    });
                });
            };

            try {
                await load();
            } catch (err) {
                box.innerHTML = `<div class="text-red">${esc(err.message)}</div>`;
            }

            document.getElementById('mark-all-read-btn')?.addEventListener('click', async () => {
                await api.patch('/api/v1/notifications/read-all');
                showToast('All notifications marked as read');
                await load();
                onRefreshShell();
            });
        }
    });
}

function openCreateViewModal(onRefreshShell) {
    openModal({
        title: 'Create saved view',
        maxWidth: '420px',
        bodyHtml: `
            <form id="create-view-form" class="form-grid">
                <div class="form-field full">
                    <label class="form-label">View name</label>
                    <input name="name" class="input" required maxlength="100" placeholder="e.g. High-value renewals">
                </div>
                <div class="form-field">
                    <label class="form-label">Filter status</label>
                    <select name="status" class="select">
                        <option value="">All active</option>
                        <option value="ACTIVE">Active</option>
                        <option value="PENDING_APPROVAL">Pending approval</option>
                        <option value="EXPIRING_SOON">Expiring soon</option>
                        <option value="EXPIRED">Expired</option>
                        <option value="DRAFT">Draft</option>
                    </select>
                </div>
                <div class="form-field">
                    <label class="form-label">Folder color</label>
                    <select name="color" class="select">
                        <option value="blue">Blue</option>
                        <option value="orange">Orange</option>
                        <option value="green">Green</option>
                        <option value="red">Red</option>
                        <option value="gray">Gray</option>
                    </select>
                </div>
            </form>
        `,
        footerHtml: `
            <button type="button" class="btn btn-secondary" id="cv-cancel">Cancel</button>
            <button type="submit" form="create-view-form" class="btn btn-primary">Save view</button>
        `,
        onMount() {
            document.getElementById('cv-cancel')?.addEventListener('click', closeOverlay);
            document.getElementById('create-view-form')?.addEventListener('submit', async (e) => {
                e.preventDefault();
                const fd = new FormData(e.target);
                const status = fd.get('status');
                try {
                    await api.post('/api/v1/workspace/saved-views', {
                        name: fd.get('name'),
                        color: fd.get('color'),
                        targetPage: 'contracts',
                        filterParams: status ? { status } : {}
                    });
                    closeOverlay();
                    showToast('Saved view created', 'success');
                    onRefreshShell();
                } catch (err) {
                    showToast(err.message, 'error');
                }
            });
        }
    });
}
