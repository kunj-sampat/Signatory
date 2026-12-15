import { api } from '../api.js';
import { esc } from '../utils.js';
import { showToast } from '../components/toast.js';

export function renderAuthPage(root, { mode = 'login', onSuccess, onSwitchMode }) {
    const isRegister = mode === 'register';
    const isVerifyPrompt = mode === 'verify-pending';

    root.innerHTML = `
        <div class="auth-shell">
            <div class="auth-card">
                <div class="brand-lockup" style="margin-bottom:22px;">
                    <span class="brand-mark">S</span>
                    <div>
                        <div class="brand-name" style="font-size:15px;">Signatory</div>
                        <div class="muted" style="font-size:12px;">Every agreement. Every obligation. Always in control.</div>
                    </div>
                </div>

                ${isVerifyPrompt ? `
                    <div class="pill pill-blue" style="margin-bottom:12px;">Email verification required</div>
                    <h1 class="auth-title">Check your inbox</h1>
                    <p class="auth-subtitle">We sent a verification link to your email address. Verify your account before signing in.</p>
                    <form id="resend-form" class="form-grid" style="margin-top:16px;">
                        <div class="form-field full">
                            <label class="form-label">Work email</label>
                            <input type="email" name="email" class="input" required placeholder="you@company.com">
                        </div>
                        <div class="form-field full">
                            <button type="submit" class="btn btn-secondary btn-block">Resend verification email</button>
                        </div>
                    </form>
                    <div style="margin-top:16px;text-align:center;font-size:13px;">
                        <a href="#login" class="fw-600" id="go-login-link">Back to sign in</a>
                    </div>
                ` : isRegister ? `
                    <h1 class="auth-title">Create your company workspace</h1>
                    <p class="auth-subtitle">Set up an isolated Signatory workspace for your team.</p>
                    <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
                    <form id="register-form" class="form-grid">
                        <div class="form-field full">
                            <label class="form-label">Company name</label>
                            <input type="text" name="companyName" class="input" required minlength="2" maxlength="150" placeholder="Acme Logistics Ltd">
                        </div>
                        <div class="form-field">
                            <label class="form-label">Industry</label>
                            <input type="text" name="industry" class="input" maxlength="100" placeholder="Logistics &amp; Supply Chain">
                        </div>
                        <div class="form-field">
                            <label class="form-label">Default currency</label>
                            <select name="currency" class="select">
                                <option value="USD">USD ($)</option>
                                <option value="GBP">GBP (£)</option>
                                <option value="EUR">EUR (€)</option>
                                <option value="INR">INR (₹)</option>
                                <option value="CAD">CAD ($)</option>
                            </select>
                        </div>
                        <div class="form-field">
                            <label class="form-label">Your full name</label>
                            <input type="text" name="fullName" class="input" required minlength="2" maxlength="150" placeholder="Alex Mercer">
                        </div>
                        <div class="form-field">
                            <label class="form-label">Job title</label>
                            <input type="text" name="jobTitle" class="input" maxlength="120" placeholder="Head of Legal">
                        </div>
                        <div class="form-field full">
                            <label class="form-label">Work email</label>
                            <input type="email" name="email" class="input" required placeholder="alex@acmelogistics.com">
                        </div>
                        <div class="form-field full">
                            <label class="form-label">Password (min 8 characters)</label>
                            <input type="password" name="password" class="input" required minlength="8" maxlength="128" placeholder="Create a strong password">
                        </div>
                        <div class="form-field full" style="margin-top:4px;">
                            <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Create workspace</button>
                        </div>
                    </form>
                    <div style="margin-top:16px;text-align:center;font-size:13px;" class="muted">
                        Already have a workspace? <a href="#login" class="fw-600" style="color:var(--text-primary);" id="switch-login">Sign in</a>
                    </div>
                ` : `
                    <h1 class="auth-title">Sign in to Signatory</h1>
                    <p class="auth-subtitle">Enter your credentials to access your company workspace.</p>
                    <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
                    <form id="login-form" class="form-grid">
                        <div class="form-field full">
                            <label class="form-label">Work email</label>
                            <input type="email" name="email" class="input" required autocomplete="email" placeholder="alex@company.com">
                        </div>
                        <div class="form-field full">
                            <label class="form-label">Password</label>
                            <input type="password" name="password" class="input" required autocomplete="current-password" placeholder="••••••••">
                        </div>
                        <div class="form-field full" style="margin-top:4px;">
                            <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Sign in</button>
                        </div>
                    </form>
                    <div style="margin-top:16px;display:flex;justify-content:space-between;font-size:13px;" class="muted">
                        <a href="#register" class="fw-600" style="color:var(--text-primary);" id="switch-register">Create workspace</a>
                        <a href="#verify-pending" id="switch-verify">Resend verification</a>
                    </div>
                    <details style="margin-top:16px;border-top:1px solid var(--border-subtle);padding-top:12px;font-size:12.5px;">
                        <summary class="muted" style="cursor:pointer;font-weight:500;">Demo workspace credentials</summary>
                        <div style="margin-top:10px;display:flex;flex-direction:column;gap:6px;">
                            ${[
                                ['Admin', 'admin@signatory.demo'],
                                ['Legal Manager', 'legal@signatory.demo'],
                                ['Approver', 'approver@signatory.demo'],
                                ['Employee', 'employee@signatory.demo'],
                                ['Viewer', 'viewer@signatory.demo']
                            ].map(([role, email]) => `
                                <div style="display:flex;justify-content:space-between;align-items:center;padding:4px 8px;background:var(--bg-subtle);border-radius:6px;">
                                    <span><strong>${role}</strong>: <code>${email}</code></span>
                                    <button type="button" class="btn btn-secondary btn-sm demo-fill-btn" data-email="${email}">Use</button>
                                </div>
                            `).join('')}
                            <div class="muted" style="font-size:11.5px;">Password for all demo accounts: <code>SignatoryDemo!1</code></div>
                        </div>
                    </details>
                `}
            </div>
        </div>
    `;

    document.getElementById('switch-register')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('register'); });
    document.getElementById('switch-login')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('login'); });
    document.getElementById('switch-verify')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('verify-pending'); });
    document.getElementById('go-login-link')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('login'); });

    document.querySelectorAll('.demo-fill-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            const form = document.getElementById('login-form');
            if (!form) return;
            form.querySelector('input[name="email"]').value = btn.dataset.email;
            form.querySelector('input[name="password"]').value = 'SignatoryDemo!1';
        });
    });

    document.getElementById('login-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const errBox = document.getElementById('auth-error');
        const btn = document.getElementById('auth-submit-btn');
        errBox.style.display = 'none';
        btn.disabled = true;
        btn.textContent = 'Signing in...';
        try {
            const fd = new FormData(e.target);
            const res = await api.post('/api/v1/auth/login', {
                email: fd.get('email'),
                password: fd.get('password')
            });
            api.setSession(res.data);
            showToast('Signed in', 'success');
            onSuccess();
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
        } finally {
            btn.disabled = false;
            btn.textContent = 'Sign in';
        }
    });

    document.getElementById('register-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const errBox = document.getElementById('auth-error');
        const btn = document.getElementById('auth-submit-btn');
        errBox.style.display = 'none';
        btn.disabled = true;
        btn.textContent = 'Creating workspace...';
        try {
            const fd = new FormData(e.target);
            await api.post('/api/v1/auth/register', {
                companyName: fd.get('companyName'),
                industry: fd.get('industry'),
                currency: fd.get('currency'),
                fullName: fd.get('fullName'),
                jobTitle: fd.get('jobTitle'),
                email: fd.get('email'),
                password: fd.get('password')
            });
            showToast('Workspace created. Please verify your email.', 'success');
            onSwitchMode('verify-pending');
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
        } finally {
            btn.disabled = false;
            btn.textContent = 'Create workspace';
        }
    });

    document.getElementById('resend-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        try {
            const res = await api.post('/api/v1/auth/resend-verification', { email: fd.get('email') });
            showToast(res.message || 'Verification link sent if account exists.', 'success');
        } catch (err) {
            showToast(err.message, 'error');
        }
    });
}
