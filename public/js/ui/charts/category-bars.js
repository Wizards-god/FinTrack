// Horizontal bars, one row per category: "Dining Out ███████ $86.20 31%".
// Plain HTML rather than SVG, so the text wraps and stays crisp at any size.

import { escapeHtml } from '../../core/dom.js';
import { formatMoney } from '../../core/format.js';

/**
 * rows: [{ label, value, color, href? }]. A row with an href becomes a link (to that category's activity).
 * The longest bar fills the track; the percentages are of `total` (or of the rows' sum).
 *
 * `apart` ([{ label, value, href? }]: One-time, Housing), when given, adds separate rows below the others: no bar,
 * no percentage, and "Not in the totals above", because they are not part of regular spending.
 * They have no bar on purpose, so one huge rent payment never shrinks the regular categories' bars.
 * `oneTime` ({ label, value, href? }) is the same for a single row, kept for older callers.
 */
export function categoryBars(rows, { total, apart = [], oneTime = null } = {}) {
  const apartRows = oneTime ? [oneTime, ...apart] : apart;
  if (!rows.length && !apartRows.length) return '<div class="empty"><b>No spending here yet</b>Nothing in this period.</div>';

  const largestValue = Math.max(...rows.map((row) => row.value), 0.01);
  const grandTotal = total ?? rows.reduce((sum, row) => sum + Math.max(row.value, 0), 0);

  const rowHtml = rows.map((row) => {
    const percentOfTotal = grandTotal > 0 ? Math.round((row.value / grandTotal) * 100) : 0;
    const barLengthPercent = Math.max(0, (row.value / largestValue) * 100);
    const tag = row.href ? 'a' : 'div';
    return `<${tag} class="bar-row" role="row" ${row.href ? `href="${escapeHtml(row.href)}"` : ''}>
      <span class="bar-name" role="cell"><span class="dot" style="background:${row.color}"></span><span>${escapeHtml(row.label)}</span></span>
      <span class="bar-track" role="cell" aria-hidden="true"><span class="bar-fill" style="width:${barLengthPercent}%;background:${row.color}"></span></span>
      <span class="bar-value num" role="cell">${formatMoney(row.value)}<small>${percentOfTotal}%</small></span>
    </${tag}>`;
  });

  return `<div class="bars" role="table">${rowHtml.join('')}</div>${apartRows.length ? apartRowsHtml(apartRows) : ''}`;
}

/** The apart-from-the-rest rows (one-time purchases, housing), with one note under them. */
function apartRowsHtml(apartRows) {
  const rows = apartRows.map((row) => {
    const tag = row.href ? 'a' : 'div';
    return `<${tag} class="bar-row" ${row.href ? `href="${escapeHtml(row.href)}"` : ''}>
      <span class="bar-name"><span class="dot hatched"></span><span>${escapeHtml(row.label)}</span></span>
      <span class="bar-track" aria-hidden="true"></span>
      <span class="bar-value num">${formatMoney(row.value)}</span>
    </${tag}>`;
  });
  return `<div class="bars-apart">${rows.join('')}<p class="bar-note">Not in the totals above</p></div>`;
}
