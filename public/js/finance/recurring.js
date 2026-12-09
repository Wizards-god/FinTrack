// Recurring charges: subscriptions, bills and anything else that comes back on a schedule.
// A merchant counts when its charges arrive at a steady rhythm (every week, two weeks, month or year)
// and cost about the same each time. Places you just visit often, like a coffee shop, don't keep a
// steady rhythm, so they stay out.

import { addDays, daysBetween, toIsoDate, todayIsoDate } from '../core/format.js';
import { groupBy, median, roundToCents } from '../core/math.js';
import { firstTransactionDate, merchantKey, purchasesUpTo, referenceDate } from './spending.js';

/*
 * The schedules we look for. A merchant is on one when the gaps between its latest charges all fall
 * inside that schedule's range of days. Bills wobble a little (a month is 28 to 31 days, a charge can
 * post a day or two late), so each range has some slack, but not enough for "about once a week" to pass
 * as weekly. Only the latest unbroken run of charges has to fit (see latestRunOnASchedule): a bill that
 * skipped a month, or was cancelled and started again, is judged on how it has been charged since.
 *
 * fewestCharges is how many charges it takes to believe the pattern. Two charges a week apart happen by
 * chance all the time (two Saturday grocery runs), so weekly and every-2-weeks need three. Two charges of
 * about the same amount, at the same merchant, about a month apart, already look like a bill.
 *
 * cadenceDays is one cycle in round numbers. chargesPerYear turns one charge into a yearly cost.
 */
const SCHEDULES = [
  { cadence: 'weekly', cadenceDays: 7, shortestGap: 6, longestGap: 8, fewestCharges: 3, chargesPerYear: 52 },
  { cadence: 'every 2 weeks', cadenceDays: 14, shortestGap: 12, longestGap: 16, fewestCharges: 3, chargesPerYear: 26 },
  { cadence: 'monthly', cadenceDays: 30, shortestGap: 26, longestGap: 35, fewestCharges: 2, chargesPerYear: 12 },
  { cadence: 'yearly', cadenceDays: 365, shortestGap: 350, longestGap: 380, fewestCharges: 2, chargesPerYear: 1 },
];

// A bill that was cancelled and later started again needs one more charge than a brand-new bill
// before we believe it: its earlier charges didn't keep to the schedule, so give it a little more proof.
const FEWEST_CHARGES_AFTER_A_RESTART = 3;

// A charge of exactly the same amount as the charge just before it, at most 3 days later, is a double
// charge or a retry for the same cycle, not a new one, so it's left out when looking for the rhythm.
// (finance/anomalies.js reports it as a possible duplicate.)
const DOUBLE_CHARGE_WITHIN_DAYS = 3;

// Prices change over the years: most subscriptions go up every year or two. So the amounts are judged on
// the last year of charges only, and never on fewer than the last 3 (a yearly bill has one a year).
// The dates still use the whole run.
const PRICE_HISTORY_DAYS = 365;
const PRICE_HISTORY_FEWEST_CHARGES = 3;

// Every charge must be within 25% of the usual amount. Tax, currency conversion and usage-based bills
// move a little; a merchant whose charges swing more than that is a shop, not a bill.
const AMOUNT_TOLERANCE = 0.25;

// The charges at the latest price may break that rule, because that's exactly how a price change shows
// up. But only up to double (or half) the old price: a bigger jump looks like a one-off purchase.
const LARGEST_PRICE_CHANGE = 2;

// With only two charges there's little to go on. Two purchases about a month apart at the same place
// happen by chance all the time (a vending machine, the bookstore); two of exactly the same amount
// rarely do. So a pair has to match to within 2%.
const PAIR_AMOUNT_TOLERANCE = 0.02;

// A price change is only worth mentioning when it's more than 5% and more than 50¢.
const PRICE_CHANGE_MIN_PERCENT = 5;
const PRICE_CHANGE_MIN_DOLLARS = 0.5;

// The price before a change counts as known when at least this many charges in a row cost about the same.
const PRICE_RUN_FEWEST_CHARGES = 2;

// A recurring charge is "new" when its first charge was within the last 45 days.
const NEW_WITHIN_DAYS = 45;

// A charge that hasn't come is "lapsed" (probably cancelled) once it's overdue by more than half a cycle,
// plus 3 days of grace for slow posting. For a monthly bill that's 18 days late. Until then it's only
// "overdue": late, but still expected any day.
const LAPSED_GRACE_DAYS = 3;

/*
 * A trial: a first charge of at most $2.00 (a 99 cent trial, a $1 test charge) followed 3 to 35 days
 * later by a charge of at least $4 that is also at least 4 times the first. That jump is more than
 * double, so left in, it would hide the subscription (see LARGEST_PRICE_CHANGE): the first charge is
 * left out before looking for a rhythm.
 */
const TRIAL_MOST = 2.0;
const TRIAL_SECOND_CHARGE_FEWEST_DAYS = 3;
const TRIAL_SECOND_CHARGE_MOST_DAYS = 35;
const TRIAL_SECOND_CHARGE_LEAST_DOLLARS = 4;
const TRIAL_SECOND_CHARGE_LEAST_TIMES_FIRST = 4;
// A coffee shop can also show a $1.50 then a $5 purchase. A real subscription does not charge again
// within days, so if a third charge exists it must come at least this many days after the second.
const TRIAL_THIRD_CHARGE_FEWEST_DAYS = 26;

// Places where a small charge followed by a bigger one is just shopping, not a trial ("Cafe Luna: $1.50
// then $6.00"). Trials only happen with services, so a second charge in one of these groups is never one.
const GROUPS_THAT_NEVER_HAVE_TRIALS = ['Food', 'Shopping', 'Getting Around', 'Education'];

/**
 * Every recurring charge, biggest monthly cost first. Each one:
 *   { key, merchant, category, group,
 *     cadence ('weekly', 'every 2 weeks', 'monthly' or 'yearly'), cadenceDays (7, 14, 30 or 365),
 *     typicalAmount, latestAmount, monthlyCost, yearlyCost,
 *     count, firstDate, lastDate, nextDate, priceChange, isNew, isOverdue, isLapsed, transactionIds }
 *
 * Amounts are positive dollars. typicalAmount is the usual charge: the median of the last year's charges
 * (see PRICE_HISTORY_DAYS). monthlyCost and yearlyCost use the new price when it changed. priceChange is
 * null or { from, to, percent, date }, e.g. { from: 12.99, to: 14.99, percent: 15, date: '2026-10-05' }.
 * count, firstDate and transactionIds (newest first) cover the latest unbroken run of charges.
 * isOverdue: the next charge is late but still expected. isLapsed: so late it was probably cancelled.
 */
export function findRecurring(database, { today = referenceDate(database) } = {}) {
  const historyStart = firstTransactionDate(database) ?? today;
  const recurring = [];

  // Each merchant's purchases, oldest first (groupBy keeps the order they come in). Housing set apart from
  // spending is included: rent is the most regular bill there is, and the forecast must still see it.
  const purchasesByMerchant = groupBy(purchasesUpTo(database, today, { includeHousing: true }), (purchase) => merchantKey(purchase.transaction.merchant));
  for (const charges of purchasesByMerchant.values()) {
    const item = recurringChargeFrom(database, charges, today, historyStart);
    if (item) recurring.push(item);
  }

  return recurring.sort((a, b) => b.monthlyCost - a.monthlyCost);
}

/**
 * The recurring charges due in the next `days` days (today included), soonest first.
 * Pass the same `today` you gave findRecurring. Each item is a copy of the one from findRecurring,
 * plus `daysUntil` (0 = due today). A charge that's a few days late but hasn't lapsed is still
 * expected any day, so it's included with a negative daysUntil (-2 = was due 2 days ago).
 * Lapsed charges (probably cancelled) are left out.
 */
export function upcomingCharges(recurringList, { today = todayIsoDate(), days = 7 } = {}) {
  const lastDay = addDays(today, days);
  return recurringList
    .filter((item) => !item.isLapsed && item.nextDate <= lastDay)
    .map((item) => ({ ...item, daysUntil: daysBetween(today, item.nextDate) }))
    .sort((a, b) => a.nextDate.localeCompare(b.nextDate));
}

/* -------------------------------------------------------------------------- */
/* Finding the pattern                                                        */
/* -------------------------------------------------------------------------- */

/** The recurring charge one merchant's purchases (oldest first) add up to, or null when they don't form one. */
function recurringChargeFrom(database, allCharges, today, historyStart) {
  // A trial's small first charge would break the rhythm, so it is left out first (see introChargeIn).
  const withoutIntro = introChargeIn(allCharges, database) ? allCharges.slice(1) : allCharges;
  const withoutDoubles = withoutDoubleCharges(withoutIntro);
  if (withoutDoubles.length < 2) return null;

  // Only the latest unbroken run counts. What came before a skipped month or a restart is history.
  const run = latestRunOnASchedule(withoutDoubles.map((charge) => charge.transaction.date));
  if (!run) return null;
  const { schedule } = run;
  const charges = withoutDoubles.slice(run.start);
  const dates = charges.map((charge) => charge.transaction.date);

  // Old prices don't say what this costs now (see PRICE_HISTORY_DAYS).
  const pricedCharges = recentCharges(charges, today);
  const amounts = pricedCharges.map((charge) => charge.amount);
  if (!amountsAreSteady(amounts)) return null;

  const latest = charges[charges.length - 1];
  const typicalAmount = roundToCents(median(amounts));
  const latestAmount = roundToCents(latest.amount);
  const priceChange = priceChangeIn(pricedCharges, typicalAmount);

  // What it costs from now on: the new price if it just changed, otherwise the usual one.
  const currentPrice = priceChange ? latestAmount : typicalAmount;
  const yearlyCost = roundToCents(currentPrice * schedule.chargesPerYear);

  const firstDate = dates[0];
  const lastDate = dates[dates.length - 1];
  const nextDate = nextChargeDate(dates, schedule);
  const daysOverdue = daysBetween(nextDate, today); // negative while the next charge is still ahead
  const lapsesAfterDays = schedule.cadenceDays / 2 + LAPSED_GRACE_DAYS;

  return {
    key: merchantKey(latest.transaction.merchant),
    merchant: latest.transaction.merchant,
    category: latest.transaction.category,
    group: database.categories.get(latest.transaction.category)?.group || 'Other',
    cadence: schedule.cadence,
    cadenceDays: schedule.cadenceDays,
    typicalAmount,
    latestAmount,
    monthlyCost: roundToCents(yearlyCost / 12),
    yearlyCost,
    count: charges.length,
    firstDate,
    lastDate,
    nextDate,
    priceChange,
    isNew: startedRecently(firstDate, today, historyStart, schedule),
    isOverdue: daysOverdue > 0 && daysOverdue <= lapsesAfterDays,
    isLapsed: daysOverdue > lapsesAfterDays,
    transactionIds: charges.map((charge) => charge.transaction.id).reverse(),
  };
}

/**
 * The leading trial charge of a merchant's purchases (oldest first, as purchasesUpTo gives them), or null
 * when they don't start with one. "FitTrack Plus": $0.99 on Sep 28, then $11.99 on Oct 12 → the $0.99 charge.
 * This is the one place that decides what a trial is, so the recurring list and the Subscription watch
 * alerts always agree. The database gives the second charge's category group (see
 * GROUPS_THAT_NEVER_HAVE_TRIALS).
 */
export function introChargeIn(charges, database) {
  const [first, second, third] = charges;
  if (!first || !second) return null;

  const daysBetweenFirstAndSecond = daysBetween(first.transaction.date, second.transaction.date);
  const looksLikeATrial = first.amount <= TRIAL_MOST
    && daysBetweenFirstAndSecond >= TRIAL_SECOND_CHARGE_FEWEST_DAYS
    && daysBetweenFirstAndSecond <= TRIAL_SECOND_CHARGE_MOST_DAYS
    && second.amount >= TRIAL_SECOND_CHARGE_LEAST_DOLLARS
    && second.amount >= first.amount * TRIAL_SECOND_CHARGE_LEAST_TIMES_FIRST;
  if (!looksLikeATrial) return null;

  // A third purchase days after the second means a shop you visit, not a subscription that renews.
  const thirdIsTooSoon = third && daysBetween(second.transaction.date, third.transaction.date) < TRIAL_THIRD_CHARGE_FEWEST_DAYS;
  if (thirdIsTooSoon) return null;

  const group = database.categories.get(second.transaction.category)?.group || 'Other';
  if (GROUPS_THAT_NEVER_HAVE_TRIALS.includes(group)) return null;

  return first;
}

/**
 * True when a recurring item is overdue enough to count as stopped, judged on `knownDay` (the last day
 * the data is complete) instead of today. Same rule as item.isLapsed: more than half a cycle late plus
 * the grace days. Savings use this so missing recent data is never mistaken for a cancellation.
 */
export function isLapsedAsOf(item, knownDay) {
  return daysBetween(item.nextDate, knownDay) > item.cadenceDays / 2 + LAPSED_GRACE_DAYS;
}

/**
 * The charges (oldest first) without double charges: each charge of the same amount as the charge just
 * before it, within DOUBLE_CHARGE_WITHIN_DAYS, is left out. Each charge is compared with the one just
 * before it in the original list, not the last one kept; otherwise a $6 purchase made every 3 days
 * would thin out into a "weekly" bill.
 */
function withoutDoubleCharges(charges) {
  return charges.filter((charge, index) => {
    const previous = charges[index - 1];
    if (!previous) return true;

    const sameAmount = Math.round(previous.amount * 100) === Math.round(charge.amount * 100);
    const soonAfter = daysBetween(previous.transaction.date, charge.transaction.date) <= DOUBLE_CHARGE_WITHIN_DAYS;
    return !(sameAmount && soonAfter);
  });
}

/**
 * The schedule the latest charges keep to, and where that run starts: { schedule, start } (an index
 * into `dates`, which are oldest first), or null when no schedule fits.
 *
 * Walking back from the newest charge, the run goes on while each gap fits the schedule. A gap that's
 * too long (a skipped month, a pause before a restart) ends the run: it starts after that gap. A gap
 * that's too short means purchases at no steady rhythm, like a shop you visit now and then, so that
 * schedule doesn't fit at all.
 */
function latestRunOnASchedule(dates) {
  const gapBefore = (index) => daysBetween(dates[index - 1], dates[index]);

  for (const schedule of SCHEDULES) {
    let start = dates.length - 1;
    while (start > 0 && gapFits(gapBefore(start), schedule)) start--;

    const brokenByAShortGap = start > 0 && gapBefore(start) < schedule.shortestGap;
    if (brokenByAShortGap) continue;

    const runDates = dates.slice(start);
    const isRestart = start > 0;
    const fewestCharges = isRestart ? Math.max(schedule.fewestCharges, FEWEST_CHARGES_AFTER_A_RESTART) : schedule.fewestCharges;
    if (runDates.length < fewestCharges) continue;

    // Two charges 26 days apart can still fall in the same month (Oct 1 and Oct 27).
    // A monthly bill has to show up in at least two different months.
    const differentMonths = new Set(runDates.map((date) => date.slice(0, 7))).size;
    if (schedule.cadence === 'monthly' && differentMonths < 2) continue;

    return { schedule, start };
  }

  return null;
}

/** True when a gap of `gap` days fits the schedule's range. */
function gapFits(gap, schedule) {
  return gap >= schedule.shortestGap && gap <= schedule.longestGap;
}

/** The charges that say what this costs now: the last year of them, and at least the last 3. Oldest first. */
function recentCharges(charges, today) {
  const yearAgo = addDays(today, -PRICE_HISTORY_DAYS);
  const inLastYear = charges.filter((charge) => charge.transaction.date > yearAgo).length;
  return charges.slice(-Math.max(inLastYear, PRICE_HISTORY_FEWEST_CHARGES));
}

/**
 * True when the amounts (oldest first) look like one bill rather than a run of different purchases.
 *
 * A pair must match to within 2% (see PAIR_AMOUNT_TOLERANCE). With three or more charges, the ones at
 * the latest price are set aside first: after a price change, every charge since then costs the new
 * price, and that shouldn't make the bill look unsteady. Then:
 *   - every charge before them must be within 25% of their median (the old price), and
 *   - the latest price must be too, or be a believable price change: no more than double or half.
 */
function amountsAreSteady(amounts) {
  if (amounts.length === 2) {
    const [first, second] = amounts;
    return Math.abs(second - first) <= first * PAIR_AMOUNT_TOLERANCE;
  }

  const latestPriceStart = firstIndexAtLatestPrice(amounts);
  const beforeLatestPrice = amounts.slice(0, latestPriceStart);
  if (!beforeLatestPrice.length) return true; // every charge cost about the same

  const oldPrice = median(beforeLatestPrice);
  if (!beforeLatestPrice.every((amount) => isCloseTo(amount, oldPrice))) return false;

  const latestPrice = amounts[amounts.length - 1];
  if (isCloseTo(latestPrice, oldPrice)) return true;

  const ratio = latestPrice / oldPrice;
  return ratio <= LARGEST_PRICE_CHANGE && ratio >= 1 / LARGEST_PRICE_CHANGE;
}

/** Within 25% of the usual amount, either way. */
function isCloseTo(amount, usualAmount) {
  return Math.abs(amount - usualAmount) <= usualAmount * AMOUNT_TOLERANCE;
}

/**
 * Where the latest price started: the index of the first of the trailing charges that all cost about
 * the same as the latest one. [12.99, 12.99, 14.99, 14.99] → 2, and [6, 6, 6] → 0.
 */
function firstIndexAtLatestPrice(amounts) {
  const latestAmount = amounts[amounts.length - 1];
  let index = amounts.length - 1;
  while (index > 0 && !isNoticeablyDifferent(amounts[index - 1], latestAmount)) index--;
  return index;
}

/**
 * { from, to, percent, date } when the latest charge differs noticeably from the usual one, else null.
 * `from` is the old price and `date` is when the new price first appeared: if the last few charges were
 * all at the new price, that's the first of them, not just the latest. Once most charges are at the new
 * price, it becomes the usual one and the price change stops being news.
 */
function priceChangeIn(charges, typicalAmount) {
  const amounts = charges.map((charge) => charge.amount);
  const latestAmount = amounts[amounts.length - 1];
  if (!isNoticeablyDifferent(latestAmount, typicalAmount)) return null;

  const latestPriceStart = firstIndexAtLatestPrice(amounts);
  const oldCharges = amounts.slice(0, latestPriceStart);
  if (!oldCharges.length) return null;

  // The old price is what the run of charges just before the latest price cost, when at least 2 of
  // them match: a second price rise ($12.99, $14.99, $16.99) compares with $14.99, not with $12.99.
  // Otherwise the bill must have cost the same every time to have a "price" that can change. One whose
  // amount moves every time (electricity, a phone bill with extras) just came to a different total.
  const runBefore = runEndingAt(amounts, latestPriceStart - 1);
  let oldPrice;
  if (runBefore.length >= PRICE_RUN_FEWEST_CHARGES) {
    oldPrice = median(runBefore);
  } else {
    oldPrice = median(oldCharges);
    const hadAFixedPrice = oldCharges.every((amount) => !isNoticeablyDifferent(amount, oldPrice));
    if (!hadAFixedPrice) return null;
  }

  return {
    from: roundToCents(oldPrice),
    to: roundToCents(latestAmount),
    percent: Math.round(((latestAmount - oldPrice) / oldPrice) * 100), // negative when it got cheaper
    date: charges[latestPriceStart].transaction.date,
  };
}

/** The amounts ending at `lastIndex` that all cost about the same as it, oldest first. [12.99, 14.99, 14.99] at 2 → [14.99, 14.99]. */
function runEndingAt(amounts, lastIndex) {
  let start = lastIndex;
  while (start > 0 && !isNoticeablyDifferent(amounts[start - 1], amounts[lastIndex])) start--;
  return amounts.slice(start, lastIndex + 1);
}

/** More than 5% and more than 50¢ apart: big enough to call a price change rather than rounding or tax. */
function isNoticeablyDifferent(amount, comparedWith) {
  const difference = Math.abs(amount - comparedWith);
  return difference > PRICE_CHANGE_MIN_DOLLARS && difference > comparedWith * (PRICE_CHANGE_MIN_PERCENT / 100);
}

/**
 * When the next charge should come (dates are the run's, oldest first): a week or two after the last,
 * or on the bill's usual day of the month next month or next year.
 */
function nextChargeDate(dates, schedule) {
  const lastDate = dates[dates.length - 1];
  if (schedule.cadence === 'monthly') return addCalendarMonths(lastDate, 1, dueDayOfMonth(dates));
  if (schedule.cadence === 'yearly') return addCalendarMonths(lastDate, 12, dueDayOfMonth(dates));
  return addDays(lastDate, schedule.cadenceDays);
}

/**
 * The day of the month a monthly or yearly bill comes on (dates oldest first). Usually that's the day of
 * the last charge. But a bill due on the 29th, 30th or 31st lands on the last day of a shorter month
 * instead (Jan 31, then Feb 28). So while the charges fall on month ends, keep looking back: the first
 * charge that isn't on a month end wasn't moved, and the largest day seen is the real one.
 * [Jan 31, Feb 28] → 31, [Dec 30, Jan 30, Feb 28] → 30, [Jan 28, Feb 28] → 28.
 */
function dueDayOfMonth(dates) {
  let dueDay = 0;
  for (let index = dates.length - 1; index >= 0; index--) {
    dueDay = Math.max(dueDay, Number(dates[index].slice(8, 10)));
    if (!isLastDayOfItsMonth(dates[index])) break; // this charge's day wasn't moved back, so stop here
  }
  return dueDay;
}

/**
 * "New" means the first charge was within the last 45 days. But only when the history reaches back at
 * least one full cycle before that charge; otherwise the charge may be older than the data and we just
 * can't see its earlier payments.
 */
function startedRecently(firstDate, today, historyStart, schedule) {
  const firstChargeIsRecent = daysBetween(firstDate, today) <= NEW_WITHIN_DAYS;
  const historyCoversTheCycleBefore = daysBetween(historyStart, firstDate) >= schedule.cadenceDays;
  return firstChargeIsRecent && historyCoversTheCycleBefore;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** True for the last day of a month: "2026-02-28" → true, "2026-01-30" → false. */
function isLastDayOfItsMonth(isoDate) {
  return addDays(isoDate, 1).endsWith('-01');
}

/**
 * `day` of the month, `count` months later (the same day as `isoDate` unless given). Exported for rent.js:
 * addCalendarMonths("2026-10-05", 1) → "2026-11-05", addCalendarMonths("2026-02-28", 1, 31) → "2026-03-31".
 * A day the target month doesn't have moves back to its last day: Jan 31 + 1 month → Feb 28.
 */
export function addCalendarMonths(isoDate, count, day = Number(isoDate.slice(8, 10))) {
  const [year, month] = isoDate.split('-').map(Number);
  const lastDayOfTargetMonth = new Date(year, month - 1 + count + 1, 0).getDate(); // day 0 = last day of the month before
  return toIsoDate(new Date(year, month - 1 + count, Math.min(day, lastDayOfTargetMonth)));
}
