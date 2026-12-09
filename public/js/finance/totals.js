// The sums behind every page: how much you spent, how much came in, by category and over time.

import { addMonths, daysInMonth } from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { isHousingKind, isOneTimeKind, isSpendingKind } from './kinds.js';
import { referenceDate } from './spending.js';

/** A period is one calendar month ({ mode: 'month', month: '2026-10' }) or everything ({ mode: 'all' }). */
export function isInPeriod(transaction, period) {
  return period.mode === 'all' || transaction.month === period.month;
}

/** Adds an amount to a running total kept in a Map. */
function addTo(map, key, amount) {
  map.set(key, (map.get(key) || 0) + amount);
}

/**
 * Totals for a list of transactions. Spending is positive: a $12 charge adds 12, a $5 refund takes 5 off.
 * Tuition, transfers, card payments, investing and cancelled items stay out of spending and money in.
 * One-time purchases are added up apart, in `oneTime` (money out is positive, a refund takes off), and
 * `oneTimeCount` counts the purchases (not the refunds). They are never part of `spent`, but they are still money
 * out, so `net` (money in minus everything that went out) takes them off too.
 * Housing set apart (kinds.js) works the same way in `housing` and `housingCount`: never in `spent`, always in `net`.
 */
export function summarizeTransactions(database, transactions) {
  const totals = {
    spent: 0,
    oneTime: 0,
    oneTimeCount: 0,
    housing: 0,
    housingCount: 0,
    moneyIn: 0,
    familySupport: 0,
    invested: 0,
    tuitionIn: 0,
    tuitionOut: 0,
    purchaseCount: 0,
    spentByCategory: new Map(),
    spentByGroup: new Map(),
    moneyInByCategory: new Map(),
  };

  for (const transaction of transactions) {
    for (const part of transaction.parts) {
      const group = database.categories.get(part.category)?.group || 'Other';

      if (isSpendingKind(part.kind)) {
        const spent = -part.amount; // a charge is negative in its account, so flip it
        totals.spent += spent;
        addTo(totals.spentByCategory, part.category, spent);
        addTo(totals.spentByGroup, group, spent);
        totals.purchaseCount++;
      } else if (isOneTimeKind(part.kind)) {
        totals.oneTime += -part.amount;
        if (part.amount < 0) totals.oneTimeCount++;
      } else if (isHousingKind(part.kind)) {
        totals.housing += -part.amount;
        if (part.amount < 0) totals.housingCount++;
      } else if (part.kind === 'family') {
        totals.familySupport += part.amount;
        totals.moneyIn += part.amount;
        addTo(totals.moneyInByCategory, part.category, part.amount);
      } else if (part.kind === 'income') {
        totals.moneyIn += part.amount;
        addTo(totals.moneyInByCategory, part.category, part.amount);
      } else if (part.kind === 'invest') {
        totals.invested += -part.amount;
      } else if (part.kind === 'tuition') {
        if (part.amount > 0) totals.tuitionIn += part.amount;
        else totals.tuitionOut += -part.amount;
      }
    }
  }

  for (const key of ['spent', 'oneTime', 'housing', 'moneyIn', 'familySupport', 'invested', 'tuitionIn', 'tuitionOut']) {
    totals[key] = roundToCents(totals[key]);
  }
  totals.net = roundToCents(totals.moneyIn - totals.spent - totals.oneTime - totals.housing);
  return totals;
}

/**
 * The small note under a Net figure (Overview, Year in review, the PDF). One-time purchases and housing are in net
 * but not in "spent", so when the period has any, the note says so rather than leaving the sum a mystery.
 * `housing` is optional so older callers keep working.
 */
export function netNote(oneTime, housing = 0) {
  const hasOneTime = oneTime > 0.004;
  const hasHousing = housing > 0.004;
  if (hasOneTime && hasHousing) return 'Money in minus spending, one-time and housing included';
  if (hasOneTime) return 'Money in minus spending, one-time included';
  if (hasHousing) return 'Money in minus spending, housing included';
  return 'Money in minus spending';
}

/**
 * Spending added up day by day through one month: [{ day: 1, value: 12.5 }, { day: 2, value: 30 }, …].
 * The current month stops at today, a past month runs to its last day, a future month is empty.
 * "Today" is referenceDate's: the real today, or in the demo the day its made-up history ends.
 */
export function runningSpendingByDay(database, month) {
  const dayCount = daysInMonth(month);
  const spentOnDay = new Array(dayCount).fill(0);

  for (const transaction of database.transactions) {
    if (transaction.month !== month) continue;
    const dayIndex = Number(transaction.date.slice(8)) - 1;
    for (const part of transaction.parts) {
      if (isSpendingKind(part.kind)) spentOnDay[dayIndex] += -part.amount;
    }
  }

  const today = referenceDate(database);
  let lastDay = 0;
  if (today.startsWith(month)) lastDay = Number(today.slice(8));
  else if (today > month) lastDay = dayCount;

  let runningTotal = 0;
  return spentOnDay.slice(0, lastDay).map((spent, index) => {
    runningTotal += spent;
    return { day: index + 1, value: roundToCents(runningTotal) };
  });
}

/**
 * This month so far against the same point last month: by day 16 you'd spent X, last month Y.
 * Null when there is no previous month to compare with.
 */
export function paceAgainstLastMonth(database, month) {
  const previousMonth = addMonths(month, -1);
  const thisMonth = runningSpendingByDay(database, month);
  const lastMonth = runningSpendingByDay(database, previousMonth);
  if (!thisMonth.length || !lastMonth.length || !database.months.includes(previousMonth)) return null;

  const day = thisMonth.length;
  const lastMonthByThen = lastMonth[Math.min(day, lastMonth.length) - 1]?.value ?? 0;
  return { spentSoFar: thisMonth[thisMonth.length - 1].value, lastMonthByThen, previousMonth, day };
}

/** One row per month for the last few months: spending by group, one-time purchases, housing and money in. */
export function monthlyTotals(database, monthCount = 6) {
  return database.months.slice(-monthCount).map((month) => {
    const totals = summarizeTransactions(database, database.transactions.filter((transaction) => transaction.month === month));
    return { month, spent: totals.spent, oneTime: totals.oneTime, housing: totals.housing, moneyIn: totals.moneyIn, spentByGroup: totals.spentByGroup };
  });
}
