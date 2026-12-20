import { api } from '../api.js';
import { esc } from '../utils.js';

const chatState = {
    open: false,
    configured: null,
    model: 'llama3.1',
    busy: false,
    focusedContractId: null,
    focusedContractLabel: '',
    messages: [
        {
            role: 'assistant',
            text: 'Hello! I am **Signatory Assistant**. Ask me about upcoming expiries, pending approvals, overdue obligations, or a focused contract.'
        }
    ]
};

export function setChatbotContractContext(contractId, label = '') {
    chatState.focusedContractId = contractId || null;
    chatState.focusedContractLabel = label || '';
    if (chatState.open) {
        renderPanel();
    }
}

export function mountChatbot() {
    const root = document.getElementById('chatbot-root');
    if (!root) return;
    if (!api.isAuthenticated()) {
        root.innerHTML = '';
        return;
    }

    if (chatState.configured === null) {
        api.get('/api/v1/chat/status')
            .then(res => {
                chatState.configured = Boolean(res.data?.configured);
                chatState.model = res.data?.model || 'llama3.1';
                renderChatbot();
            })
            .catch(() => {
                chatState.configured = false;
                renderChatbot();
            });
    }
    renderChatbot();
}

export function unmountChatbot() {
    const root = document.getElementById('chatbot-root');
    if (root) root.innerHTML = '';
    chatState.open = false;
}

function renderChatbot() {
    const root = document.getElementById('chatbot-root');
    if (!root) return;

    const statusDotCls = chatState.configured ? '' : 'offline';
    root.innerHTML = `
        <button type="button" class="chatbot-launcher" id="cb-launcher-btn" aria-label="Toggle Signatory Assistant">
            <img src="/assets/logo-mark.svg" alt="" width="20" height="20">
            <span>Assistant</span>
            <span class="chatbot-launcher-dot ${statusDotCls}"></span>
        </button>
        ${chatState.open ? `<div class="chatbot-panel" id="cb-panel" role="dialog" aria-label="Signatory Assistant"></div>` : ''}
    `;

    document.getElementById('cb-launcher-btn')?.addEventListener('click', () => {
        chatState.open = !chatState.open;
        renderChatbot();
        if (chatState.open) {
            document.getElementById('cb-input')?.focus();
        }
    });

    if (chatState.open) {
        renderPanel();
    }
}

function renderPanel() {
    const panel = document.getElementById('cb-panel');
    if (!panel) return;

    const statusBadge = chatState.configured
        ? `<span class="pill pill-green" style="font-size:11px;">Connected (${esc(chatState.model)})</span>`
        : `<span class="pill pill-amber" style="font-size:11px;">AI not configured</span>`;

    const chips = [
        'Which contracts expire this month?',
        'Pending approvals?',
        'Overdue obligations?',
        chatState.focusedContractId ? 'Summarise this contract' : 'Portfolio summary'
    ];

    panel.innerHTML = `
        <div class="chatbot-header">
            <div class="chatbot-header-left">
                <img src="/assets/logo-mark.svg" alt="Signatory" width="24" height="24">
                <div>
                    <div class="fw-600" style="font-size:13.5px;">Signatory Assistant</div>
                    ${statusBadge}
                </div>
            </div>
            <div class="chatbot-header-actions">
                <button type="button" class="btn btn-ghost btn-sm" id="cb-min-btn" title="Minimize" aria-label="Minimize">&minus;</button>
                <button type="button" class="btn btn-ghost btn-sm" id="cb-close-btn" title="Close" aria-label="Close">&times;</button>
            </div>
        </div>

        ${chatState.focusedContractLabel ? `
            <div style="padding:6px 14px;background:var(--accent-blue-soft);border-bottom:1px solid var(--border-info);font-size:11.5px;display:flex;justify-content:space-between;align-items:center;">
                <span>Context: <strong>${esc(chatState.focusedContractLabel)}</strong></span>
                <button type="button" class="btn btn-ghost btn-sm" id="cb-clear-ctx" style="padding:1px 6px;font-size:11px;">Clear</button>
            </div>
        ` : ''}

        <div class="chatbot-messages" id="cb-messages">
            ${chatState.messages.map((m, idx) => `
                <div class="chat-msg ${m.role} ${m.isError ? 'error' : ''}" data-msg-idx="${idx}">
                    <div>${formatSafeMarkdown(m.text)}</div>
                    ${m.isError ? `<button type="button" class="btn btn-secondary btn-sm cb-retry-btn" data-prompt="${esc(m.retryPrompt || '')}" style="margin-top:8px;">Retry</button>` : ''}
                </div>
            `).join('')}
            ${chatState.busy ? `
                <div class="chat-msg assistant" id="cb-typing">
                    <div class="typing-dots"><span></span><span></span><span></span></div>
                </div>
            ` : ''}
        </div>

        <div class="chat-chips">
            ${chips.map(c => `<button type="button" class="chat-chip" data-chip="${esc(c)}">${esc(c)}</button>`).join('')}
        </div>

        <div class="chatbot-input-bar">
            <textarea class="chatbot-textarea" id="cb-input" rows="1" placeholder="Ask about contracts, renewals, or approvals..." ${chatState.busy ? 'disabled' : ''}></textarea>
            <button type="button" class="btn btn-primary btn-sm" id="cb-send-btn" ${chatState.busy ? 'disabled' : ''}>Send</button>
        </div>
    `;

    const msgBox = document.getElementById('cb-messages');
    if (msgBox) msgBox.scrollTop = msgBox.scrollHeight;

    const minimize = () => {
        chatState.open = false;
        renderChatbot();
    };
    document.getElementById('cb-min-btn')?.addEventListener('click', minimize);
    document.getElementById('cb-close-btn')?.addEventListener('click', minimize);
    document.getElementById('cb-clear-ctx')?.addEventListener('click', () => {
        chatState.focusedContractId = null;
        chatState.focusedContractLabel = '';
        renderPanel();
    });

    panel.querySelectorAll('.chat-chip').forEach(ch => {
        ch.addEventListener('click', () => sendQuestion(ch.dataset.chip));
    });

    panel.querySelectorAll('.cb-retry-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            if (btn.dataset.prompt) sendQuestion(btn.dataset.prompt);
        });
    });

    const input = document.getElementById('cb-input');
    const send = () => {
        const text = input?.value?.trim();
        if (!text || chatState.busy) return;
        input.value = '';
        sendQuestion(text);
    };

    document.getElementById('cb-send-btn')?.addEventListener('click', send);
    input?.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            send();
        } else if (e.key === 'Escape') {
            minimize();
        }
    });
}

async function sendQuestion(text) {
    chatState.messages.push({ role: 'user', text });
    chatState.busy = true;
    renderPanel();

    try {
        const history = chatState.messages
            .filter(m => !m.isError)
            .slice(-6)
            .map(m => ({ role: m.role, content: m.text }));

        const res = await api.post('/api/v1/chat/ask', {
            message: text,
            contractId: chatState.focusedContractId,
            history
        });
        const data = res.data;
        chatState.configured = Boolean(data.configured);
        chatState.busy = false;

        await streamAssistantReply(data.reply || 'No response returned.');
    } catch (err) {
        chatState.busy = false;
        chatState.messages.push({
            role: 'assistant',
            text: err.message || 'Request failed.',
            isError: true,
            retryPrompt: text
        });
        renderPanel();
    }
}

async function streamAssistantReply(fullText) {
    const entry = { role: 'assistant', text: '' };
    chatState.messages.push(entry);
    renderPanel();

    const words = fullText.split(/(\s+)/);
    const step = Math.max(2, Math.ceil(words.length / 26));
    for (let i = 0; i < words.length; i += step) {
        entry.text += words.slice(i, i + step).join('');
        const lastEl = document.querySelector('#cb-messages .chat-msg:last-child div');
        if (lastEl) {
            lastEl.innerHTML = formatSafeMarkdown(entry.text);
            const box = document.getElementById('cb-messages');
            if (box) box.scrollTop = box.scrollHeight;
        }
        await new Promise(r => setTimeout(r, 18));
    }
    entry.text = fullText;
    renderPanel();
}

function formatSafeMarkdown(raw) {
    let safe = esc(raw || '');
    safe = safe.replace(/`([^`]+)`/g, '<code>$1</code>');
    safe = safe.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
    safe = safe.replace(/\n/g, '<br>');
    return safe;
}
