const SESSION_KEY = 'signatory_session_v1';

class ApiClient {
    constructor() {
        this.session = this.loadSession();
        this.refreshPromise = null;
        this.inflightGets = new Map();
        this.responseCache = new Map();
        this.onAuthExpired = null;
    }

    loadSession() {
        try {
            const raw = localStorage.getItem(SESSION_KEY);
            return raw ? JSON.parse(raw) : null;
        } catch {
            return null;
        }
    }

    setSession(authData) {
        this.session = authData;
        if (authData) {
            localStorage.setItem(SESSION_KEY, JSON.stringify(authData));
        } else {
            localStorage.removeItem(SESSION_KEY);
        }
    }

    clearSession() {
        this.responseCache.clear();
        this.setSession(null);
    }

    isAuthenticated() {
        return Boolean(this.session && this.session.accessToken);
    }

    async request(path, options = {}, retry = true) {
        const headers = new Headers(options.headers || {});
        if (this.session?.accessToken) {
            headers.set('Authorization', `Bearer ${this.session.accessToken}`);
        }
        if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) {
            headers.set('Content-Type', 'application/json');
        }

        const res = await fetch(path, { ...options, headers });

        if (res.status === 401 && retry && this.session?.refreshToken && !path.startsWith('/api/v1/auth/')) {
            const refreshed = await this.refreshAccessToken();
            if (refreshed) {
                return this.request(path, options, false);
            }
            this.clearSession();
            if (this.onAuthExpired) this.onAuthExpired();
            throw new Error('Your session expired. Please sign in again.');
        }

        const contentType = res.headers.get('content-type') || '';
        const payload = contentType.includes('application/json') ? await res.json() : null;

        if (!res.ok) {
            const msg = payload?.message || `Request failed (${res.status})`;
            const err = new Error(msg);
            err.status = res.status;
            err.details = payload?.data || null;
            throw err;
        }

        return payload;
    }

    async refreshAccessToken() {
        if (this.refreshPromise) return this.refreshPromise;
        this.refreshPromise = (async () => {
            try {
                const res = await fetch('/api/v1/auth/refresh', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ refreshToken: this.session.refreshToken })
                });
                if (!res.ok) return false;
                const json = await res.json();
                if (json?.data?.accessToken) {
                    this.setSession(json.data);
                    return true;
                }
                return false;
            } catch {
                return false;
            } finally {
                this.refreshPromise = null;
            }
        })();
        return this.refreshPromise;
    }

    get(path, { signal } = {}) {
        if (!signal && this.inflightGets.has(path)) {
            return this.inflightGets.get(path);
        }
        const p = this.request(path, { method: 'GET', signal })
            .finally(() => this.inflightGets.delete(path));
        if (!signal) {
            this.inflightGets.set(path, p);
        }
        return p;
    }

    async getCached(path, ttlMs = 30000) {
        const hit = this.responseCache.get(path);
        if (hit && hit.expiresAt > Date.now()) {
            return hit.data;
        }
        const data = await this.get(path);
        this.responseCache.set(path, { data, expiresAt: Date.now() + ttlMs });
        return data;
    }

    invalidateCache(prefix = '') {
        if (!prefix) {
            this.responseCache.clear();
            return;
        }
        for (const key of this.responseCache.keys()) {
            if (key.startsWith(prefix)) this.responseCache.delete(key);
        }
    }

    post(path, body, { idempotencyKey } = {}) {
        this.invalidateCache();
        const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {};
        return this.request(path, { method: 'POST', headers, body: body ? JSON.stringify(body) : undefined });
    }

    put(path, body) {
        this.invalidateCache();
        return this.request(path, { method: 'PUT', body: JSON.stringify(body) });
    }

    patch(path, body) {
        this.invalidateCache();
        return this.request(path, { method: 'PATCH', body: body ? JSON.stringify(body) : undefined });
    }

    del(path) {
        this.invalidateCache();
        return this.request(path, { method: 'DELETE' });
    }

    upload(path, formData, { idempotencyKey } = {}) {
        this.invalidateCache();
        const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {};
        return this.request(path, { method: 'POST', headers, body: formData });
    }

    async fetchBlob(path) {
        const headers = new Headers();
        if (this.session?.accessToken) {
            headers.set('Authorization', `Bearer ${this.session.accessToken}`);
        }
        let res = await fetch(path, { headers });
        if (res.status === 401 && this.session?.refreshToken) {
            const ok = await this.refreshAccessToken();
            if (ok) {
                headers.set('Authorization', `Bearer ${this.session.accessToken}`);
                res = await fetch(path, { headers });
            }
        }
        if (!res.ok) {
            throw new Error('Could not load document.');
        }
        const disp = res.headers.get('content-disposition') || '';
        const filename = parseContentDispositionFilename(disp) || 'document';
        const contentType = res.headers.get('content-type') || 'application/octet-stream';
        const blob = await res.blob();
        return { blob, filename, contentType };
    }

    async download(path, fallbackName = 'download') {
        const { blob, filename } = await this.fetchBlob(path);
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = (filename && filename !== 'document') ? filename : fallbackName;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
}

function parseContentDispositionFilename(disp) {
    if (!disp) return '';
    // Prefer RFC 5987 filename*=UTF-8''...
    const extMatch = disp.match(/filename\*\s*=\s*UTF-8''([^;\r\n]+)/i);
    if (extMatch && extMatch[1]) {
        try {
            return decodeURIComponent(extMatch[1].trim().replace(/^["']|["']$/g, ''));
        } catch {
            return extMatch[1].trim();
        }
    }
    const stdMatch = disp.match(/filename\s*=\s*"([^"]+)"/i) || disp.match(/filename\s*=\s*([^;\r\n]+)/i);
    if (stdMatch && stdMatch[1]) {
        let name = stdMatch[1].trim();
        if (/^=\?UTF-8\?/i.test(name)) {
            name = name.replace(/^=\?UTF-8\?[QB]\?/i, '').replace(/\?=$/, '');
        }
        return name;
    }
    return '';
}

export const api = new ApiClient();
