import { esc } from '../utils.js';

let activeCleanup = null;

export function closeOverlay() {
    const root = document.getElementById('modal-root');
    if (root) root.innerHTML = '';
    if (activeCleanup) {
        activeCleanup();
        activeCleanup = null;
    }
}

export function openModal({ title, bodyHtml, footerHtml = '', maxWidth = '640px', onMount }) {
    closeOverlay();
    const root = document.getElementById('modal-root');
    root.innerHTML = `
        <div class="modal-backdrop" id="overlay-backdrop">
            <div class="modal-panel" style="max-width:${esc(maxWidth)}" role="dialog" aria-modal="true">
                <div class="modal-header">
                    <h2 class="modal-title">${esc(title)}</h2>
                    <button type="button" class="btn btn-ghost btn-sm" id="overlay-close-btn" aria-label="Close">&times;</button>
                </div>
                <div class="modal-body" id="overlay-body">${bodyHtml}</div>
                ${footerHtml ? `<div class="modal-footer" id="overlay-footer">${footerHtml}</div>` : ''}
            </div>
        </div>
    `;
    bindOverlayClose();
    if (onMount) onMount(root);
}

export function openDrawer({ title, subtitle = '', bodyHtml, onMount }) {
    closeOverlay();
    const root = document.getElementById('modal-root');
    root.innerHTML = `
        <div class="drawer-backdrop" id="overlay-backdrop">
            <div class="drawer-panel" role="dialog" aria-modal="true">
                <div class="modal-header">
                    <div>
                        <h2 class="modal-title">${esc(title)}</h2>
                        ${subtitle ? `<div class="muted" style="font-size:12.5px;margin-top:2px;">${esc(subtitle)}</div>` : ''}
                    </div>
                    <button type="button" class="btn btn-ghost btn-sm" id="overlay-close-btn" aria-label="Close">&times;</button>
                </div>
                <div class="modal-body" id="overlay-body">${bodyHtml}</div>
            </div>
        </div>
    `;
    bindOverlayClose();
    if (onMount) onMount(root);
}

function bindOverlayClose() {
    const backdrop = document.getElementById('overlay-backdrop');
    const closeBtn = document.getElementById('overlay-close-btn');
    const onKey = (e) => {
        if (e.key === 'Escape') closeOverlay();
    };
    document.addEventListener('keydown', onKey);
    activeCleanup = () => document.removeEventListener('keydown', onKey);

    backdrop?.addEventListener('click', (e) => {
        if (e.target === backdrop) closeOverlay();
    });
    closeBtn?.addEventListener('click', closeOverlay);
}
