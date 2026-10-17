// A tiny trend line with no axes, e.g. what you owed on the card across your last few screenshots.

/** values: plain numbers, oldest first. Needs at least two to draw a line. */
export function sparkline(values, { width = 120, height = 32, color = 'var(--palette-1)' } = {}) {
  if (values.length < 2) return '';

  const lowest = Math.min(...values);
  const highest = Math.max(...values);
  const range = highest - lowest || 1; // a flat line still needs a non-zero range
  const xs = values.map((_, index) => (index / (values.length - 1)) * (width - 8) + 4);
  const ys = values.map((value) => height - 4 - ((value - lowest) / range) * (height - 8));
  const path = xs.map((x, index) => `${index ? 'L' : 'M'}${x.toFixed(1)},${ys[index].toFixed(1)}`).join('');
  const lastX = xs[xs.length - 1];
  const lastY = ys[ys.length - 1];

  return `<svg viewBox="0 0 ${width} ${height}" width="${width}" height="${height}" aria-hidden="true">`
    + `<path d="${path}" fill="none" stroke="${color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`
    + `<circle cx="${lastX}" cy="${lastY}" r="3.5" fill="${color}" stroke="var(--surface)" stroke-width="2"/></svg>`;
}
