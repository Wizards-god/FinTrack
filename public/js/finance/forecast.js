// "Will I make it?": where your spendable money is heading over the next 30 days.
//
// Spendable (see spendable.js) is the cash in your bank accounts minus what you owe on your card. This file
// walks that number forward one day at a time, using only things the app can see in your history:
//
//   1. Everyday spending. A typical day's spending over the last 90 days, leaving out the recurring charges
//      (those are handled separately, below). Like projection.js, the few biggest days are trimmed down to the
//      95th-percentile day first, so one laptop doesn't make every future day look expensive.
//
//   2. Recurring charges (rent, phone, subscriptions: whatever findRecurring spots; rent is also guessed from your
//      latest Housing payment when it is set apart from spending and not spotted: see rent.js). Each one comes out of
//      the balance on the day it's expected, again and again if it comes weekly or monthly within the window.
//
//   3. Income that arrives on a schedule: the same merchant paying a steady amount at a steady rhythm
//      (a monthly transfer from family, a paycheck). If nothing like that is found, no income is assumed.
//      Money that is merely late is not counted until it shows up: a forecast should lean cautious.
//
// Card spending already counts against spendable the moment you swipe (the card balance goes up), so card
// payments are ignored here. Counting them would take the same money out twice.
//
// The likely range ("80% band") works like the one in projection.js: if days keep behaving like the last 90,
// the balance should land within 1.28 × spread × √(days ahead) of the middle line about 4 days in 5. The
// range grows with the square root of the days ahead, not the days themselves, because a pricey day and a
// cheap day partly cancel out.
//
// What it can't know: a one-off bill (a flight, a repair), a pay raise, a payment that moves to another day.

import { addDays, daysBetween, formatBalance, formatShortDate, toIsoDate } from '../core/format.js';
import { median, roundToCents, sumBy } from '../core/math.js';
import { findRecurring, upcomingCharges } from './recurring.js';
import { housingPaymentDates, housingPayments } from './rent.js';
import { spendableMoney } from './spendable.js';
import { firstTransactionDate, merchantKey, referenceDate, spendingIn } from './spending.js';

const DEFAULT_DAYS = 30; // how far ahead the forecast looks
const HISTORY_DAYS = 90; // "everyday spending" means the 90 days before today
const BIG_DAY_PERCENTILE = 0.95; // days bigger than the 95th-percentile day are trimmed down to it
const EIGHTY_PERCENT_SPREADS = 1.28; // 80% of a bell curve lies within 1.28 standard deviations of the middle

// "Tight" means spendable dips under a cushion: the larger of $100 and a week of everyday spending.
const CUSHION_MINIMUM = 100;
const CUSHION_DAYS_OF_SPENDING = 7;

// An alert about a squeeze is only worth sending when it is close enough to act on.
const ALERT_WITHIN_DAYS = 14;

/*
 * The income rhythms we look for, like recurring.js does for charges: the gaps between deposits must all
 * fall inside the range. Weekly and every-2-weeks need three deposits (two a week apart can be chance);
 * monthly needs two, in different months. The "semi-monthly" pay (1st and 15th) isn't covered: its gaps
 * wobble between 14 and 17 days, so it is treated as no schedule and no income is assumed.
 */
const INCOME_SCHEDULES = [
  { cadence: 'weekly', cadenceDays: 7, shortestGap: 6, longestGap: 8, fewestDeposits: 3 },
  { cadence: 'every 2 weeks', cadenceDays: 14, shortestGap: 12, longestGap: 16, fewestDeposits: 3 },
  { cadence: 'monthly', cadenceDays: 30, shortestGap: 26, longestGap: 35, fewestDeposits: 2 },
];

const INCOME_AMOUNT_TOLERANCE = 0.25; // recent deposits must be within 25% of their median
const INCOME_AMOUNTS_CHECKED = 3; // ...looking at the latest three, so a raise a while ago doesn't hide the income
const SMALLEST_INCOME = 10; // bank interest of a dollar or two isn't a paycheck; leave it out
const LAPSED_GRACE_DAYS = 3; // income is "lapsed" (stopped) when overdue by more than half a cycle plus 3 days

/**
 * The forecast of spendable money, day by day.
 *
 *   { start,             // today's spendable (see spendableMoney)
 *     today, days,
 *     path: [{ date, value, low, high, events: [{ label, amount }] }],  // day 0 (today) … day `days`
 *     lowest: { date, value },   // the lowest the middle line gets
 *     endValue,                  // where the middle line ends
 *     dailySpend,                // a typical day of everyday spending (recurring charges left out)
 *     historyDays,               // how many days of history dailySpend is based on (0–90)
 *     bills:  [{ date, merchant, amount }],  // every expected recurring charge in the window (amount positive)
 *     income: [{ date, label, amount }],     // every expected deposit in the window
 *     warning: null | { level: 'below-zero' | 'tight', date, value, message,
 *                       onlyIfSpendingRunsHigh }  // true when just the low end of the range dips, not the middle line
 *   }
 *
 * Day 0 has low = value = high = start; the band fans out from there. `events` on a day lists what
 * that day's bills (negative amounts) and income (positive amounts) are.
 *
 * forecastSpendable(database, { today: '2026-10-16' })
 *   → { start: 3499.71, path: [{ date: '2026-10-16', value: 3499.71, … }, …], lowest: { … }, warning: null, … }
 */
export function forecastSpendable(database, { today = referenceDate(database), days = DEFAULT_DAYS } = {}) {
  const lastDay = addDays(today, days);
  const start = spendableMoney(database).spendable;

  const recurringCharges = findRecurring(database, { today });
  const everyday = everydaySpending(database, today, recurringCharges);
  const bills = [...expectedBills(recurringCharges, today, lastDay), ...guessedRentBills(database, recurringCharges, today, lastDay)]
    .sort((a, b) => a.date.localeCompare(b.date));
  const income = expectedIncome(database, today, lastDay);

  const path = buildPath({ start, today, days, everyday, bills, income });
  const lowest = lowestPoint(path);
  const cushion = Math.max(CUSHION_MINIMUM, CUSHION_DAYS_OF_SPENDING * everyday.typicalDay);

  // With no history, no bills and no income there is nothing to base a forecast on, so there is nothing to warn about
  // (an empty account would otherwise always look "tight").
  const hasNothingToGoOn = everyday.historyDays === 0 && bills.length === 0 && income.length === 0;

  return {
    start,
    today,
    days,
    path,
    lowest,
    endValue: path[path.length - 1].value,
    dailySpend: roundToCents(everyday.typicalDay),
    historyDays: everyday.historyDays,
    bills,
    income,
    warning: hasNothingToGoOn ? null : findWarning(path, cushion, today),
  };
}

/**
 * A notification-ready version of the forecast's warning, or null when there is nothing to warn about
 * (or the squeeze is still more than two weeks away). The id is the level plus the month the trouble starts,
 * so one stretch of trouble is sent once, even while its first day slides forward from one sync to the next
 * (a date in the id would change daily and send it again every time).
 *
 * Discreet text names no amounts and no dates, like the other notifications.
 */
export function forecastAlert(database, { today = referenceDate(database) } = {}) {
  const { warning } = forecastSpendable(database, { today });
  if (!warning) return null;
  if (daysBetween(today, warning.date) > ALERT_WITHIN_DAYS) return null;

  const isRunOut = warning.level === 'below-zero';
  return {
    id: `forecast:${warning.level}:${warning.date.slice(0, 7)}`,
    title: isRunOut ? 'Spendable money may run out' : 'Money may get tight',
    // The amount is left out when only the edge of the range dips: the middle line is comfortably higher.
    message: warning.date === today || warning.onlyIfSpendingRunsHigh
      ? warning.message
      : `${warning.message} Spendable would be about ${formatBalance(warning.value)}.`,
    discreetTitle: 'A heads-up about your money',
    discreetMessage: 'Open FinTrack to take a look.',
  };
}

/* -------------------------------------------------------------------------- */
/* Everyday spending                                                          */
/* -------------------------------------------------------------------------- */

/**
 * A typical day's spending, with the recurring charges left out, plus how much days usually stray from it.
 * Gives back { typicalDay, spread, historyDays }.
 *
 * Days before the very first transaction are not counted: they weren't quiet days, there just wasn't any
 * data yet. A day where refunds outweighed purchases counts as $0.
 */
function everydaySpending(database, today, recurringCharges) {
  const historyStart = firstTransactionDate(database);
  if (!historyStart) return { typicalDay: 0, spread: 0, historyDays: 0 };

  // Recurring charges are forecast on their own dates, so they must not also sit inside the daily average.
  const recurringIds = new Set(recurringCharges.flatMap((charge) => charge.transactionIds));

  const firstDay = historyStart > addDays(today, -HISTORY_DAYS) ? historyStart : addDays(today, -HISTORY_DAYS);
  const lastDay = addDays(today, -1); // today is still under way, so it is not history yet
  if (firstDay > lastDay) return { typicalDay: 0, spread: 0, historyDays: 0 };

  const totalsByDate = new Map();
  for (let date = firstDay; date <= lastDay; date = addDays(date, 1)) totalsByDate.set(date, 0);

  for (const transaction of database.transactions) {
    if (!totalsByDate.has(transaction.date) || recurringIds.has(transaction.id)) continue;
    totalsByDate.set(transaction.date, totalsByDate.get(transaction.date) + spendingIn(transaction));
  }

  const dailyTotals = [...totalsByDate.values()];
  const bigDayLimit = percentile(dailyTotals, BIG_DAY_PERCENTILE);
  const trimmedTotals = dailyTotals.map((total) => Math.min(Math.max(total, 0), bigDayLimit));

  return {
    typicalDay: average(trimmedTotals),
    spread: standardDeviation(trimmedTotals),
    historyDays: trimmedTotals.length,
  };
}

/* -------------------------------------------------------------------------- */
/* Bills: recurring charges                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Every recurring charge expected from tomorrow through `lastDay`, soonest first:
 * [{ date, merchant, amount }] with amount in positive dollars.
 *
 * A charge that is a few days late but not lapsed is still expected any day, so it is placed tomorrow:
 * the cautious guess for money going out.
 */
function expectedBills(recurringCharges, today, lastDay) {
  const dueSoon = upcomingCharges(recurringCharges, { today, days: daysBetween(today, lastDay) });

  const bills = [];
  for (const charge of dueSoon) {
    const amount = charge.priceChange ? charge.latestAmount : charge.typicalAmount; // what it costs now
    const dates = occurrencesInWindow(charge.nextDate, charge.cadence, today, lastDay, { moveLateOnesToTomorrow: true });
    for (const date of dates) bills.push({ date, merchant: charge.merchant, amount });
  }
  return bills.sort((a, b) => a.date.localeCompare(b.date));
}

/**
 * Rent as a bill when housing is set apart but findRecurring found no Housing charge: the newest Housing payment,
 * repeated monthly (see rent.js). When findRecurring did find it, it is already one of the bills above, so
 * nothing is added here. Always empty when housing counts as regular spending: then rent is in everyday spending.
 */
function guessedRentBills(database, recurringCharges, today, lastDay) {
  const bills = [];
  for (const payment of housingPayments(database, { today, recurring: recurringCharges }).filter((found) => found.isGuess)) {
    for (const date of housingPaymentDates(payment, today, lastDay)) bills.push({ date, merchant: payment.merchant, amount: payment.amount });
  }
  return bills;
}

/**
 * The dates a charge or deposit lands on inside the window (tomorrow through `lastDay`), starting from
 * its next expected date. Weekly and every-2-weeks repeat by days; monthly and yearly keep their day of the
 * month (a bill due on the 31st lands on the last day of a shorter month).
 *
 * `moveLateOnesToTomorrow`: when the first expected date has already passed (it is late), put it tomorrow
 * instead of dropping it. Later occurrences that have passed are dropped either way.
 *
 * `dueDay`: the day of the month a monthly or yearly one is really due, when that is later than the day of
 * `nextDate` (see nthOccurrence).
 */
function occurrencesInWindow(nextDate, cadence, today, lastDay, { moveLateOnesToTomorrow = false, dueDay } = {}) {
  const tomorrow = addDays(today, 1);
  const dates = [];

  for (let step = 0; step < 400; step++) { // the cap only guards against a cadence we don't know
    const date = nthOccurrence(nextDate, cadence, step, dueDay);
    if (date > lastDay) break;
    if (date >= tomorrow) { if (date !== dates[dates.length - 1]) dates.push(date); } // a late weekly one moved to tomorrow must not land twice
    else if (step === 0 && moveLateOnesToTomorrow) dates.push(tomorrow);
    if (cadence === 'yearly' && dates.length) break; // a yearly bill comes once in a 30-day window
  }
  return dates;
}

/**
 * The date of the `step`-th occurrence after `firstDate` (step 0 is `firstDate` itself).
 * `dueDay` (monthly and yearly only) is the day of the month to aim for; it defaults to `firstDate`'s own day.
 * It matters when `firstDate` was pushed back by a short month: a pay day on the 31st that landed on Feb 28
 * should come back to the 31st in March, not stay on the 28th.
 */
function nthOccurrence(firstDate, cadence, step, dueDay) {
  if (cadence === 'weekly') return addDays(firstDate, 7 * step);
  if (cadence === 'every 2 weeks') return addDays(firstDate, 14 * step);
  if (cadence === 'monthly') return addCalendarMonths(firstDate, step, dueDay);
  return addCalendarMonths(firstDate, 12 * step, dueDay); // yearly
}

/**
 * The same day of the month, `count` months later; a day the target month doesn't have moves back to
 * its last day. addCalendarMonths("2026-01-31", 1) → "2026-02-28".
 * `dueDay` replaces the day taken from `isoDate`: addCalendarMonths("2026-02-28", 1, 31) → "2026-03-31".
 */
function addCalendarMonths(isoDate, count, dueDay) {
  const [year, month, dateDay] = isoDate.split('-').map(Number);
  const day = dueDay || dateDay;
  const lastDayOfTargetMonth = new Date(year, month - 1 + count + 1, 0).getDate(); // day 0 = last day of the month before
  return toIsoDate(new Date(year, month - 1 + count, Math.min(day, lastDayOfTargetMonth)));
}

/* -------------------------------------------------------------------------- */
/* Income that arrives on a schedule                                          */
/* -------------------------------------------------------------------------- */

/**
 * Every deposit expected from tomorrow through `lastDay`, soonest first: [{ date, label, amount }].
 * Only deposits from a source that has paid at a steady rhythm and a steady amount count.
 */
function expectedIncome(database, today, lastDay) {
  const expected = [];
  for (const source of findIncomeSources(database, today)) {
    const dates = occurrencesInWindow(source.nextDate, source.cadence, today, lastDay, { dueDay: source.dueDay });
    for (const date of dates) expected.push({ date, label: source.label, amount: source.amount });
  }
  return expected.sort((a, b) => a.date.localeCompare(b.date));
}

/**
 * The money-in sources that keep to a schedule: [{ label, amount, cadence, nextDate, dueDay }].
 * The idea is recurring.js's, applied to deposits: the same source, a steady amount, steady gaps, and
 * still active (not overdue by more than half a cycle).
 */
function findIncomeSources(database, today) {
  const depositsBySource = new Map();
  for (const deposit of depositsUpTo(database, today)) {
    const key = merchantKey(deposit.merchant);
    if (!depositsBySource.has(key)) depositsBySource.set(key, []);
    depositsBySource.get(key).push(deposit); // oldest first, because depositsUpTo is
  }

  const sources = [];
  for (const deposits of depositsBySource.values()) {
    const source = incomeSourceFrom(deposits, today);
    if (source) sources.push(source);
  }
  return sources;
}

/** Every deposit of income or family money up to `today`, oldest first: [{ date, merchant, amount }]. */
function depositsUpTo(database, today) {
  const deposits = [];
  // database.transactions is newest first; walk it backwards so the list comes out oldest first.
  for (let index = database.transactions.length - 1; index >= 0; index--) {
    const transaction = database.transactions[index];
    if (transaction.date > today || transaction.status === 'reversed') continue;

    const moneyIn = sumBy(
      transaction.parts.filter((part) => (part.kind === 'income' || part.kind === 'family') && part.amount > 0),
      (part) => part.amount,
    );
    if (moneyIn >= SMALLEST_INCOME) deposits.push({ date: transaction.date, merchant: transaction.merchant, amount: moneyIn });
  }
  return deposits;
}

/** The income source one merchant's deposits (oldest first) add up to, or null when they are not a schedule. */
function incomeSourceFrom(deposits, today) {
  const dates = deposits.map((deposit) => deposit.date);

  for (const schedule of INCOME_SCHEDULES) {
    const runStart = startOfRunOnSchedule(dates, schedule);
    const runDates = dates.slice(runStart);
    if (runDates.length < schedule.fewestDeposits) continue;

    // Two deposits 26 days apart can still land in the same month (Oct 1 and Oct 27).
    if (schedule.cadence === 'monthly' && new Set(runDates.map((date) => date.slice(0, 7))).size < 2) continue;

    // The amount to expect is the middle of the latest few; all of them should be close to it.
    const latestAmounts = deposits.slice(-INCOME_AMOUNTS_CHECKED).map((deposit) => deposit.amount);
    const usualAmount = median(latestAmounts);
    const amountsAreSteady = latestAmounts.every((amount) => Math.abs(amount - usualAmount) <= usualAmount * INCOME_AMOUNT_TOLERANCE);
    if (!amountsAreSteady) continue;

    // A monthly deposit keeps its pay day: the latest day of the month seen in the run (a month-end paycheck
    // that landed on Feb 28 is still due on the 31st), like recurring.js does for bills.
    const dueDay = schedule.cadence === 'monthly' ? Math.max(...runDates.map((date) => Number(date.slice(8)))) : undefined;
    const nextDate = nthOccurrence(runDates[runDates.length - 1], schedule.cadence, 1, dueDay);
    const daysOverdue = daysBetween(nextDate, today);
    if (daysOverdue > schedule.cadenceDays / 2 + LAPSED_GRACE_DAYS) continue; // it stopped coming

    return {
      label: deposits[deposits.length - 1].merchant,
      amount: roundToCents(usualAmount),
      cadence: schedule.cadence,
      nextDate,
      dueDay,
    };
  }
  return null;
}

/**
 * Where the latest unbroken run of deposits starts (an index into `dates`, oldest first): walking back
 * from the newest, the run goes on while each gap fits the schedule.
 */
function startOfRunOnSchedule(dates, schedule) {
  let start = dates.length - 1;
  while (start > 0) {
    const gap = daysBetween(dates[start - 1], dates[start]);
    if (gap < schedule.shortestGap || gap > schedule.longestGap) break;
    start--;
  }
  return start;
}

/* -------------------------------------------------------------------------- */
/* The path, the lowest point and the warning                                 */
/* -------------------------------------------------------------------------- */

/** Walks spendable forward day by day: everyday spending out, bills out, income in, with the widening band. */
function buildPath({ start, today, days, everyday, bills, income }) {
  const eventsByDate = new Map();
  const addEvent = (date, label, amount) => {
    if (!eventsByDate.has(date)) eventsByDate.set(date, []);
    eventsByDate.get(date).push({ label, amount });
  };
  for (const bill of bills) addEvent(bill.date, bill.merchant, -bill.amount);
  for (const deposit of income) addEvent(deposit.date, deposit.label, deposit.amount);

  const path = [];
  let value = start;
  for (let daysAhead = 0; daysAhead <= days; daysAhead++) {
    const date = addDays(today, daysAhead);
    const events = eventsByDate.get(date) || [];

    if (daysAhead > 0) value += -everyday.typicalDay + sumBy(events, (event) => event.amount);
    const halfWidth = EIGHTY_PERCENT_SPREADS * everyday.spread * Math.sqrt(daysAhead);
    path.push({
      date,
      value: roundToCents(value),
      low: roundToCents(value - halfWidth),
      high: roundToCents(value + halfWidth),
      events,
    });
  }
  return path;
}

/** The day the middle line is lowest (the earliest such day), as { date, value }. */
function lowestPoint(path) {
  let lowest = path[0];
  for (const point of path) {
    if (point.value < lowest.value) lowest = point;
  }
  return { date: lowest.date, value: lowest.value };
}

/**
 * null when spendable stays comfortable, otherwise the first trouble spot:
 *   'below-zero': the middle line drops under $0, i.e. you'd have to carry a balance on the card.
 *   'tight': it stays above $0 but dips under the cushion, or the low end of the likely range goes under $0.
 *           `onlyIfSpendingRunsHigh` is true when it is just the range's low end: the middle line is above the cushion.
 */
function findWarning(path, cushion, today) {
  const belowZero = path.find((point) => point.value < 0);
  if (belowZero) return warningAt('below-zero', belowZero, today);

  const tight = path.find((point) => point.value < cushion || point.low < 0);
  if (tight) return warningAt('tight', tight, today, { onlyIfSpendingRunsHigh: tight.value >= cushion });

  return null;
}

function warningAt(level, point, today, { onlyIfSpendingRunsHigh = false } = {}) {
  return {
    level,
    date: point.date,
    value: point.value,
    message: warningMessage(level, point.date, today, onlyIfSpendingRunsHigh),
    onlyIfSpendingRunsHigh,
  };
}

/**
 * Plain words: "At your usual pace, money gets tight around Nov 28."
 * When only the likely range dips, that is a "what if", not what the usual pace gives.
 */
function warningMessage(level, date, today, onlyIfSpendingRunsHigh) {
  if (date === today) {
    return level === 'below-zero' ? 'Spendable is already below zero.' : 'Spendable is already running low.';
  }
  const around = `around ${formatShortDate(date)}`;
  if (onlyIfSpendingRunsHigh) return `If spending runs higher than usual, money could get tight ${around}.`;
  return level === 'below-zero'
    ? `At your usual pace, you run out of spendable money ${around}.`
    : `At your usual pace, money gets tight ${around}.`;
}

/* -------------------------------------------------------------------------- */
/* Statistics, kept small (the same ones projection.js uses)                  */
/* -------------------------------------------------------------------------- */

function average(values) {
  return values.length ? sumBy(values) / values.length : 0;
}

/** How far values usually sit from their average: the square root of the average squared distance. */
function standardDeviation(values) {
  if (!values.length) return 0;
  const mean = average(values);
  return Math.sqrt(average(values.map((value) => (value - mean) ** 2)));
}

/**
 * The value that `fraction` of the values sit at or below. percentile([10, 20, 30, 40, 50], 0.5) → 30.
 * Between two values it takes the point that far between them: percentile([10, 20], 0.95) → 19.5.
 */
function percentile(values, fraction) {
  const sorted = values.slice().sort((a, b) => a - b);
  const position = (sorted.length - 1) * fraction;
  const below = Math.floor(position);
  const above = Math.ceil(position);
  return sorted[below] + (sorted[above] - sorted[below]) * (position - below);
}
