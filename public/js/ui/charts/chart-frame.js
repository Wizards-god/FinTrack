// The parts every chart shares: a responsive <svg>, a tooltip, pointer tracking and a tidy y-axis.
//
// Charts are drawn by hand as SVG strings. No chart library: they're small, they follow the theme's
// colors through CSS variables, and the whole picture stays in one place you can read.

import { formatCompactMoney } from '../../core/format.js';

/**
 * A y-axis with round numbers: the smallest "nice" step (1, 2, 2.5 or 5 times a power of ten)
 * that covers the largest value in at most five steps. niceAxis(437) → max 500, ticks 0…500 by 100.
 */
export function niceAxis(largestValue) {
  if (!(largestValue > 0)) return { max: 10, ticks: [0, 2.5, 5, 7.5, 10] };

  const magnitude = Math.pow(10, Math.floor(Math.log10(largestValue / 5)));
  for (const multiplier of [1, 2, 2.5, 5, 10, 20, 25, 50]) {
    const step = multiplier * magnitude;
    const stepCount = Math.max(Math.ceil(largestValue / step - 1e-9), 1);
    if (stepCount <= 5) {
      return { max: step * stepCount, ticks: Array.from({ length: stepCount + 1 }, (_, index) => index * step) };
    }
  }
  return { max: largestValue, ticks: [0, largestValue] };
}

/** Horizontal grid lines with their dollar labels on the left. The zero line is a little stronger. */
export function gridLinesWithLabels(axis, yFor, left, right) {
  return axis.ticks.map((tick) => {
    const lineClass = tick === 0 ? 'base-line' : 'grid-line';
    return `<line class="${lineClass}" x1="${left}" x2="${right}" y1="${yFor(tick)}" y2="${yFor(tick)}"/>`
      + `<text class="chart-tick num" x="${left - 8}" y="${yFor(tick) + 4}" text-anchor="end">${formatCompactMoney(tick)}</text>`;
  }).join('');
}

/**
 * Puts a chart in `container` and redraws it whenever the container changes width.
 * `drawContents(width)` returns the SVG markup for that width.
 * Gives back helpers to find the <svg> and to show or hide the tooltip.
 */
export function mountChart(container, height, drawContents) {
  container.classList.add('chart');
  container.innerHTML = '';

  const tooltip = document.createElement('div');
  tooltip.className = 'chart-tooltip';
  tooltip.setAttribute('role', 'tooltip');
  // The tooltip follows a pointer and is empty until then, so screen readers skip it while it's hidden.
  tooltip.setAttribute('aria-hidden', 'true');

  // Screen readers can't see the picture, so the <svg> is named after the card it sits in
  // ("Chart: Month by month"). Nothing on screen changes.
  const heading = container.closest('.card')?.querySelector('.card-title')?.textContent.trim();
  const chartName = heading ? `Chart: ${heading}` : 'Chart';

  let drawnAtWidth = 0;
  const draw = () => {
    const width = Math.round(container.clientWidth);
    // Skip while hidden (width 0), and ignore 1px wobbles so a resize can't trigger a redraw loop.
    if (!width || Math.abs(width - drawnAtWidth) < 2) return;
    drawnAtWidth = width;
    container.innerHTML = `<svg viewBox="0 0 ${width} ${height}" height="${height}" role="img">${drawContents(width)}</svg>`;
    container.querySelector('svg').setAttribute('aria-label', chartName);
    container.appendChild(tooltip);
  };
  new ResizeObserver(draw).observe(container);
  draw();

  return {
    svg: () => container.querySelector('svg'),

    /** Shows the tooltip near (x, y): to the right of the pointer if it fits, else to the left; above if it fits, else below. */
    showTooltip(html, x, y) {
      tooltip.innerHTML = html;
      tooltip.classList.add('visible');
      tooltip.removeAttribute('aria-hidden');

      const containerWidth = container.clientWidth;
      const tooltipWidth = tooltip.offsetWidth;
      const tooltipHeight = tooltip.offsetHeight;

      let left = x + 14;
      if (left + tooltipWidth > containerWidth) left = x - tooltipWidth - 14;
      if (left < 0) left = Math.max(0, Math.min(containerWidth - tooltipWidth, x - tooltipWidth / 2));

      let top = y - tooltipHeight - 12;
      if (top < -8) top = y + 14;

      tooltip.style.left = `${left}px`;
      tooltip.style.top = `${top}px`;
    },

    hideTooltip() {
      tooltip.classList.remove('visible');
      tooltip.setAttribute('aria-hidden', 'true');
    },
  };
}

/**
 * Calls onMove(x, y) with the pointer's position inside the chart, for a mouse moving over it
 * or a finger tapping it. When the pointer leaves, the tooltip hides and onLeave tidies up.
 */
export function followPointer(container, chart, { onMove, onLeave = () => {} }) {
  const reportPosition = (event) => {
    const svg = chart.svg();
    if (!svg) return;
    const box = svg.getBoundingClientRect();
    onMove(event.clientX - box.left, event.clientY - box.top);
  };
  container.addEventListener('pointermove', reportPosition);
  container.addEventListener('pointerdown', reportPosition);
  container.addEventListener('pointerleave', () => {
    chart.hideTooltip();
    onLeave();
  });
}

/** A small colored key mark for tooltip rows. */
export function keySwatch(color, { width = 8, height = 8 } = {}) {
  const radius = 2;
  return `<i style="width:${width}px;height:${height}px;border-radius:${radius}px;background:${color};display:inline-block"></i>`;
}
