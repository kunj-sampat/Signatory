export function esc(val) {
    if (val === null || val === undefined) return '';
    return String(val)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}

export function fmtMoney(value, currency = 'USD') {
    const num = Number(value || 0);
    try {
        return new Intl.NumberFormat('en-US', {
            style: 'currency',
            currency: currency || 'USD',
            maximumFractionDigits: num >= 100000 ? 0 : 2
        }).format(num);
    } catch {
        return `${currency || 'USD'} ${num.toLocaleString()}`;
    }
}

export function fmtCompactMoney(value, currency = 'USD') {
    const num = Number(value || 0);
    try {
        return new Intl.NumberFormat('en-US', {
            style: 'currency',
            currency: currency || 'USD',
            notation: num >= 10000 ? 'compact' : 'standard',
            maximumFractionDigits: 1
        }).format(num);
    } catch {
        return fmtMoney(num, currency);
    }
}

export function fmtDate(iso) {
    if (!iso) return '—';
    const d = new Date(iso.length === 10 ? iso + 'T00:00:00' : iso);
    if (Number.isNaN(d.getTime())) return esc(iso);
    return d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
}

export function fmtShortDate(iso) {
    if (!iso) return '—';
    const d = new Date(iso.length === 10 ? iso + 'T00:00:00' : iso);
    if (Number.isNaN(d.getTime())) return esc(iso);
    return d.toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short' });
}

export function fmtDateTime(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return esc(iso);
    return d.toLocaleString('en-GB', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
}

export function fmtBytes(bytes) {
    const b = Number(bytes || 0);
    if (b < 1024) return `${b} B`;
    if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} KB`;
    return `${(b / (1024 * 1024)).toFixed(2)} MB`;
}

export function initials(name) {
    if (!name) return '?';
    const parts = name.trim().split(/\s+/);
    return ((parts[0]?.[0] || '') + (parts[1]?.[0] || '')).toUpperCase() || '?';
}

export function statusPill(status) {
    const s = String(status || '').toUpperCase();
    const map = {
        ACTIVE: ['pill-blue', 'dot-blue', 'Active'],
        APPROVED: ['pill-green', 'dot-green', 'Approved'],
        COMPLETED: ['pill-green', 'dot-green', 'Completed'],
        PENDING_APPROVAL: ['pill-amber', 'dot-amber', 'Pending approval'],
        PENDING: ['pill-amber', 'dot-amber', 'Pending'],
        IN_PROGRESS: ['pill-blue', 'dot-blue', 'In progress'],
        EXPIRING_SOON: ['pill-amber', 'dot-amber', 'Expiring soon'],
        EXPIRED: ['pill-red', 'dot-red', 'Expired'],
        OVERDUE: ['pill-red', 'dot-red', 'Overdue'],
        REJECTED: ['pill-red', 'dot-red', 'Rejected'],
        TERMINATED: ['pill-red', 'dot-red', 'Terminated'],
        DRAFT: ['pill-gray', 'dot-gray', 'Draft'],
        OPEN: ['pill-blue', 'dot-blue', 'Open'],
        WAIVED: ['pill-gray', 'dot-gray', 'Waived'],
        ARCHIVED: ['pill-gray', 'dot-gray', 'Archived'],
        CANCELLED: ['pill-gray', 'dot-gray', 'Cancelled'],
        HIGH: ['pill-red', 'dot-red', 'High'],
        CRITICAL: ['pill-red', 'dot-red', 'Critical'],
        MEDIUM: ['pill-amber', 'dot-amber', 'Medium'],
        LOW: ['pill-green', 'dot-green', 'Low'],
        INACTIVE: ['pill-gray', 'dot-gray', 'Inactive']
    };
    const [cls, dot, label] = map[s] || ['pill-gray', 'dot-gray', s.replace(/_/g, ' ')];
    return `<span class="pill ${cls}"><span class="status-dot ${dot}"></span>${esc(label)}</span>`;
}

export function debounce(fn, wait = 280) {
    let t = null;
    return (...args) => {
        clearTimeout(t);
        t = setTimeout(() => fn(...args), wait);
    };
}
