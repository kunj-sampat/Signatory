import { api } from './api.js';
import { renderShell, bindShellEvents, openQuickSearchModal } from './components/shell.js';
import { showToast } from './components/toast.js';
import { mountChatbot, unmountChatbot } from './components/chatbot.js';
import { renderLandingPage } from './pages/landing.js';
import { renderAuthPage } from './pages/auth.js';
import { renderDashboardPage } from './pages/dashboard.js';
import { renderContractsPage, openContractDetailDrawer } from './pages/contracts.js';
import { renderTemplatesPage } from './pages/templates.js';
import { renderCounterpartiesPage } from './pages/counterparties.js';
import { renderApprovalsPage } from './pages/approvals.js';
import { renderObligationsPage } from './pages/obligations.js';
import { renderRenewalsPage } from './pages/renewals.js';
import { renderComparePage } from './pages/compare.js';
import { renderAnalyticsPage } from './pages/analytics.js';
import { renderAuditPage } from './pages/audit.js';
import { renderSettingsPage } from './pages/settings.js';
import { renderSignaturesPage, renderPublicSignPage } from './pages/signatures.js';

const VALID_ROUTES = new Set([
    'today', 'contracts', 'templates', 'counterparties', 'obligations',
    'approvals', 'signatures', 'renewals', 'compare', 'analytics', 'audit', 'settings'
]);

const appState = {
    route: 'today',
    authMode: 'landing',
    authToken: '',
    savedViews: [],
    unreadCount: 0,
    urgentCallout: null,
    contractFilters: {},
    selectedCounterpartyId: null,
    compareVersions: null
};

const root = document.getElementById('app-root');

function parseHash() {
    const raw = window.location.hash.replace(/^#/, '');
    const [path, queryStr] = raw.split('?');
    const params = new URLSearchParams(queryStr || '');
    return { path: path || '', params };
}

api.onAuthExpired = () => {
    unmountChatbot();
    showToast('Session expired. Please sign in again.', 'error');
    boot();
};

document.addEventListener('keydown', (e) => {
    if (e.key === '/' && api.isAuthenticated() && !['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName)) {
        e.preventDefault();
        openQuickSearchModal(handleOpenContract);
    }
});

window.addEventListener('hashchange', () => {
    const { path, params } = parseHash();
    if (path === 'sign') {
        unmountChatbot();
        renderPublicSignPage(root, { token: params.get('token') || '', onDone: () => { window.location.hash = 'today'; boot(); } });
        return;
    }
    if (['reset-password', 'accept-invite', 'forgot-password', 'login', 'register', 'verify-pending'].includes(path)) {
        unmountChatbot();
        appState.authMode = path;
        appState.authToken = params.get('token') || '';
        renderAuth();
        return;
    }
    if (!api.isAuthenticated()) {
        unmountChatbot();
        if (!path || path === 'landing') {
            renderLanding();
        }
        return;
    }
    if (VALID_ROUTES.has(path) && path !== appState.route) {
        appState.route = path;
        renderWorkspace();
    }
});

async function refreshSessionInfo() {
    const meRes = await api.get('/api/v1/auth/me');
    const updated = { ...api.session, user: meRes.data.user, company: meRes.data.company };
    api.setSession(updated);
}

async function fetchShellMetadata() {
    const [viewsRes, unreadRes] = await Promise.all([
        api.get('/api/v1/workspace/saved-views').catch(() => ({ data: [] })),
        api.get('/api/v1/notifications/unread-count').catch(() => ({ data: { unreadCount: 0 } }))
    ]);
    appState.savedViews = viewsRes.data || [];
    appState.unreadCount = unreadRes.data?.unreadCount || 0;
}

function handleNavigate(route) {
    if (!VALID_ROUTES.has(route)) route = 'today';
    appState.route = route;
    appState.contractFilters = {};
    appState.selectedCounterpartyId = null;
    appState.compareVersions = null;
    window.location.hash = route;
    renderWorkspace();
}

function handleOpenCounterparty(counterpartyId) {
    appState.route = 'counterparties';
    appState.selectedCounterpartyId = counterpartyId;
    window.location.hash = 'counterparties';
    renderWorkspace();
}

function handleApplySavedView(view) {
    appState.route = view.targetPage || 'contracts';
    appState.contractFilters = view.filterParams || {};
    window.location.hash = appState.route;
    renderWorkspace();
}

function handleOpenContract(contractId) {
    const role = api.session?.user?.role;
    openContractDetailDrawer(contractId, {
        canEdit: ['ADMIN', 'LEGAL_MANAGER', 'EMPLOYEE'].includes(role),
        canArchive: ['ADMIN', 'LEGAL_MANAGER'].includes(role),
        onChanged: () => renderWorkspace(),
        onOpenCounterparty: handleOpenCounterparty,
        onNavigateToCompare: (leftVersionId, rightVersionId) => {
            appState.compareVersions = { leftVersionId, rightVersionId };
            appState.route = 'compare';
            window.location.hash = 'compare';
            renderWorkspace();
        }
    });
}

async function handleLogout() {
    try {
        await api.post('/api/v1/auth/logout', { refreshToken: api.session?.refreshToken });
    } catch { /* ignore */ }
    api.clearSession();
    unmountChatbot();
    appState.authMode = 'landing';
    appState.authToken = '';
    window.location.hash = '';
    renderLanding();
}

function renderLanding() {
    unmountChatbot();
    window.scrollTo({ top: 0, behavior: 'auto' });
    renderLandingPage(root, {
        onNavigateAuth: (mode) => {
            appState.authMode = mode;
            appState.authToken = '';
            window.location.hash = mode;
            renderAuth();
        }
    });
}

function renderAuth() {
    unmountChatbot();
    if (appState.authMode === 'landing') {
        window.location.hash = '';
        renderLanding();
        return;
    }
    renderAuthPage(root, {
        mode: appState.authMode,
        token: appState.authToken,
        onSwitchMode: (nextMode) => {
            if (nextMode === 'landing') {
                appState.authMode = 'landing';
                window.location.hash = '';
                renderLanding();
                return;
            }
            appState.authMode = nextMode;
            appState.authToken = '';
            window.location.hash = nextMode;
            renderAuth();
        },
        onSuccess: async () => {
            appState.route = 'today';
            window.location.hash = 'today';
            await fetchShellMetadata();
            await renderWorkspace();
        }
    });
}

async function renderWorkspace() {
    const session = api.session;
    root.innerHTML = renderShell({
        route: appState.route,
        session,
        savedViews: appState.savedViews,
        unreadCount: appState.unreadCount,
        callout: appState.urgentCallout,
        onNavigate: handleNavigate,
        onOpenContract: handleOpenContract,
        onRefreshShell: async () => {
            await fetchShellMetadata();
            renderWorkspace();
        }
    });

    bindShellEvents({
        session,
        savedViews: appState.savedViews,
        callout: appState.urgentCallout,
        onNavigate: handleNavigate,
        onApplySavedView: handleApplySavedView,
        onOpenContract: handleOpenContract,
        onLogout: handleLogout,
        onRefreshShell: async () => {
            await fetchShellMetadata();
            renderWorkspace();
        }
    });

    mountChatbot();

    const pageEl = document.getElementById('page-content');
    const ctx = {
        session,
        onNavigate: handleNavigate,
        onOpenContract: handleOpenContract,
        onOpenCounterparty: handleOpenCounterparty,
        onSessionRefresh: refreshSessionInfo
    };

    switch (appState.route) {
        case 'today':
            await renderDashboardPage(pageEl, {
                ...ctx,
                onCalloutUpdate: (callout) => {
                    appState.urgentCallout = callout;
                }
            });
            break;
        case 'contracts':
            await renderContractsPage(pageEl, {
                session,
                initialFilters: appState.contractFilters,
                onOpenCounterparty: handleOpenCounterparty,
                onRefreshShell: async () => {
                    await fetchShellMetadata();
                    renderWorkspace();
                },
                onNavigateToCompare: (leftVersionId, rightVersionId) => {
                    appState.compareVersions = { leftVersionId, rightVersionId };
                    appState.route = 'compare';
                    window.location.hash = 'compare';
                    renderWorkspace();
                }
            });
            break;
        case 'templates':
            await renderTemplatesPage(pageEl, ctx);
            break;
        case 'counterparties':
            await renderCounterpartiesPage(pageEl, { ...ctx, initialCounterpartyId: appState.selectedCounterpartyId });
            break;
        case 'obligations':
            await renderObligationsPage(pageEl, ctx);
            break;
        case 'approvals':
            await renderApprovalsPage(pageEl, ctx);
            break;
        case 'signatures':
            await renderSignaturesPage(pageEl, ctx);
            break;
        case 'renewals':
            await renderRenewalsPage(pageEl, ctx);
            break;
        case 'compare':
            await renderComparePage(pageEl, { preselectVersions: appState.compareVersions });
            break;
        case 'analytics':
            await renderAnalyticsPage(pageEl, ctx);
            break;
        case 'audit':
            await renderAuditPage(pageEl);
            break;
        case 'settings':
            await renderSettingsPage(pageEl, ctx);
            break;
        default:
            await renderDashboardPage(pageEl, ctx);
    }
}

async function boot() {
    const { path, params } = parseHash();

    if (path === 'sign') {
        unmountChatbot();
        renderPublicSignPage(root, { token: params.get('token') || '', onDone: () => { window.location.hash = 'today'; boot(); } });
        return;
    }

    if (['reset-password', 'accept-invite'].includes(path)) {
        appState.authMode = path;
        appState.authToken = params.get('token') || '';
        renderAuth();
        return;
    }

    if (!api.isAuthenticated()) {
        if (['register', 'verify-pending', 'forgot-password', 'login'].includes(path)) {
            appState.authMode = path;
            renderAuth();
        } else {
            appState.authMode = 'landing';
            renderLanding();
        }
        return;
    }

    if (VALID_ROUTES.has(path)) {
        appState.route = path;
    }

    try {
        const preload = appState.route === 'today' ? api.get('/api/v1/dashboard').catch(() => null) : Promise.resolve(null);
        await Promise.all([refreshSessionInfo(), fetchShellMetadata(), preload]);
        await renderWorkspace();
    } catch {
        api.clearSession();
        renderLanding();
    }
}

boot();
