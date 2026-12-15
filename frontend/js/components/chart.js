import { esc } from '../utils.js';

/**
 * Crisp interactive dual-series SVG chart matching the reference dashboard's line chart + floating tooltip.
 */
export function renderActivityChart(container, series) {
    if (!container) return;
    if (!series || series.length === 0) {
        container.innerHTML = `<div class="empty-state">No activity data in range.</div>`;
        return;
    }

    const width = 620;
    const height = 200;
    const padL = 34;
    const padR = 20;
    const padT = 18;
    const padB = 28;
    const plotW = width - padL - padR;
    const plotH = height - padT - padB;

    const maxVal = Math.max(4, ...series.flatMap(p => [Number(p.dueCount || 0), Number(p.completedCount || 0)]));
    const yMax = Math.ceil(maxVal / 3) * 3;
    const stepX = series.length > 1 ? plotW / (series.length - 1) : plotW;

    const ptX = (i) => padL + i * stepX;
    const ptY = (v) => padT + plotH - (v / yMax) * plotH;

    const duePath = series.map((p, i) => `${i === 0 ? 'M' : 'L'}${ptX(i).toFixed(1)},${ptY(p.dueCount).toFixed(1)}`).join(' ');
    const donePath = series.map((p, i) => `${i === 0 ? 'M' : 'L'}${ptX(i).toFixed(1)},${ptY(p.completedCount).toFixed(1)}`).join(' ');

    const gridLines = [0, 1, 2, 3].map(idx => {
        const val = Math.round((yMax / 3) * idx);
        const y = ptY(val);
        return `
            <line x1="${padL}" y1="${y}" x2="${width - padR}" y2="${y}" stroke="#f0f0ed" stroke-width="1"/>
            <text x="${padL - 8}" y="${y + 4}" text-anchor="end" fill="#9ca3af" font-size="11">${val}</text>
        `;
    }).join('');

    const colW = Math.min(44, stepX * 0.72);
    const cols = series.map((p, i) => {
        const x = ptX(i);
        return `
            <rect class="chart-hover-col" data-idx="${i}" x="${x - colW / 2}" y="${padT}" width="${colW}" height="${plotH}" rx="4" fill="${p.isToday ? 'rgba(23,23,23,0.035)' : 'transparent'}" style="cursor:pointer;"/>
            <text x="${x}" y="${height - 7}" text-anchor="middle" fill="${p.isToday ? '#171717' : '#737373'}" font-weight="${p.isToday ? '600' : '400'}" font-size="11">${esc(p.dateLabel)}</text>
        `;
    }).join('');

    const dots = series.map((p, i) => `
        <g class="chart-pt" data-idx="${i}" style="opacity:${p.isToday ? 1 : 0};transition:opacity 0.12s;">
            <line x1="${ptX(i)}" y1="${padT}" x2="${ptX(i)}" y2="${padT + plotH}" stroke="#d4d4d0" stroke-dasharray="3 3"/>
            <circle cx="${ptX(i)}" cy="${ptY(p.dueCount)}" r="4" fill="#2563eb" stroke="#ffffff" stroke-width="1.5"/>
            <circle cx="${ptX(i)}" cy="${ptY(p.completedCount)}" r="4" fill="#16a34a" stroke="#ffffff" stroke-width="1.5"/>
        </g>
    `).join('');

    container.innerHTML = `
        <svg viewBox="0 0 ${width} ${height}" style="width:100%;height:auto;display:block;overflow:visible;">
            ${gridLines}
            ${cols}
            <path d="${duePath}" fill="none" stroke="#2563eb" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>
            <path d="${donePath}" fill="none" stroke="#16a34a" stroke-width="2" stroke-dasharray="4 4" stroke-linejoin="round" stroke-linecap="round"/>
            ${dots}
        </svg>
        <div class="chart-tooltip" id="dash-chart-tooltip"></div>
    `;

    const tooltip = container.querySelector('#dash-chart-tooltip');
    const pointGroups = container.querySelectorAll('.chart-pt');

    const showTip = (idx) => {
        const p = series[idx];
        if (!p || !tooltip) return;
        pointGroups.forEach(g => {
            g.style.opacity = Number(g.dataset.idx) === idx ? '1' : '0';
        });
        const pct = (ptX(idx) / width) * 100;
        tooltip.style.display = 'block';
        tooltip.style.left = pct > 62 ? `${Math.max(8, pct - 34)}%` : `${Math.min(68, pct + 3)}%`;
        tooltip.style.top = '12px';
        tooltip.innerHTML = `
            <div style="font-weight:600;margin-bottom:6px;">${esc(p.dateLabel)}${p.isToday ? ' · Today' : ''}</div>
            <div style="display:flex;justify-content:space-between;gap:14px;margin-bottom:3px;">
                <span style="color:#525252;"><span style="color:#2563eb;">|</span> Scheduled due</span>
                <strong class="tabular">${esc(p.dueCount)}</strong>
            </div>
            <div style="display:flex;justify-content:space-between;gap:14px;">
                <span style="color:#525252;"><span style="color:#16a34a;">|</span> Completed</span>
                <strong class="tabular">${esc(p.completedCount)}</strong>
            </div>
        `;
    };

    container.querySelectorAll('.chart-hover-col').forEach(col => {
        col.addEventListener('mouseenter', () => showTip(Number(col.dataset.idx)));
    });
    container.addEventListener('mouseleave', () => {
        if (tooltip) tooltip.style.display = 'none';
        pointGroups.forEach(g => {
            const p = series[Number(g.dataset.idx)];
            g.style.opacity = p?.isToday ? '1' : '0';
        });
    });
}
