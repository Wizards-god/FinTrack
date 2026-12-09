// Two bars side by side for each month, e.g. money in next to spending.

import { escapeHtml } from '../../core/dom.js';
import { formatMoney } from '../../core/format.js';
import { setApartPhrase } from '../../finance/set-apart.js';
import { followPointer, gridLinesWithLabels, keySwatch, mountChart, niceAxis } from './chart-frame.js';

/**
 * columns: [{ label, title, left, right, rightOneTime?, rightHousing? }], the two values for each month. When the right
 * bar includes one-time spending or housing, `rightOneTime` and `rightHousing` are how much of it, and the tooltip says so.
 * left / right: { name, color } describe the two bars.
 */
export function drawPairedColumns(container, { columns, height = 220, left, right }) {
  const padding = { top: 20, right: 8, bottom: 28, left: 46 };
  const axis = niceAxis(Math.max(...columns.flatMap((column) => [column.left, column.right]), 1));
  let layout = null;

  const chart = mountChart(container, height, (width) => {
    const plotWidth = width - padding.left - padding.right;
    const plotHeight = height - padding.top - padding.bottom;
    const bandWidth = plotWidth / Math.max(columns.length, 1);
    const barWidth = Math.min(18, bandWidth * 0.28);
    const yFor = (value) => padding.top + plotHeight - (value / axis.max) * plotHeight;
    layout = { bandWidth };

    /** A bar rising from zero with rounded top corners (smaller corners on very short bars). */
    const roundedBar = (barLeft, value, color) => {
      if (value <= 0.004) return '';
      const top = yFor(value);
      const base = yFor(0);
      const radius = Math.min(4, base - top);
      return `<path d="M${barLeft},${base} V${top + radius} Q${barLeft},${top} ${barLeft + radius},${top} H${barLeft + barWidth - radius} Q${barLeft + barWidth},${top} ${barLeft + barWidth},${top + radius} V${base} Z" fill="${color}"/>`;
    };

    let svg = gridLinesWithLabels(axis, yFor, padding.left, padding.left + plotWidth);
    columns.forEach((column, columnIndex) => {
      const centerX = padding.left + bandWidth * columnIndex + bandWidth / 2;
      svg += roundedBar(centerX - barWidth - 1, column.left, left.color) + roundedBar(centerX + 1, column.right, right.color);
      svg += `<text class="chart-tick" x="${centerX}" y="${height - 8}" text-anchor="middle">${escapeHtml(column.label)}</text>`;
    });
    svg += `<rect class="hit-area" x="${padding.left}" y="${padding.top}" width="${Math.max(plotWidth, 0)}" height="${plotHeight}"/>`;
    return svg;
  });

  followPointer(container, chart, {
    onMove(pointerX, pointerY) {
      if (!layout) return;
      const columnIndex = Math.floor((pointerX - padding.left) / layout.bandWidth);
      const column = columns[columnIndex];
      if (!column) {
        chart.hideTooltip();
        return;
      }

      const difference = column.left - column.right;
      const setApart = setApartPhrase(column.rightOneTime, column.rightHousing, formatMoney);
      const oneTimeNote = setApart ? ` <small>(incl. ${setApart})</small>` : '';
      chart.showTooltip(`<div style="margin-bottom:4px"><b>${escapeHtml(column.title || column.label)}</b></div>
      <div class="row"><span>${keySwatch(left.color)}${escapeHtml(left.name)}</span><span class="num">${formatMoney(column.left)}</span></div>
      <div class="row"><span>${keySwatch(right.color)}${escapeHtml(right.name)}</span><span class="num">${formatMoney(column.right)}${oneTimeNote}</span></div>
      <div class="row" style="margin-top:4px;border-top:1px solid var(--border);padding-top:4px"><span>Net</span><b class="num">${difference >= 0 ? '+' : '−'}${formatMoney(Math.abs(difference))}</b></div>`,
      padding.left + layout.bandWidth * columnIndex + layout.bandWidth / 2, pointerY);
    },
  });
}
