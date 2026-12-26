import { api } from '../api.js';
import { esc } from '../utils.js';
import { showToast } from '../components/toast.js';

let cachedDemoEnabled = null;
let pendingVerifyState = { email: '', otpPreview: '' };

async function isDemoEnabled() {
    if (cachedDemoEnabled !== null) return cachedDemoEnabled;
    try {
        const res = await fetch('/api/v1/health');
        const json = await res.json();
        cachedDemoEnabled = Boolean(json?.demoEnabled);
    } catch {
        cachedDemoEnabled = false;
    }
    return cachedDemoEnabled;
}

export async function renderAuthPage(root, { mode = 'login', token = '', onSuccess, onSwitchMode }) {
    const showDemo = mode === 'login' ? await isDemoEnabled() : false;

    const headerHtml = `
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:20px;">
            <a href="#" id="auth-home-link" class="brand-lockup" title="Back to Signatory overview">
                <img src="/assets/logo.svg" alt="Signatory" height="32">
            </a>
            <a href="#" id="auth-overview-btn" class="muted" style="font-size:12.5px;">&larr; Overview</a>
        </div>
    `;

    let bodyHtml = '';

    if (mode === 'verify-pending') {
        bodyHtml = `
            <div class="pill pill-blue" style="margin-bottom:12px;">Email OTP verification</div>
            <h1 class="auth-title">Verify your email</h1>
            <p class="auth-subtitle">Enter the 6-digit single-use OTP sent to your email address (valid for 5 minutes) or click the link in your inbox.</p>
            ${pendingVerifyState.otpPreview ? `
                <div class="info-banner" style="margin-bottom:14px;">
                    <strong>Local Dev (SMTP off):</strong> Verification OTP is <code style="font-size:14px;font-weight:700;">${esc(pendingVerifyState.otpPreview)}</code>
                </div>
            ` : ''}
            <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
            <form id="register-otp-form" class="form-grid" style="margin-top:12px;">
                <div class="form-field full">
                    <label class="form-label">Work email</label>
                    <input type="email" name="email" class="input" required value="${esc(pendingVerifyState.email)}" placeholder="you@company.com">
                </div>
                <div class="form-field full">
                    <label class="form-label">6-digit Email OTP</label>
                    <input type="text" name="otp" class="input" required maxlength="6" pattern="[0-9]{6}" inputmode="numeric" placeholder="123456">
                </div>
                <div class="form-field full">
                    <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Verify email OTP</button>
                </div>
            </form>
            <form id="resend-form" class="form-grid" style="margin-top:12px;">
                <input type="hidden" name="email" id="resend-email-hidden" value="${esc(pendingVerifyState.email)}">
                <div class="form-field full">
                    <button type="submit" class="btn btn-secondary btn-block">Resend verification code</button>
                </div>
            </form>
            <div style="margin-top:16px;text-align:center;font-size:13px;">
                <a href="#login" class="fw-600" id="go-login-link">Back to sign in</a>
            </div>
        `;
    } else if (mode === 'forgot-password') {
        bodyHtml = `
            <h1 class="auth-title">Reset your password</h1>
            <p class="auth-subtitle">Enter your work email and we will send you a secure reset link.</p>
            <div id="auth-msg" class="info-banner" style="display:none;margin-bottom:14px;"></div>
            <form id="forgot-form" class="form-grid">
                <div class="form-field full">
                    <label class="form-label">Work email</label>
                    <input type="email" name="email" class="input" required placeholder="alex@company.com">
                </div>
                <div class="form-field full" style="margin-top:4px;">
                    <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Send reset link</button>
                </div>
            </form>
            <div style="margin-top:16px;text-align:center;font-size:13px;">
                <a href="#login" class="fw-600" id="go-login-link">Back to sign in</a>
            </div>
        `;
    } else if (mode === 'reset-password') {
        bodyHtml = `
            <h1 class="auth-title">Choose a new password</h1>
            <p class="auth-subtitle">Set a strong password (minimum 8 characters) for your Signatory account.</p>
            <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
            <form id="reset-form" class="form-grid">
                <div class="form-field full">
                    <label class="form-label">Reset token</label>
                    <input type="text" name="token" class="input" required value="${esc(token)}" placeholder="Paste reset token">
                </div>
                <div class="form-field full">
                    <label class="form-label">New password</label>
                    <input type="password" name="newPassword" class="input" required minlength="8" maxlength="128" placeholder="Minimum 8 characters">
                </div>
                <div class="form-field full" style="margin-top:4px;">
                    <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Reset password</button>
                </div>
            </form>
            <div style="margin-top:16px;text-align:center;font-size:13px;">
                <a href="#login" class="fw-600" id="go-login-link">Back to sign in</a>
            </div>
        `;
    } else if (mode === 'accept-invite') {
        bodyHtml = `<div id="invite-box"><div class="boot-loader" style="min-height:140px;"><div class="spinner"></div><span>Loading invitation...</span></div></div>`;
    } else if (mode === 'register') {
        bodyHtml = `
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
        `;
    } else {
        bodyHtml = `
            <h1 class="auth-title">Sign in to Signatory</h1>
            <p class="auth-subtitle">Enter your credentials to access your company workspace.</p>
            <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
            <form id="login-form" class="form-grid">
                <div class="form-field full">
                    <label class="form-label">Work email</label>
                    <input type="email" name="email" class="input" required autocomplete="email" placeholder="alex@company.com">
                </div>
                <div class="form-field full">
                    <div style="display:flex;justify-content:space-between;align-items:center;">
                        <label class="form-label">Password</label>
                        <a href="#forgot-password" id="switch-forgot" style="font-size:12px;color:var(--text-muted);">Forgot password?</a>
                    </div>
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
            ${showDemo ? `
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
            ` : ''}
        `;
    }

    window.scrollTo({ top: 0, behavior: 'auto' });
    root.innerHTML = `<div class="auth-shell is-entering"><div class="auth-card ${mode === 'register' ? 'auth-card-wide' : ''}">${headerHtml}${bodyHtml}</div></div>`;

    document.getElementById('auth-home-link')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('landing'); });
    document.getElementById('auth-overview-btn')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('landing'); });
    document.getElementById('switch-register')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('register'); });
    document.getElementById('switch-login')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('login'); });
    document.getElementById('switch-verify')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('verify-pending'); });
    document.getElementById('switch-forgot')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('forgot-password'); });
    document.getElementById('go-login-link')?.addEventListener('click', (e) => { e.preventDefault(); onSwitchMode('login'); });

    document.querySelectorAll('.demo-fill-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            const form = document.getElementById('login-form');
            if (!form) return;
            form.querySelector('input[name="email"]').value = btn.dataset.email;
            form.querySelector('input[name="password"]').value = 'SignatoryDemo!1';
        });
    });

    if (mode === 'accept-invite') {
        const box = document.getElementById('invite-box');
        if (!token) {
            box.innerHTML = `<h1 class="auth-title">Invitation token missing</h1><p class="auth-subtitle">Check the invitation link from your administrator.</p><a href="#login" class="btn btn-secondary">Back to sign in</a>`;
            return;
        }
        try {
            const prev = await api.get(`/api/v1/auth/invitations/preview?token=${encodeURIComponent(token)}`);
            const inv = prev.data;
            box.innerHTML = `
                <div class="pill pill-blue" style="margin-bottom:12px;">${esc(inv.role.replace(/_/g, ' '))}</div>
                <h1 class="auth-title">Join ${esc(inv.companyName)}</h1>
                <p class="auth-subtitle">Accepting invitation for <strong>${esc(inv.email)}</strong></p>
                <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
                <form id="accept-invite-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Your full name</label>
                        <input type="text" name="fullName" class="input" required value="${esc(inv.fullName)}">
                    </div>
                    <div class="form-field full">
                        <label class="form-label">Create password (min 8 characters)</label>
                        <input type="password" name="password" class="input" required minlength="8" maxlength="128">
                    </div>
                    <div class="form-field full" style="margin-top:4px;">
                        <button type="submit" class="btn btn-primary btn-block" id="auth-submit-btn">Join workspace</button>
                    </div>
                </form>
            `;
            document.getElementById('accept-invite-form')?.addEventListener('submit', async (e) => {
                e.preventDefault();
                const fd = new FormData(e.target);
                const errBox = document.getElementById('auth-error');
                errBox.style.display = 'none';
                try {
                    const res = await api.post('/api/v1/auth/accept-invitation', {
                        token,
                        fullName: fd.get('fullName'),
                        password: fd.get('password')
                    });
                    api.setSession(res.data);
                    showToast('Welcome to ' + inv.companyName, 'success');
                    onSuccess();
                } catch (err) {
                    errBox.textContent = err.message;
                    errBox.style.display = 'block';
                }
            });
        } catch (err) {
            box.innerHTML = `<div class="pill pill-red" style="margin-bottom:12px;">Invalid invitation</div><h1 class="auth-title">Invitation unavailable</h1><p class="auth-subtitle">${esc(err.message)}</p><a href="#login" class="btn btn-secondary">Back to sign in</a>`;
        }
        return;
    }

    document.getElementById('login-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const errBox = document.getElementById('auth-error');
        const btn = document.getElementById('auth-submit-btn');
        errBox.style.display = 'none';
        btn.disabled = true;
        btn.textContent = 'Checking credentials...';
        try {
            const fd = new FormData(e.target);
            const res = await api.post('/api/v1/auth/login', {
                email: fd.get('email'),
                password: fd.get('password')
            });
            const data = res.data;
            if (data?.accessToken) {
                api.setSession(data);
                showToast('Signed in', 'success');
                onSuccess();
                return;
            }
            const card = root.querySelector('.auth-card');
            card.innerHTML = `
                ${headerHtml}
                <div class="pill pill-blue" style="margin-bottom:12px;">Two-Factor Authentication</div>
                <h1 class="auth-title">Enter 6-digit security code</h1>
                <p class="auth-subtitle">We emailed a single-use 6-digit OTP to <strong>${esc(data.email)}</strong> (expires in 5 minutes).</p>
                ${data.otpPreview ? `
                    <div class="info-banner" style="margin-bottom:14px;">
                        <strong>Local Dev (SMTP off):</strong> Your OTP is <code id="dev-otp-code" style="font-size:14px;font-weight:700;">${esc(data.otpPreview)}</code>
                    </div>
                ` : ''}
                <div id="auth-error" class="info-banner" style="display:none;background:var(--accent-red-soft);border-color:#fecaca;color:#991b1b;margin-bottom:14px;"></div>
                <form id="login-otp-form" class="form-grid">
                    <div class="form-field full">
                        <label class="form-label">Verification code</label>
                        <input type="text" name="otp" class="input" required maxlength="6" pattern="[0-9]{6}" inputmode="numeric" autofocus placeholder="123456">
                    </div>
                    <div class="form-field full" style="margin-top:4px;">
                        <button type="submit" class="btn btn-primary btn-block" id="otp-verify-btn">Verify &amp; sign in</button>
                    </div>
                </form>
                <div style="margin-top:14px;text-align:center;font-size:13px;">
                    <a href="#login" class="muted" id="otp-restart-link">&larr; Use another account</a>
                </div>
            `;
            document.getElementById('otp-restart-link')?.addEventListener('click', (ev) => { ev.preventDefault(); onSwitchMode('login'); });
            document.getElementById('login-otp-form')?.addEventListener('submit', async (ev) => {
                ev.preventDefault();
                const otpErr = document.getElementById('auth-error');
                const verifyBtn = document.getElementById('otp-verify-btn');
                otpErr.style.display = 'none';
                verifyBtn.disabled = true;
                verifyBtn.textContent = 'Verifying OTP...';
                try {
                    const otpFd = new FormData(ev.target);
                    const vRes = await api.post('/api/v1/auth/verify-otp', {
                        pendingToken: data.pendingToken,
                        otp: otpFd.get('otp'),
                        purpose: 'LOGIN_2FA'
                    });
                    api.setSession(vRes.data);
                    showToast('Signed in successfully', 'success');
                    onSuccess();
                } catch (err2) {
                    otpErr.textContent = err2.message;
                    otpErr.style.display = 'block';
                } finally {
                    verifyBtn.disabled = false;
                    verifyBtn.textContent = 'Verify & sign in';
                }
            });
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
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
            const emailVal = fd.get('email');
            const regRes = await api.post('/api/v1/auth/register', {
                companyName: fd.get('companyName'),
                industry: fd.get('industry'),
                currency: fd.get('currency'),
                fullName: fd.get('fullName'),
                jobTitle: fd.get('jobTitle'),
                email: emailVal,
                password: fd.get('password')
            });
            pendingVerifyState = { email: emailVal, otpPreview: regRes.data?.otpPreview || '' };
            showToast('Workspace created. Enter the 6-digit OTP sent to your email.', 'success');
            onSwitchMode('verify-pending');
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
        } finally {
            btn.disabled = false;
            btn.textContent = 'Create workspace';
        }
    });

    document.getElementById('register-otp-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const errBox = document.getElementById('auth-error');
        const btn = document.getElementById('auth-submit-btn');
        errBox.style.display = 'none';
        btn.disabled = true;
        try {
            const fd = new FormData(e.target);
            await api.post('/api/v1/auth/verify-otp', {
                email: fd.get('email'),
                otp: fd.get('otp'),
                purpose: 'REGISTER'
            });
            pendingVerifyState = { email: '', otpPreview: '' };
            showToast('Email verified! You can now sign in.', 'success');
            onSwitchMode('login');
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
        } finally {
            btn.disabled = false;
        }
    });

    document.getElementById('resend-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const regEmailInput = document.querySelector('#register-otp-form input[name="email"]');
        const targetEmail = (fd.get('email') || regEmailInput?.value || '').trim();
        if (!targetEmail) {
            showToast('Enter your work email first', 'error');
            return;
        }
        try {
            const res = await api.post('/api/v1/auth/resend-verification', { email: targetEmail });
            showToast(res.message || 'Verification code sent if account exists.', 'success');
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    document.getElementById('forgot-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const msgBox = document.getElementById('auth-msg');
        try {
            const res = await api.post('/api/v1/auth/forgot-password', { email: fd.get('email') });
            msgBox.textContent = res.message;
            msgBox.style.display = 'block';
        } catch (err) {
            showToast(err.message, 'error');
        }
    });

    document.getElementById('reset-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const errBox = document.getElementById('auth-error');
        errBox.style.display = 'none';
        try {
            const res = await api.post('/api/v1/auth/reset-password', {
                token: fd.get('token'),
                newPassword: fd.get('newPassword')
            });
            showToast(res.message, 'success');
            onSwitchMode('login');
        } catch (err) {
            errBox.textContent = err.message;
            errBox.style.display = 'block';
        }
    });
}
