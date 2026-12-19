import { esc } from './utils.js';

const params = new URLSearchParams(window.location.search);
const token = params.get('token');
const box = document.getElementById('verify-status');

async function run() {
    if (!token) {
        box.innerHTML = `
            <h1 class="auth-title">Verification link missing</h1>
            <p class="auth-subtitle">No verification token was provided in this URL.</p>
            <a class="btn btn-primary" href="/#login" style="margin-top:16px;">Return to sign in</a>
        `;
        return;
    }
    try {
        const res = await fetch('/api/v1/auth/verify-email', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ token })
        });
        const json = await res.json();
        if (!res.ok) throw new Error(json.message || 'Verification failed');
        box.innerHTML = `
            <div class="pill pill-green" style="margin-bottom:12px;">Verified</div>
            <h1 class="auth-title">Email verified</h1>
            <p class="auth-subtitle">${esc(json.message || 'Your workspace account is now active.')}</p>
            <a class="btn btn-primary" href="/#login" style="margin-top:16px;">Sign in to Signatory</a>
        `;
    } catch (err) {
        box.innerHTML = `
            <div class="pill pill-red" style="margin-bottom:12px;">Verification error</div>
            <h1 class="auth-title">Could not verify email</h1>
            <p class="auth-subtitle">${esc(err.message)}</p>
            <a class="btn btn-secondary" href="/#login" style="margin-top:16px;">Back to sign in</a>
        `;
    }
}

run();
