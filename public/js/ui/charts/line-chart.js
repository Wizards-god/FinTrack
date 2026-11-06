// Running-total lines through a month: "spent so far, day by day", this month against last month.
// It can also show where the month is heading: a dashed forecast line with a soft band around it.

import { escapeHtml } from '../../core/dom.js';
import { formatCompactMoney, formatMoney } from '../../core/format.js';
import { followPointer, gridLinesWithLabels, keySwatch, mountChart, niceAxis } from './chart-frame.js';

const BAND_OPACITY = 0.14; // the likely-range band: a touch stronger than the 0.10 fill under the main line
const DASH_PATTERN = '4 6'; // dash, gap (in px) for a forecast line

/**
 * series: [{ name, color, points: [{ day, value }], muted?, dashed? }]. A muted line (last month) is drawn
 * plainly; the main line gets a soft fill underneath and its latest value printed at its tip.
 * A dashed line is a forecast, e.g. { name: 'Projected', color, points, dashed: true }: no fill under it,
 * and a hollow dot at its end because that day hasn't happened yet.
 *
 * band (optional): [{ day, low, high }], a likely range drawn as a soft area behind the lines,
 * in the main line's color. Hovering a day inside it adds a "Likely range" row to the tooltip.
 *
 * days: how many days the x-axis spans. dayLabel(day) names a day for the axis and tooltip.
 */
export function drawLineChart(container, { series, days, height = 220, dayLabel = (day) => day, band = null }) {
  const padding = { top: 14, right: 56, bottom: 26, left: 46 };
  const allValues = series.flatMap((line) => line.points.map((point) => point.value));
  if (band) allValues.push(...band.map((point) => point.high)); // the band's top edge has to fit on the chart too
  const axis = niceAxis(Math.max(...allValues, 1));
  const bandColor = mainLineColor(series);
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

    // The band goes in before the lines, so it sits behind them.
    if (band?.length) {
      svg += `<path d="${bandAreaPath(band, xFor, yFor)}" fill="${bandColor}" opacity="${BAND_OPACITY}"/>`;
    }

    for (const line of series) {
      if (!line.points.length) continue;
      const firstPoint = line.points[0];
      const lastPoint = line.points[line.points.length - 1];
      const path = line.points.map((point, index) => `${index ? 'L' : 'M'}${xFor(point.day).toFixed(1)},${yFor(point.value).toFixed(1)}`).join('');

      if (!line.muted && !line.dashed) {
        // The soft fill: the line's path, closed back along the zero line.
        const area = `${path}L${xFor(lastPoint.day).toFixed(1)},${yFor(0)}L${xFor(firstPoint.day).toFixed(1)},${yFor(0)}Z`;
        svg += `<path d="${area}" fill="${line.color}" opacity="0.10"/>`;
      }
      const dashes = line.dashed ? ` stroke-dasharray="${DASH_PATTERN}"` : '';
      svg += `<path d="${path}" fill="none" stroke="${line.color}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round" ${line.muted ? 'opacity="0.9"' : ''}${dashes}/>`;

      // The dot at the end of the line: solid for what happened, hollow for a forecast.
      const dotFill = line.dashed ? 'var(--surface)' : line.color;
      const dotRing = line.dashed ? line.color : 'var(--surface)';
      svg += `<circle cx="${xFor(lastPoint.day)}" cy="${yFor(lastPoint.value)}" r="4" fill="${dotFill}" stroke="${dotRing}" stroke-width="2"/>`;
      if (!line.muted) {
        svg += `<text class="chart-label-strong num" x="${xFor(lastPoint.day) + 9}" y="${yFor(lastPoint.value) + 4}">${formatCompactMoney(lastPoint.value)}</text>`;
      }
    }

    // An invisible layer over the plot so the pointer is tracked everywhere, not only on the line.
    svg += `<rect class="hit-area" x="${padding.left}" y="${padding.top}" width="${Math.max(plotWidth, 0)}" height="${plotHeight}"/>`;
    return svg;
  });

  const removeHighlight = () => chart.svg()?.querySelectorAll('[data-highlight]').forEach((mark) => mark.remove());

  /** True when a solid (not muted, not dashed) line has a point on this day. */
  const solidLineHasDay = (day) => series.some((line) => !line.muted && !line.dashed && line.points.some((point) => point.day === day));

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
        // A forecast starts on the solid line's last day with the same value; one row for it is enough.
        if (line.dashed && solidLineHasDay(day)) continue;

        const y = layout.yFor(point.value);
        highestPointY = highestPointY == null ? y : Math.min(highestPointY, y);
        highlight += `<circle data-highlight cx="${x}" cy="${y}" r="4" fill="${line.color}" stroke="var(--surface)" stroke-width="2"/>`;
        const swatchColor = line.dashed ? dashedSwatchBackground(line.color) : line.color;
        rows += `<div class="row"><span>${keySwatch(swatchColor, { width: 10, height: 2 })}${escapeHtml(line.name)}</span><b class="num">${formatMoney(point.value)}</b></div>`;
      }
      if (!rows) {
        chart.hideTooltip();
        return;
      }

      // Inside the band, also say how far either way the month could reasonably go.
      const bandPoint = band?.find((point) => point.day === day);
      if (bandPoint && bandPoint.high - bandPoint.low > 0.005) {
        const bandSwatch = keySwatch(`color-mix(in srgb, ${bandColor} 35%, transparent)`, { width: 10, height: 10 });
        const rangeText = `${formatCompactMoney(bandPoint.low)}–${formatCompactMoney(bandPoint.high)}`; // "$936–$1.1K"
        rows += `<div class="row"><span>${bandSwatch}Likely range</span><span class="num">${rangeText}</span></div>`;
      }

      chart.svg().insertAdjacentHTML('beforeend', highlight);
      chart.showTooltip(`<div style="color:var(--faint);margin-bottom:4px">${escapeHtml(dayLabel(day))}</div>${rows}`, x, highestPointY ?? padding.top);
    },
    onLeave: removeHighlight,
  });
}

/**
 * The color the band borrows: the main line's, i.e. the first line that is neither muted nor dashed
 * (failing that, the first one that isn't muted). The accent if there's no such line.
 */
function mainLineColor(series) {
  const mainLine = series.find((line) => !line.muted && !line.dashed) || series.find((line) => !line.muted);
  return mainLine?.color || 'var(--accent)';
}

/** The band's outline: along its top edge from left to right, back along its bottom edge, closed. */
function bandAreaPath(band, xFor, yFor) {
  const topEdge = band.map((point, index) => `${index ? 'L' : 'M'}${xFor(point.day).toFixed(1)},${yFor(point.high).toFixed(1)}`);
  const bottomEdge = band.slice().reverse().map((point) => `L${xFor(point.day).toFixed(1)},${yFor(point.low).toFixed(1)}`);
  return `${topEdge.join('')}${bottomEdge.join('')}Z`;
}

/** A dashed little line for the tooltip key, so the forecast's swatch looks like the forecast. */
function dashedSwatchBackground(color) {
  return `repeating-linear-gradient(90deg, ${color} 0 3px, transparent 3px 5px)`;
}
