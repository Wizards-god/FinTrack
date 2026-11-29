// The periods an export can cover, shared by the PDF spending report (spending-report.js) and the
// CSV of transactions (transactions-csv.js), so both files always hold exactly the same days and are
// named the same way.
//
// A period is { mode: 'month', month: '2026-10' }, { mode: 'year', year: '2026' }, { mode: 'all' }
// or { mode: 'range', from: '2026-09-01', to: '2026-10-15' } (both days included).

import { formatDateRange, formatMonthAndYear } from '../core/format.js';
import { isInPeriod } from '../finance/totals.js';

/**
 * The transactions in the period, in the database's own order (newest first). A custom range
 * includes both its first and its last day.
 */
export function transactionsInPeriod(database, period) {
  if (period.mode === 'range') {
    return database.transactions.filter((transaction) => transaction.date >= period.from && transaction.date <= period.to);
  }
  if (period.mode === 'year') {
    return database.transactions.filter((transaction) => transaction.date.startsWith(`${period.year}-`));
  }
  return database.transactions.filter((transaction) => isInPeriod(transaction, period));
}

/** "October 2026", "2026", "All time", or for a custom range "Sep 1 – Oct 15, 2026". */
export function periodLabel(period) {
  if (period.mode === 'month') return formatMonthAndYear(period.month);
  if (period.mode === 'year') return String(period.year);
  if (period.mode === 'range') return formatDateRange(period.from, period.to);
  return 'All time';
}

/** Oldest first, the way you'd read a statement. Transactions without a time sort to the end of their day. Ties keep their order. */
export function oldestFirst(a, b) {
  if (a.sortKey < b.sortKey) return -1;
  if (a.sortKey > b.sortKey) return 1;
  return 0;
}
