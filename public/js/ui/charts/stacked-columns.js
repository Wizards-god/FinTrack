// One column per month, stacked by spending group. Hover a column for its breakdown;
// double-click (or double-tap) to open that month.

import { escapeHtml } from '../../core/dom.js';
import { formatCompactMoney, formatMoney } from '../../core/format.js';
import { followPointer, gridLinesWithLabels, keySwatch, mountChart, niceAxis } from './chart-frame.js';

const TOO_SMALL_TO_DRAW = 0.004;
const visibleParts = (column) => column.parts.filter((part) => part.value > TOO_SMALL_TO_DRAW);

/** columns: [{ label, title, parts: [{ label, value, color }] }], parts listed bottom to top. */
export function drawStackedColumns(container, { columns, height = 240, onDoubleClick }) {
  const padding = { top: 20, right: 8, bottom: 28, left: 46 };
  const columnTotal = (column) => column.parts.reduce((sum, part) => sum + Math.max(part.value, 0), 0);
  const axis = niceAxis(Math.max(...columns.map(columnTotal), 1));
  let layout = null;

  const chart = mountChart(container, height, (width) => {
    const plotWidth = width - padding.left - padding.right;
    const plotHeight = height - padding.top - padding.bottom;
    const bandWidth = plotWidth / Math.max(columns.length, 1); // each month's slice of the width
    const barWidth = Math.min(24, bandWidth * 0.5);
    const yFor = (value) => padding.top + plotHeight - (value / axis.max) * plotHeight;
    layout = { bandWidth };

    let svg = gridLinesWithLabels(axis, yFor, padding.left, padding.left + plotWidth);

    columns.forEach((column, columnIndex) => {
      const centerX = padding.left + bandWidth * columnIndex + bandWidth / 2;
      const left = centerX - barWidth / 2;
      const parts = visibleParts(column);
      let stackedSoFar = 0;

      parts.forEach((part, partIndex) => {
        const top = yFor(stackedSoFar + part.value);
        const bottom = yFor(stackedSoFar);
        const gapBelow = partIndex > 0 ? 2 : 0; // a 2px sliver of background between segments
        const segmentHeight = Math.max(bottom - top - gapBelow, 0.5);
        const isTopSegment = partIndex === parts.length - 1;

        svg += isTopSegment
          // The top segment gets rounded upper corners.
          ? `<path d="M${left},${top + segmentHeight} V${top + 4} Q${left},${top} ${left + 4},${top} H${left + barWidth - 4} Q${left + barWidth},${top} ${left + barWidth},${top + 4} V${top + segmentHeight} Z" fill="${part.color}" data-column="${columnIndex}"/>`
          : `<rect x="${left}" y="${top}" width="${barWidth}" height="${segmentHeight}" fill="${part.color}" data-column="${columnIndex}"/>`;
        stackedSoFar += part.value;
      });

      const total = parts.reduce((sum, part) => sum + part.value, 0);
      if (total > 0) {
        svg += `<text class="chart-label num" x="${centerX}" y="${yFor(total) - 6}" text-anchor="middle">${formatCompactMoney(total)}</text>`;
      }
      svg += `<text class="chart-tick" x="${centerX}" y="${height - 8}" text-anchor="middle">${escapeHtml(column.label)}</text>`;
      svg += `<rect class="hit-area" x="${padding.left + bandWidth * columnIndex}" y="${padding.top}" width="${bandWidth}" height="${plotHeight}"/>`;
    });
    return svg;
  });

  const columnAt = (pointerX) => Math.floor((pointerX - padding.left) / layout.bandWidth);
  const unfadeAll = () => chart.svg()?.querySelectorAll('[data-column]').forEach((segment) => segment.removeAttribute('opacity'));

  followPointer(container, chart, {
    onMove(pointerX, pointerY) {
      if (!layout) return;
      const columnIndex = columnAt(pointerX);
      const column = columns[columnIndex];
      if (!column) {
        chart.hideTooltip();
        unfadeAll();
        return;
      }

      // Fade the other columns so the one under the pointer stands out.
      chart.svg().querySelectorAll('[data-column]').forEach((segment) => {
        if (Number(segment.dataset.column) === columnIndex) segment.removeAttribute('opacity');
        else segment.setAttribute('opacity', '0.35');
      });

      const partsTopFirst = visibleParts(column).slice().reverse(); // same order as the stack you see
      const total = partsTopFirst.reduce((sum, part) => sum + part.value, 0);
      const rows = partsTopFirst
        .map((part) => `<div class="row"><span>${keySwatch(part.color)}${escapeHtml(part.label)}</span><span class="num">${formatMoney(part.value)}</span></div>`)
        .join('') || '<span style="color:var(--faint)">No spending</span>';
      const heading = `<div style="margin-bottom:4px"><b>${escapeHtml(column.title || column.label)}</b> · <span class="num">${formatMoney(total)}</span></div>`;
      chart.showTooltip(heading + rows, padding.left + layout.bandWidth * columnIndex + layout.bandWidth / 2, pointerY);
    },
    onLeave: unfadeAll,
  });

  if (onDoubleClick) {
    container.addEventListener('click', (event) => {
      const svg = chart.svg();
      if (!svg || !layout) return;
      const column = columns[columnAt(event.clientX - svg.getBoundingClientRect().left)];
      if (column && event.detail >= 2) onDoubleClick(column); // detail counts clicks: 2 = double-click or double-tap
    });
  }
}
