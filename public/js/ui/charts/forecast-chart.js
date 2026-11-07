// The "Next 30 days" chart on the Spendable page: one dashed line for where spendable is heading, a soft
// band for the likely range, and a dot on every day a bill leaves or money arrives.
//
// This isn't drawLineChart because that chart only knows about amounts above zero. Spendable can dip below
// zero (that is the whole point of the warning), so this chart's y-axis reaches below the zero line when it
// needs to, and shades that area so the danger zone is easy to see.

import { escapeHtml } from '../../core/dom.js';
import { formatBalance, formatCompactMoney, formatShortDate, formatSignedMoney } from '../../core/format.js';
import { followPointer, gridLinesWithLabels, keySwatch, mountChart, niceAxis } from './chart-frame.js';

const BAND_OPACITY = 0.14;
const DASH_PATTERN = '4 6'; // dash, gap (in px): the same dashes the other forecast lines use
const DOT_RADIUS = 3.5; // a day with a bill or income on it
const LOWEST_LABEL_WIDTH = 64; // room reserved either side of the "Lowest" label so it stays inside the chart

/**
 * forecast: the result of forecastSpendable (finance/forecast.js).
 * Draws into `container`; redraws itself whenever the container changes width.
 */
export function drawForecastChart(container, forecast, { height = 260 } = {}) {
  const padding = { top: 18, right: 56, bottom: 26, left: 46 };
  const { path, days, lowest } = forecast;
  const axis = axisReachingBelowZero(path);
  const lineColor = 'var(--accent)';
  let layout = null; // set on every draw, read by the hover handler

  const chart = mountChart(container, height, (width) => {
    const plotWidth = width - padding.left - padding.right;
    const plotHeight = height - padding.top - padding.bottom;
    const xFor = (daysAhead) => padding.left + (daysAhead / days) * plotWidth;
    const yFor = (value) => padding.top + plotHeight - ((value - axis.min) / (axis.max - axis.min)) * plotHeight;
    layout = { xFor, plotWidth, plotHeight };

    let svg = `<title>Projected spendable money over the next ${days} days</title>`;

    // Below zero means carrying a balance on the card: tint that part of the chart.
    if (axis.min < 0) {
      svg += `<rect x="${padding.left}" y="${yFor(0)}" width="${Math.max(plotWidth, 0)}" height="${padding.top + plotHeight - yFor(0)}" fill="var(--negative)" opacity="0.07"/>`;
    }
    svg += gridLinesWithLabels(axis, yFor, padding.left, padding.left + plotWidth);

    // Day labels along the bottom: today, the quarters and the last day.
    for (const daysAhead of [0, Math.round(days / 4), Math.round(days / 2), Math.round((3 * days) / 4), days]) {
      const label = daysAhead === 0 ? 'Today' : formatShortDate(path[daysAhead].date);
      svg += `<text class="chart-tick num" x="${xFor(daysAhead)}" y="${height - 6}" text-anchor="middle">${escapeHtml(label)}</text>`;
    }

    // The band goes in before the line, so it sits behind it.
    svg += `<path d="${bandPath(path, xFor, yFor)}" fill="${lineColor}" opacity="${BAND_OPACITY}"/>`;

    const linePath = path.map((point, index) => `${index ? 'L' : 'M'}${xFor(index).toFixed(1)},${yFor(point.value).toFixed(1)}`).join('');
    svg += `<path d="${linePath}" fill="none" stroke="${lineColor}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round" stroke-dasharray="${DASH_PATTERN}"/>`;

    // A dot on every day with a bill or income: green when more came in than went out, amber otherwise.
    path.forEach((point, index) => {
      if (!point.events.length) return;
      const netAmount = point.events.reduce((total, event) => total + event.amount, 0);
      const dotColor = netAmount > 0 ? 'var(--positive)' : 'var(--warning)';
      svg += `<circle cx="${xFor(index)}" cy="${yFor(point.value)}" r="${DOT_RADIUS}" fill="${dotColor}" stroke="var(--surface)" stroke-width="1.5"/>`;
    });

    // Today's solid dot, and a hollow one where the forecast ends (that day hasn't happened yet).
    const endPoint = path[path.length - 1];
    svg += `<circle cx="${xFor(0)}" cy="${yFor(path[0].value)}" r="4" fill="${lineColor}" stroke="var(--surface)" stroke-width="2"/>`;
    svg += `<circle cx="${xFor(days)}" cy="${yFor(endPoint.value)}" r="4" fill="var(--surface)" stroke="${lineColor}" stroke-width="2"/>`;
    svg += `<text class="chart-label-strong num" x="${xFor(days) + 9}" y="${yFor(endPoint.value) + 4}">${formatCompactMoney(endPoint.value)}</text>`;

    svg += lowestPointMark(lowest, path, xFor, yFor, { left: padding.left, plotWidth });

    // An invisible layer over the plot so the pointer is tracked everywhere, not only on the line.
    svg += `<rect class="hit-area" x="${padding.left}" y="${padding.top}" width="${Math.max(plotWidth, 0)}" height="${plotHeight}"/>`;
    return svg;
  });

  const removeHighlight = () => chart.svg()?.querySelectorAll('[data-highlight]').forEach((mark) => mark.remove());

  followPointer(container, chart, {
    onMove(pointerX) {
      if (!layout) return;
      const daysAhead = Math.round(((pointerX - padding.left) / layout.plotWidth) * days);
      if (daysAhead < 0 || daysAhead > days) {
        chart.hideTooltip();
        return;
      }

      removeHighlight();
      const point = path[daysAhead];
      const x = layout.xFor(daysAhead);
      const y = padding.top + layout.plotHeight - ((point.value - axis.min) / (axis.max - axis.min)) * layout.plotHeight;
      const highlight = `<line data-highlight x1="${x}" x2="${x}" y1="${padding.top}" y2="${padding.top + layout.plotHeight}" stroke="var(--axis-line)" stroke-width="1"/>`
        + `<circle data-highlight cx="${x}" cy="${y}" r="4" fill="${lineColor}" stroke="var(--surface)" stroke-width="2"/>`;

      chart.svg().insertAdjacentHTML('beforeend', highlight);
      chart.showTooltip(tooltipHtml(point, daysAhead), x, y);
    },
    onLeave: removeHighlight,
  });
}

/**
 * A y-axis with round numbers that reaches below zero when the forecast (or its range) does.
 * Returns { min, max, ticks } like niceAxis, plus `min`. The step comes from niceAxis, so the labels
 * are as tidy as on the other charts.
 */
function axisReachingBelowZero(path) {
  const highest = Math.max(...path.map((point) => point.high), 1);
  const lowest = Math.min(...path.map((point) => point.low), 0);

  const step = niceStep(highest - lowest);
  const min = Math.floor(lowest / step) * step;
  const max = Math.max(Math.ceil(highest / step) * step, min + step);

  const ticks = [];
  for (let tick = min; tick <= max + step / 1000; tick += step) ticks.push(Math.round(tick * 100) / 100);
  return { min, max, ticks };
}

/** The distance between gridlines niceAxis would pick for a chart this tall. */
function niceStep(range) {
  const { ticks } = niceAxis(range);
  return ticks.length > 1 ? ticks[1] - ticks[0] : range;
}

/** The band's outline: along its top edge from left to right, back along its bottom edge, closed. */
function bandPath(path, xFor, yFor) {
  const topEdge = path.map((point, index) => `${index ? 'L' : 'M'}${xFor(index).toFixed(1)},${yFor(point.high).toFixed(1)}`);
  const bottomEdge = path.map((point, index) => `L${xFor(index).toFixed(1)},${yFor(point.low).toFixed(1)}`).reverse();
  return `${topEdge.join('')}${bottomEdge.join('')}Z`;
}

/** A ring around the lowest point of the line, with a small label above it ("Lowest $3.2K"). */
function lowestPointMark(lowest, path, xFor, yFor, { left, plotWidth }) {
  const daysAhead = path.findIndex((point) => point.date === lowest.date);
  if (daysAhead <= 0 || daysAhead === path.length - 1) return ''; // the first or last day already has its own dot

  const x = xFor(daysAhead);
  const y = yFor(lowest.value);
  const labelX = Math.min(Math.max(x, left + LOWEST_LABEL_WIDTH / 2), left + plotWidth - LOWEST_LABEL_WIDTH / 2);
  return `<circle cx="${x}" cy="${y}" r="7" fill="none" stroke="var(--text)" stroke-width="1.5"/>`
    + `<text class="chart-label num" x="${labelX}" y="${y + 21}" text-anchor="middle">Lowest ${formatCompactMoney(lowest.value)}</text>`;
}

/** The hover card: the day, what spendable is expected to be, its likely range and what happens that day. */
function tooltipHtml(point, daysAhead) {
  const title = daysAhead === 0 ? 'Today' : formatShortDate(point.date);
  let rows = `<div class="row"><span>Spendable</span><b class="num">${formatBalance(point.value)}</b></div>`;

  if (point.high - point.low > 0.005) {
    const rangeSwatch = keySwatch('color-mix(in srgb, var(--accent) 35%, transparent)', { width: 10, height: 10 });
    rows += `<div class="row"><span>${rangeSwatch}Likely range</span><span class="num">${formatCompactMoney(point.low)} to ${formatCompactMoney(point.high)}</span></div>`;
  }
  for (const event of point.events) {
    rows += `<div class="row"><span>${escapeHtml(event.label)}</span><b class="num">${formatSignedMoney(event.amount)}</b></div>`;
  }
  return `<div style="color:var(--faint);margin-bottom:4px">${escapeHtml(title)}</div>${rows}`;
}
