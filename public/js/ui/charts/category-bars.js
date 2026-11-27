// Horizontal bars, one row per category: "Dining Out ███████ $86.20 31%".
// Plain HTML rather than SVG, so the text wraps and stays crisp at any size.

import { escapeHtml } from '../../core/dom.js';
import { formatMoney } from '../../core/format.js';

/**
 * rows: [{ label, value, color, href? }]. A row with an href becomes a link (to that category's activity).
 * The longest bar fills the track; the percentages are of `total` (or of the rows' sum).
 *
 * `oneTime` ({ label, value, href? }), when given, adds a separate row below the others: hatched bar, no
 * percentage, and "Not in the totals above", because one-time purchases are not part of regular spending.
 */
export function categoryBars(rows, { total, oneTime = null } = {}) {
  if (!rows.length && !oneTime) return '<div class="empty"><b>No spending here yet</b>Nothing in this period.</div>';

  const largestValue = Math.max(...rows.map((row) => row.value), oneTime?.value ?? 0, 0.01);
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

  const oneTimeHtml = oneTime ? oneTimeRowHtml(oneTime, largestValue) : '';
  return `<div class="bars" role="table">${rowHtml.join('')}</div>${oneTimeHtml}`;
}

/** The apart-from-the-rest row for one-time purchases. */
function oneTimeRowHtml(oneTime, largestValue) {
  const barLengthPercent = Math.max(0, (oneTime.value / largestValue) * 100);
  const tag = oneTime.href ? 'a' : 'div';
  return `<div class="bars-apart"><${tag} class="bar-row" ${oneTime.href ? `href="${escapeHtml(oneTime.href)}"` : ''}>
      <span class="bar-name"><span class="dot hatched"></span><span>${escapeHtml(oneTime.label)}</span></span>
      <span class="bar-track" aria-hidden="true"><span class="bar-fill hatched" style="width:${barLengthPercent}%"></span></span>
      <span class="bar-value num">${formatMoney(oneTime.value)}</span>
    </${tag}><p class="bar-note">Not in the totals above</p></div>`;
}
