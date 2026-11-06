// Where this month's spending is heading: a best guess for the month's total, and a likely range
// around it, worked out from how you've been spending lately.
//
// How the forecast works, in plain words:
//
// 1. A typical day. Take each of the last 90 days (days with no spending count as $0). Trim the few
//    biggest days down to the size of the 95th-percentile day, so one laptop or one rent payment
//    doesn't make every future day look expensive. The average of those days is `typicalDay`, and
//    how far a day usually strays from that average is the "spread" (the standard deviation).
//
// 2. The daily rate for the rest of the month blends that typical day with this month's own pace
//    (its days trimmed the same way). Early in the month there's little of this month to go on, so
//    the typical day counts for more; later, this month's pace takes over. On the 6th of a 30-day
//    month this month's pace counts for 6/30 = 20%; on the 24th, for 80%.
//
// 3. The forecast is what's been spent so far plus the daily rate for every day still to come.
//    Big purchases already made are in "spent so far" in full; only the trimmed, everyday rate is
//    carried forward.
//
// 4. The likely range (the "80% band"). If the days ahead behave like the past 90, the month's
//    total should land between `low` and `high` about 4 months in 5. That's the forecast plus or
//    minus 1.28 × spread × √(days left): on a bell curve, 80% of outcomes fall within 1.28 spreads
//    of the middle. It grows with the square root of the days left, not the days themselves,
//    because a pricey day and a cheap day partly cancel out. So the range is wide early in the
//    month and closes to nothing on the last day. `low` never drops below what's already spent.
//
// With under 14 days of history there's no "typical day" worth the name, so the forecast simply
// carries this month's pace forward and allows ±25% on the part still to come.
//
// What it can't know: a bill that hasn't arrived yet this month (rent due on the 28th) is only
// covered as far as it's part of an ordinary day.

import { addDays, addMonths, daysInMonth } from '../core/format.js';
import { roundToCents, sumBy } from '../core/math.js';
import { dailySpending } from './patterns.js';
import { firstTransactionDate, referenceDate } from './spending.js';
import { summarizeTransactions } from './totals.js';

const HISTORY_DAYS = 90; // "lately" means the 90 days before today
const MINIMUM_HISTORY_DAYS = 14; // with less than two weeks of history, fall back to this month's pace alone
const BIG_DAY_PERCENTILE = 0.95; // days bigger than the 95th-percentile day are trimmed down to it
const EIGHTY_PERCENT_SPREADS = 1.28; // 80% of a bell curve lies within 1.28 standard deviations of the middle
const FALLBACK_RANGE_SHARE = 0.25; // with too little history: ±25% of the spending still to come

/**
 * The month-end forecast for `month`. Null unless `month` is the month containing `today`:
 * past months are already known, and future ones haven't started.
 *
 *   { month, day, daysInMonth, daysLeft,
 *     spentSoFar,       // spending from the 1st through today (today counts as spent so far)
 *     projected,        // the best guess for the month's total
 *     low, high,        // the 80% range around it: 4 months in 5 should end up in here
 *     dailyRate,        // spending per day assumed for the days left
 *     typicalDay,       // an ordinary day lately, after trimming the biggest days
 *     lastMonthTotal,   // what last month came to, or null when there's no last month
 *     historyDays,      // how many days of history the typical day is based on (0–90)
 *     usedHistory,      // false with under 14 days of history: the forecast then carries this month's own pace forward
 *     path: [{ day, value, low, high }] }  // the forecast day by day, from today to the month's last day
 *
 * The path starts at today with low = value = high = spentSoFar, so on a chart it joins the
 * "spent so far" line and fans out from there.
 *
 * projectMonthEnd(database, '2026-10', { today: '2026-10-16' })
 *   → { day: 16, daysLeft: 15, spentSoFar: 412.3, projected: 790.15, low: 702.4, high: 877.9, … }
 */
export function projectMonthEnd(database, month, { today = referenceDate(database) } = {}) {
  if (today.slice(0, 7) !== month) return null;

  const day = Number(today.slice(8));
  const dayCount = daysInMonth(month);
  const daysLeft = dayCount - day;

  // This month's days, from the 1st or from the first day there's any data, whichever is later. Like
  // recentDailyTotals: days before the very first transaction weren't quiet days, there just wasn't any data yet.
  const monthStart = `${month}-01`;
  const historyStart = firstTransactionDate(database);
  const firstDayWithData = historyStart && historyStart > monthStart ? historyStart : monthStart;
  const thisMonthDays = dailySpending(database, { from: firstDayWithData, to: today }).map((entry) => entry.total);
  const spentSoFar = roundToCents(sumBy(thisMonthDays));

  const history = recentDailyTotals(database, today);
  const usedHistory = history.length >= MINIMUM_HISTORY_DAYS;
  const estimate = usedHistory
    ? estimateFromHistory(history, thisMonthDays, day, dayCount)
    : estimateFromThisMonthAlone(spentSoFar, thisMonthDays.length);

  // The forecast for every day from today to the end of the month.
  const path = [];
  for (let pathDay = day; pathDay <= dayCount; pathDay++) {
    const daysAhead = pathDay - day;
    const value = spentSoFar + estimate.dailyRate * daysAhead;
    const halfWidth = estimate.rangeHalfWidth(daysAhead);
    path.push({
      day: pathDay,
      value: roundToCents(value),
      low: roundToCents(Math.max(spentSoFar, value - halfWidth)),
      high: roundToCents(value + halfWidth),
    });
  }
  const monthEnd = path[path.length - 1];

  return {
    month,
    day,
    daysInMonth: dayCount,
    daysLeft,
    spentSoFar,
    projected: monthEnd.value,
    low: monthEnd.low,
    high: monthEnd.high,
    dailyRate: roundToCents(estimate.dailyRate),
    typicalDay: roundToCents(estimate.typicalDay),
    lastMonthTotal: totalForMonth(database, addMonths(month, -1)),
    historyDays: history.length,
    usedHistory,
    path,
  };
}

/* -------------------------------------------------------------------------- */
/* The two ways of estimating the days ahead                                  */
/* -------------------------------------------------------------------------- */

/**
 * The normal case, steps 1, 2 and 4 from the top of this file.
 * Gives back { typicalDay, dailyRate, rangeHalfWidth(daysAhead) }.
 */
function estimateFromHistory(history, thisMonthDays, day, dayCount) {
  const bigDayLimit = percentile(history, BIG_DAY_PERCENTILE);
  const trimmedHistory = history.map((total) => trimDay(total, bigDayLimit));
  const typicalDay = average(trimmedHistory);
  const spread = standardDeviation(trimmedHistory);

  const thisMonthPace = average(thisMonthDays.map((total) => trimDay(total, bigDayLimit)));
  const shareOfMonthGone = day / dayCount;
  const dailyRate = shareOfMonthGone * thisMonthPace + (1 - shareOfMonthGone) * typicalDay;

  return {
    typicalDay,
    dailyRate,
    rangeHalfWidth: (daysAhead) => EIGHTY_PERCENT_SPREADS * spread * Math.sqrt(daysAhead),
  };
}

/**
 * The fallback for a brand-new history: carry this month's pace (spending per day since the month or
 * the data began) forward, ±25% on what's still to come. A month where refunds outweigh purchases so
 * far is treated as a pace of zero, not a negative one.
 */
function estimateFromThisMonthAlone(spentSoFar, daysWithData) {
  const pace = daysWithData ? Math.max(0, spentSoFar / daysWithData) : 0;
  return {
    typicalDay: pace,
    dailyRate: pace,
    rangeHalfWidth: (daysAhead) => FALLBACK_RANGE_SHARE * pace * daysAhead,
  };
}

/* -------------------------------------------------------------------------- */
/* Data helpers                                                               */
/* -------------------------------------------------------------------------- */

/**
 * Spending on each of the 90 days before today, oldest first (today is still under way, so it's not
 * history yet). Days before the very first transaction are left out: they weren't quiet days, they
 * were days before there was any data.
 */
function recentDailyTotals(database, today) {
  const historyStart = firstTransactionDate(database);
  if (!historyStart) return [];

  let from = addDays(today, -HISTORY_DAYS);
  if (from < historyStart) from = historyStart;
  return dailySpending(database, { from, to: addDays(today, -1) }).map((entry) => entry.total);
}

/** A whole month's spending, or null when the database has nothing for that month. */
function totalForMonth(database, month) {
  if (!database.months.includes(month)) return null;
  const transactions = database.transactions.filter((transaction) => transaction.month === month);
  return summarizeTransactions(database, transactions).spent;
}

/* -------------------------------------------------------------------------- */
/* Statistics, kept small                                                     */
/* -------------------------------------------------------------------------- */

/**
 * One day's total, ready for averaging: a big day is trimmed down to `limit`, and a day where
 * refunds outweighed purchases counts as 0. Either way, one unusual day can't drag the forecast around.
 */
function trimDay(total, limit) {
  return Math.min(Math.max(total, 0), limit);
}

function average(values) {
  return values.length ? sumBy(values) / values.length : 0;
}

/** How far values usually sit from their average: the square root of the average squared distance. */
function standardDeviation(values) {
  if (!values.length) return 0;
  const mean = average(values);
  const averageSquaredDistance = average(values.map((value) => (value - mean) ** 2));
  return Math.sqrt(averageSquaredDistance);
}

/**
 * The value that `fraction` of the values sit at or below. percentile([10, 20, 30, 40, 50], 0.5) → 30.
 * When the spot falls between two values it takes the point that far between them, so
 * percentile([10, 20], 0.95) → 19.5.
 */
function percentile(values, fraction) {
  const sorted = values.slice().sort((a, b) => a - b);
  const position = (sorted.length - 1) * fraction;
  const below = Math.floor(position);
  const above = Math.ceil(position);
  const partWay = position - below;
  return sorted[below] + (sorted[above] - sorted[below]) * partWay;
}
