// The "Monthly spending" stacked columns, shared by Overview (in "All" mode) and Flow.

import { escapeHtml } from '../core/dom.js';
import { formatMonthAndYear, formatShortMonthName } from '../core/format.js';
import { GROUP_ORDER, groupColor } from '../finance/kinds.js';
import { monthlyTotals } from '../finance/totals.js';
import { drawStackedColumns } from './charts/stacked-columns.js';

/**
 * Draws the last six months into chartElement and their legend into legendElement.
 * Double-clicking a month calls openMonth(month). Returns the monthly totals it drew.
 */
export function drawMonthlySpending(chartElement, legendElement, database, openMonth) {
  const months = monthlyTotals(database, 6);
  const groupsWithSpending = GROUP_ORDER.filter((group) => months.some((month) => (month.spentByGroup.get(group) || 0) > 0.004));

  drawStackedColumns(chartElement, {
    height: 240,
    columns: months.map((month) => ({
      label: formatShortMonthName(month.month),
      title: formatMonthAndYear(month.month),
      month: month.month,
      parts: groupsWithSpending.map((group) => ({ label: group, value: Math.max(month.spentByGroup.get(group) || 0, 0), color: groupColor(group) })),
    })),
    onDoubleClick: (column) => openMonth(column.month),
  });

  legendElement.innerHTML = groupsWithSpending.map((group) => `<span><i style="background:${groupColor(group)}"></i>${escapeHtml(group)}</span>`).join('');
  return months;
}
