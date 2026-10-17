// Running-total lines through a month: "spent so far, day by day", this month against last month.

import { escapeHtml } from '../../core/dom.js';
import { formatCompactMoney, formatMoney } from '../../core/format.js';
import { followPointer, gridLinesWithLabels, keySwatch, mountChart, niceAxis } from './chart-frame.js';

/**
 * series: [{ name, color, points: [{ day, value }], muted? }]. A muted line (last month) is drawn
 * plainly; the main line gets a soft fill underneath and its latest value printed at its tip.
 * days: how many days the x-axis spans. dayLabel(day) names a day for the axis and tooltip.
 */
export function drawLineChart(container, { series, days, height = 220, dayLabel = (day) => day }) {
  const padding = { top: 14, right: 56, bottom: 26, left: 46 };
  const allValues = series.flatMap((line) => line.points.map((point) => point.value));
  const axis = niceAxis(Math.max(...allValues, 1));
  let layout = null; // set on every draw, read by the hover handler

  const chart = mountChart(container, height, (width) => {
    const plotWidth = width - padding.left - padding.right;
    const plotHeight = height - padding.top - padding.bottom;
    const xFor = (day) => padding.left + ((day - 1) / Math.max(days - 1, 1)) * plotWidth;
    const yFor = (value) => padding.top + plotHeight - (value / axis.max) * plotHeight;
    layout = { xFor, yFor, plotWidth, plotHeight };

    let svg = gridLinesWithLabels(axis, yFor, padding.left, padding.left + plotWidth);

    // Up to five day labels along the bottom: the 1st, the quarters and the last day.
    const labelledDays = [1, Math.ceil(days / 4), Math.ceil(days / 2), Math.ceil((3 * days) / 4), days]
      .filter((day, index, all) => all.indexOf(day) === index);
    for (const day of labelledDays) {
      svg += `<text class="chart-tick num" x="${xFor(day)}" y="${height - 6}" text-anchor="middle">${escapeHtml(dayLabel(day))}</text>`;
    }

    for (const line of series) {
      if (!line.points.length) continue;
      const firstPoint = line.points[0];
      const lastPoint = line.points[line.points.length - 1];
      const path = line.points.map((point, index) => `${index ? 'L' : 'M'}${xFor(point.day).toFixed(1)},${yFor(point.value).toFixed(1)}`).join('');

      if (!line.muted) {
        // The soft fill: the line's path, closed back along the zero line.
        const area = `${path}L${xFor(lastPoint.day).toFixed(1)},${yFor(0)}L${xFor(firstPoint.day).toFixed(1)},${yFor(0)}Z`;
        svg += `<path d="${area}" fill="${line.color}" opacity="0.10"/>`;
      }
      svg += `<path d="${path}" fill="none" stroke="${line.color}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round" ${line.muted ? 'opacity="0.9"' : ''}/>`;
      svg += `<circle cx="${xFor(lastPoint.day)}" cy="${yFor(lastPoint.value)}" r="4" fill="${line.color}" stroke="var(--surface)" stroke-width="2"/>`;
      if (!line.muted) {
        svg += `<text class="chart-label-strong num" x="${xFor(lastPoint.day) + 9}" y="${yFor(lastPoint.value) + 4}">${formatCompactMoney(lastPoint.value)}</text>`;
      }
    }

    // An invisible layer over the plot so the pointer is tracked everywhere, not only on the line.
    svg += `<rect class="hit-area" x="${padding.left}" y="${padding.top}" width="${Math.max(plotWidth, 0)}" height="${plotHeight}"/>`;
    return svg;
  });

  const removeHighlight = () => chart.svg()?.querySelectorAll('[data-highlight]').forEach((mark) => mark.remove());

  followPointer(container, chart, {
    onMove(pointerX) {
      if (!layout) return;
      const day = Math.round(((pointerX - padding.left) / layout.plotWidth) * (days - 1)) + 1;
      if (day < 1 || day > days) {
        chart.hideTooltip();
        return;
      }

      removeHighlight();
      const x = layout.xFor(day);
      let highlight = `<line data-highlight x1="${x}" x2="${x}" y1="${padding.top}" y2="${padding.top + layout.plotHeight}" stroke="var(--axis-line)" stroke-width="1"/>`;
      let rows = '';
      let highestPointY = null;

      for (const line of series) {
        const point = line.points.find((candidate) => candidate.day === day);
        if (!point) continue;
        const y = layout.yFor(point.value);
        highestPointY = highestPointY == null ? y : Math.min(highestPointY, y);
        highlight += `<circle data-highlight cx="${x}" cy="${y}" r="4" fill="${line.color}" stroke="var(--surface)" stroke-width="2"/>`;
        rows += `<div class="row"><span>${keySwatch(line.color, { width: 10, height: 2 })}${escapeHtml(line.name)}</span><b class="num">${formatMoney(point.value)}</b></div>`;
      }
      if (!rows) {
        chart.hideTooltip();
        return;
      }

      chart.svg().insertAdjacentHTML('beforeend', highlight);
      chart.showTooltip(`<div style="color:var(--faint);margin-bottom:4px">${escapeHtml(dayLabel(day))}</div>${rows}`, x, highestPointY ?? padding.top);
    },
    onLeave: removeHighlight,
  });
}
