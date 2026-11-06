// When you spend: by day of the week, by time of day, and day by day across a calendar.
//
// Two kinds of sum live here, on purpose:
//   - The weekday and time-of-day patterns count purchases only. A refund says when a shop gave
//     money back, not when you chose to spend, so it would only blur the picture.
//   - dailySpending counts what each day added to spending, refunds included (a refund takes off),
//     so a month of days adds up to the month's total on Overview.
//
// Weeks start on Monday everywhere in this file.

import { addDays, parseCalendarDate } from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { countsAsSpending, firstTransactionDate, referenceDate, spendingIn } from './spending.js';

/**
 * The parts of the day the time-of-day pattern is split into, on a 24-hour clock.
 * `from` is included and `to` is not, so 17:00 is Evening and 16:59 is still Afternoon.
 */
export const TIME_BANDS = [
  { label: 'Night', from: 0, to: 5 },
  { label: 'Morning', from: 5, to: 11 },
  { label: 'Midday', from: 11, to: 14 },
  { label: 'Afternoon', from: 14, to: 17 },
  { label: 'Evening', from: 17, to: 21 },
  { label: 'Late', from: 21, to: 24 },
];

/** Short weekday names, Monday first. */
export const WEEKDAY_NAMES = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

/* -------------------------------------------------------------------------- */
/* Calendar days ("2026-10-16")                                               */
/* -------------------------------------------------------------------------- */

/** The day of the week, Monday first: 0 = Monday … 6 = Sunday. weekdayIndex("2026-10-16") → 4 (a Friday). */
export function weekdayIndex(isoDate) {
  const sundayFirst = parseCalendarDate(isoDate).getDay(); // JavaScript counts from Sunday = 0
  return (sundayFirst + 6) % 7;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** What a purchase cost, or 0 for anything that isn't a purchase (a refund, a transfer, money in…). */
function purchaseAmount(transaction) {
  const spent = spendingIn(transaction);
  return spent > 0 ? spent : 0;
}

/** "13:39" → the TIME_BANDS entry that hour falls in (Midday). Undefined for a time that can't be read. */
function timeBandFor(time) {
  const hour = Number(time.split(':')[0]);
  return TIME_BANDS.find((band) => hour >= band.from && hour < band.to);
}

/** The earliest and latest dates among some transactions, in any order: { first, last }. */
function dateSpan(transactions) {
  let first = null;
  let last = null;
  for (const transaction of transactions) {
    if (first === null || transaction.date < first) first = transaction.date;
    if (last === null || transaction.date > last) last = transaction.date;
  }
  return { first, last };
}

/* -------------------------------------------------------------------------- */
/* Patterns                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Purchases on a grid of weekday × time of day, for the heatmap:
 *
 *   { rows: [{ weekday: 'Mon', cells: [{ band: 'Night', total, count }, …one per TIME_BANDS entry] }, …Mon to Sun],
 *     timedCount,    // purchases that had a time and are on the grid
 *     untimedCount,  // purchases with no time (only card rows carry one), left off the grid
 *     maxTotal }     // the biggest cell, so the heatmap knows what "darkest" means
 *
 * `database` isn't needed for the sums; it's taken so every insight is called the same way.
 */
export function spendingByWeekdayAndTime(database, transactions) {
  const rows = WEEKDAY_NAMES.map((weekday) => ({
    weekday,
    cells: TIME_BANDS.map((band) => ({ band: band.label, total: 0, count: 0 })),
  }));
  let timedCount = 0;
  let untimedCount = 0;

  for (const transaction of transactions) {
    const spent = purchaseAmount(transaction);
    if (!spent) continue;

    const band = transaction.time ? timeBandFor(transaction.time) : undefined;
    if (!band) {
      untimedCount++;
      continue;
    }

    const cell = rows[weekdayIndex(transaction.date)].cells[TIME_BANDS.indexOf(band)];
    cell.total += spent;
    cell.count++;
    timedCount++;
  }

  let maxTotal = 0;
  for (const row of rows) {
    for (const cell of row.cells) {
      cell.total = roundToCents(cell.total);
      maxTotal = Math.max(maxTotal, cell.total);
    }
  }

  return { rows, timedCount, untimedCount, maxTotal };
}

/**
 * Purchases by day of the week, with or without a time:
 * [{ weekday: 'Mon', total, count, dayCount, averagePerDay }, …Mon to Sun]
 *
 * `averagePerDay` is "an average Monday": the Mondays' total divided by how many Mondays the range
 * holds (`dayCount`), quiet Mondays included. The range is `from`–`to` when given, otherwise the
 * first to the last date among the transactions.
 */
export function spendingByWeekday(database, transactions, { from, to } = {}) {
  const weekdays = WEEKDAY_NAMES.map((weekday) => ({ weekday, total: 0, count: 0, dayCount: 0 }));

  for (const transaction of transactions) {
    const spent = purchaseAmount(transaction);
    if (!spent) continue;

    const weekday = weekdays[weekdayIndex(transaction.date)];
    weekday.total += spent;
    weekday.count++;
  }

  // Count the Mondays, Tuesdays… in the range. ISO dates sort as text, so <= works on them.
  const span = dateSpan(transactions);
  const firstDay = from ?? span.first;
  const lastDay = to ?? span.last;
  if (firstDay && lastDay) {
    for (let date = firstDay; date <= lastDay; date = addDays(date, 1)) {
      weekdays[weekdayIndex(date)].dayCount++;
    }
  }

  return weekdays.map((weekday) => ({
    weekday: weekday.weekday,
    total: roundToCents(weekday.total),
    count: weekday.count,
    dayCount: weekday.dayCount,
    averagePerDay: weekday.dayCount ? roundToCents(weekday.total / weekday.dayCount) : 0,
  }));
}

/**
 * Spending on every calendar day from `from` to `to` (both included), oldest first, quiet days too:
 * [{ date: '2026-10-16', total, count }]
 *
 * `total` is what the day added to spending (a refund takes off, so a day with only a refund can
 * dip below zero). `count` is the number of purchases that day.
 * Without `to` the range ends on referenceDate(database); without `from` it starts at the oldest transaction.
 *
 * dailySpending(database, { from: '2026-10-14', to: '2026-10-16' })
 *   → [{ date: '2026-10-14', total: 6.69, count: 1 }, { date: '2026-10-15', total: 0, count: 0 }, …]
 */
export function dailySpending(database, { from, to = referenceDate(database) } = {}) {
  const firstDay = from ?? firstTransactionDate(database) ?? to;

  // One entry for every day up front, so days with no spending are there as zeros.
  const days = new Map();
  for (let date = firstDay; date <= to; date = addDays(date, 1)) {
    days.set(date, { date, total: 0, count: 0 });
  }

  for (const transaction of database.transactions) {
    const day = days.get(transaction.date);
    if (!day || !countsAsSpending(transaction)) continue;

    const spent = spendingIn(transaction);
    day.total += spent;
    if (spent > 0) day.count++;
  }

  return [...days.values()].map((day) => ({ date: day.date, total: roundToCents(day.total), count: day.count }));
}
