import { esc } from '../utils.js';

/**
 * Renders the 5-card KPI strip matching the reference UI.
 */
export function renderKpiStrip(items, onClick) {
    const html = `
        <div class="kpi-strip">
            ${items.map((item, idx) => {
                const segs = (item.segments || []).map(s =>
                    `<div class="kpi-bar-seg ${esc(s.cls)}" style="width:${Math.max(0, Math.min(100, s.pct))}%"></div>`
                ).join('');
                const foot = (item.foot || []).map(f =>
                    `<span class="kpi-foot-item">${f.dot ? `<span class="status-dot ${esc(f.dot)}"></span>` : ''}<span>${esc(f.text)}</span></span>`
                ).join('');
                return `
                    <div class="kpi-card" data-kpi-idx="${idx}">
                        <div>
                            <div class="kpi-top">
                                <span class="kpi-label">
                                    <span class="status-dot ${esc(item.dot)}"></span>
                                    <span>${esc(item.label)}</span>
                                </span>
                                <span class="kpi-arrow">&#8599;</span>
                            </div>
                            <div class="kpi-metric-row">
                                <span class="kpi-value tabular">${esc(item.value)}</span>
                                ${item.unit ? `<span class="kpi-unit">${esc(item.unit)}</span>` : ''}
                            </div>
                        </div>
                        <div>
                            <div class="kpi-bar">${segs}</div>
                            <div class="kpi-foot">${foot}</div>
                        </div>
                    </div>
                `;
            }).join('')}
        </div>
    `;
    return {
        html,
        bind(container) {
            if (!container || !onClick) return;
            container.querySelectorAll('.kpi-card[data-kpi-idx]').forEach(el => {
                el.addEventListener('click', () => {
                    const item = items[Number(el.dataset.kpiIdx)];
                    if (item) onClick(item);
                });
            });
        }
    };
}
