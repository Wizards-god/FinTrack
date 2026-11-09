// No-spend streaks: how many days in a row went by without a purchase.
//
// The hard part is being honest about what the app can know. Card purchases only arrive through the
// screenshots you upload, and the nightly sync only knows days that have finished. So a quiet recent
// day may just be a day nobody has told the app about yet. Every day from the first transaction up to
// today therefore gets one of four statuses:
//
//   'spent'      at least one purchase on record. This always wins, even in a stretch that is otherwise unknown.
//   'no-spend'   a finished, known day with no purchase at all
//   'bills-only' a finished, known day whose only purchases are regular charges that bill by themselves
//                (rent, a subscription). It counts toward a streak, but the calendar draws it differently.
//   'unknown'    a day with no purchase on record where the app can't tell: it hasn't finished or been
//                synced, it falls in a gap in the card screenshots, or it comes before the card was itemized.
//
// A streak is a run of consecutive no-spend or bills-only days. A spent day or an unknown day ends a run.
// Refunds, transfers, card payments, tuition, investing, money in and cancelled items are not purchases,
// so none of them break a streak.
//
// Two ways to look: across all spending (bills that charge by themselves are forgiven), or inside one
// category such as Dining Out (any purchase in that category breaks the streak, recurring or not).

import { addDays, addMonths, daysInMonth } from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { isSpendingKind } from './kinds.js';
import { dailySpending } from './patterns.js';
import { findRecurring } from './recurring.js';
import { firstTransactionDate, merchantKey, referenceDate, spendingIn } from './spending.js';

// The categories that are not a choice: you can't skip your rent or your bank's fees for a day, so a
// streak "without Housing" would say nothing. They get no row in categoryStreaks.
const CATEGORIES_THAT_ARE_NOT_A_CHOICE = new Set(['Housing', 'Bills & Subscriptions', 'Fees & Taxes']);

// A category needs at least this many purchases ever before it gets a streak of its own.
// With fewer, "streak" would only describe a place you almost never go.
const FEWEST_PURCHASES_FOR_A_CATEGORY = 3;

// A charge counts as one of a bill's own when it is between half and double the bill's usual amount.
// This is how a bill that charged for years is still forgiven after one skipped month ends its "latest run".
const BILL_LOWEST_SHARE = 0.5;
const BILL_HIGHEST_SHARE = 2;

/** The statuses a day can have. */
const SPENT = 'spent';
const NO_SPEND = 'no-spend';
const BILLS_ONLY = 'bills-only';
const UNKNOWN = 'unknown';

/** True for the two statuses that count toward a streak. */
export function isStreakDay(status) {
  return status === NO_SPEND || status === BILLS_ONLY;
}

/* -------------------------------------------------------------------------- */
/* What the app knows                                                         */
/* -------------------------------------------------------------------------- */

/**
 * The last day the app can be sure about, as "YYYY-MM-DD". It is the same day streakHistory calls
 * knownThrough, so other screens can say how far the numbers reach without repeating the rules below.
 *
 * lastCompleteDay(database, '2026-10-16') → '2026-10-15'
 */
export function lastCompleteDay(database, today) {
  return knownThroughFor(database, today).day;
}

/**
 * The last day the app can be sure about, and what limits it: { day, limitedBy }.
 * It is the earlier of two days:
 *   (a) the day before the last sync (the sync only knows days that have finished), and
 *   (b) when there is a card, the later of the day before the newest card snapshot and the newest
 *       transaction on the card (the card's screenshots stop there).
 * Today is never later than this, so today only counts once it is over.
 *
 * knownThroughFor(database, '2026-10-16') → { day: '2026-10-15', limitedBy: 'card' }
 */
function knownThroughFor(database, today) {
  const dayBeforeToday = addDays(today, -1);

  // (a) The sync. The date is the first 10 characters of the timestamp ("2026-10-16T02:55:00-05:00").
  const syncDate = database.lastSyncAt ? String(database.lastSyncAt).slice(0, 10) : '';
  let syncLimit = syncDate ? addDays(syncDate, -1) : dayBeforeToday;
  if (syncLimit > dayBeforeToday) syncLimit = dayBeforeToday;

  // (b) The card's screenshots.
  const cardLimit = cardScreenshotLimit(database);

  if (cardLimit !== null && cardLimit <= syncLimit) return { day: cardLimit, limitedBy: 'card' };
  return { day: syncLimit, limitedBy: 'sync' };
}

/** The last day the card's screenshots reach, or null when there is no card (or nothing on it yet). */
function cardScreenshotLimit(database) {
  const card = database.card;
  if (!card) return null;

  const candidates = [];

  // A snapshot of the balance taken on a day says nothing about that day's purchases yet, so the day before.
  const snapshotDates = card.snapshots.map((snapshot) => String(snapshot.takenAt || '').slice(0, 10)).filter(Boolean);
  if (snapshotDates.length) candidates.push(addDays(snapshotDates.sort().pop(), -1));

  // The newest purchase or payment shown on the card itself.
  let newestCardTransaction = '';
  for (const transaction of database.transactions) {
    if (transaction.accountId === card.accountId && transaction.date > newestCardTransaction) newestCardTransaction = transaction.date;
  }
  if (newestCardTransaction) candidates.push(newestCardTransaction);

  return candidates.length ? candidates.sort().pop() : null;
}

/** True when the card's screenshots are known to miss this day (a listed gap, or before itemizing began). */
function isInCardGap(database, date) {
  const card = database.card;
  if (!card) return false;
  if (card.itemizedSince && date < card.itemizedSince) return true;
  return card.gaps.some((gap) => date >= gap.from && date <= gap.to);
}

/* -------------------------------------------------------------------------- */
/* Day by day                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * Everything the day-by-day pass needs, worked out once so categoryStreaks can reuse it
 * for every category instead of repeating the slow parts.
 */
function prepare(database, today) {
  // Each recurring merchant with the range of amounts that counts as its bill. Every charge in that range
  // counts, not only the latest unbroken run findRecurring reports, so older months stay forgiven too.
  const billAmounts = new Map(); // merchant key → { lowest, highest }
  for (const item of findRecurring(database, { today })) {
    billAmounts.set(item.key, { lowest: item.typicalAmount * BILL_LOWEST_SHARE, highest: item.typicalAmount * BILL_HIGHEST_SHARE });
  }
  return { database, today, billAmounts, known: knownThroughFor(database, today) };
}

/** True when this purchase (a positive amount) is a regular charge that bills by itself. */
function isBillCharge(billAmounts, transaction, amount) {
  const range = billAmounts.get(merchantKey(transaction.merchant));
  return Boolean(range) && amount >= range.lowest && amount <= range.highest;
}

/**
 * What happened on each day, before deciding the status:
 * Map of date → { total, count, billCount, otherCount }
 *   total      net spending that day (a refund takes off)
 *   count      purchases that count (these make the day 'spent')
 *   billCount  how many of those are regular charges that bill by themselves (all-spending mode only)
 */
function tallyDays(context, category, firstDay) {
  const { database, today, billAmounts } = context;
  const tallies = new Map();
  const tallyFor = (date) => {
    if (!tallies.has(date)) tallies.set(date, { total: 0, count: 0, billCount: 0 });
    return tallies.get(date);
  };

  for (const transaction of database.transactions) {
    if (transaction.date > today || transaction.date < firstDay) continue;
    if (transaction.status === 'reversed') continue;

    if (!category) {
      const spent = spendingIn(transaction);
      if (spent > 0) {
        const tally = tallyFor(transaction.date);
        tally.count++;
        if (isBillCharge(billAmounts, transaction, spent)) tally.billCount++;
      }
      continue;
    }

    // Category mode: look at each part, because a split can hold several categories.
    for (const part of transaction.parts) {
      if (part.category !== category || !isSpendingKind(part.kind)) continue;
      const tally = tallyFor(transaction.date);
      tally.total += -part.amount; // a charge is negative on its account, so flip it
      if (part.amount < 0) tally.count++;
    }
  }
  return tallies;
}

/** The status of one day. See the top of this file for what each one means. */
function statusOf(context, date, tally, category) {
  const hasPurchase = Boolean(tally && tally.count > 0);
  const isKnown = date <= context.known.day && !isInCardGap(context.database, date);

  if (hasPurchase) {
    const onlyBills = !category && tally.billCount === tally.count;
    return onlyBills && isKnown ? BILLS_ONLY : SPENT;
  }
  return isKnown ? NO_SPEND : UNKNOWN;
}

/**
 * The full day-by-day history and the streaks in it. See the top of this file for the statuses.
 *
 *   streakHistory(database, { today: '2026-10-16' })
 *   → { days: [{ date: '2026-07-20', status: 'spent', total: 12.5, count: 1 }, …oldest first, up to today],
 *       current: { length: 3, from: '2026-10-13', to: '2026-10-15' },
 *       best:    { length: 7, from: '2026-08-02', to: '2026-08-08' },
 *       knownThrough: '2026-10-15', limitedBy: 'card' or 'sync',
 *       monthCountedThrough: '2026-10-15' (or null), noSpendThisMonth: 4, noSpendLastMonthSamePoint: 6 (or null),
 *       lastSpentDate: '2026-10-12' }
 *
 * The two month counts only cover days the app knows about: this month is counted through the earlier of
 * today and knownThrough (monthCountedThrough), and last month is cut at the same day number. When
 * knownThrough is still in an earlier month, nothing of this month is known: monthCountedThrough is
 * null, noSpendThisMonth is 0 and noSpendLastMonthSamePoint is null.
 *
 * `category` limits it to one category: only that category's purchases break a streak.
 * With no transactions it returns an empty result (days: [], lengths 0).
 */
export function streakHistory(database, { today = referenceDate(database), category = '' } = {}) {
  return historyFor(prepare(database, today), category);
}

function historyFor(context, category) {
  const { database, today } = context;
  const firstDay = firstTransactionDate(database);
  const emptyRun = { length: 0, from: null, to: null };

  if (!firstDay || firstDay > today) {
    return {
      days: [], current: emptyRun, best: emptyRun, knownThrough: context.known.day, limitedBy: context.known.limitedBy,
      monthCountedThrough: null, noSpendThisMonth: 0, noSpendLastMonthSamePoint: null, lastSpentDate: null,
    };
  }

  const tallies = tallyDays(context, category, firstDay);

  // All-spending mode shows what each day added to spending, refunds included, like the other calendars do.
  const dailyTotals = category ? null : new Map(dailySpending(database, { from: firstDay, to: today }).map((day) => [day.date, day.total]));

  const days = [];
  for (let date = firstDay; date <= today; date = addDays(date, 1)) {
    const tally = tallies.get(date);
    days.push({
      date,
      status: statusOf(context, date, tally, category),
      total: roundToCents(dailyTotals ? (dailyTotals.get(date) ?? 0) : (tally?.total ?? 0)),
      count: tally?.count ?? 0,
    });
  }

  const runs = findRuns(days);
  const monthCountedThrough = context.known.day < today ? context.known.day : today;
  const isMonthKnown = monthCountedThrough.slice(0, 7) === today.slice(0, 7);
  const lastSpent = [...days].reverse().find((day) => day.status === SPENT);

  return {
    days,
    current: currentRun(days, runs),
    best: bestRun(runs),
    knownThrough: context.known.day,
    limitedBy: context.known.limitedBy,
    monthCountedThrough: isMonthKnown ? monthCountedThrough : null,
    noSpendThisMonth: isMonthKnown ? countStreakDaysInMonth(days, today.slice(0, 7), Number(monthCountedThrough.slice(8, 10))) : 0,
    noSpendLastMonthSamePoint: isMonthKnown ? lastMonthSamePoint(days, today, monthCountedThrough) : null,
    lastSpentDate: lastSpent ? lastSpent.date : null,
  };
}

/* -------------------------------------------------------------------------- */
/* Runs                                                                       */
/* -------------------------------------------------------------------------- */

/** Every run of consecutive streak days, oldest first: [{ length, from, to }]. */
function findRuns(days) {
  const runs = [];
  let start = null;
  for (let index = 0; index <= days.length; index++) {
    const day = days[index]; // undefined once we run past the end, which closes the last run
    if (day && isStreakDay(day.status)) {
      if (start === null) start = index;
    } else if (start !== null) {
      runs.push({ length: index - start, from: days[start].date, to: days[index - 1].date });
      start = null;
    }
  }
  return runs;
}

/** The longest run; on a tie, the most recent one. */
function bestRun(runs) {
  let best = { length: 0, from: null, to: null };
  for (const run of runs) {
    if (run.length >= best.length) best = run; // >= so a later run of the same length wins
  }
  return best;
}

/**
 * The streak you are on. Walk back from today: trailing unknown days simply aren't known yet, so they
 * are skipped. Then the run that ends on the first known day is the current streak; if that day was
 * a spent day, the streak is 0.
 */
function currentRun(days, runs) {
  let index = days.length - 1;
  while (index >= 0 && days[index].status === UNKNOWN) index--;
  if (index < 0 || !isStreakDay(days[index].status)) return { length: 0, from: null, to: null };

  const lastStreakDay = days[index].date;
  return runs.find((run) => run.to === lastStreakDay) || { length: 0, from: null, to: null };
}

/* -------------------------------------------------------------------------- */
/* Month counts                                                               */
/* -------------------------------------------------------------------------- */

/** How many days of `month` ("2026-10"), up to day number `throughDay`, were no-spend or bills-only. */
function countStreakDaysInMonth(days, month, throughDay) {
  return days.filter((day) => day.date.startsWith(month) && Number(day.date.slice(8, 10)) <= throughDay && isStreakDay(day.status)).length;
}

/**
 * Last month's count up to the same day number as `countedThrough` ("Oct 12" → Sep 1 to Sep 12), so a
 * half-finished month is compared fairly. A short month is cut at its last day (Mar 31 → Feb 28). Null when
 * the history begins partway through last month, because then the two months can't be compared.
 */
function lastMonthSamePoint(days, today, countedThrough) {
  const lastMonth = addMonths(today.slice(0, 7), -1);
  if (days[0].date > `${lastMonth}-01`) return null;
  const throughDay = Math.min(Number(countedThrough.slice(8, 10)), daysInMonth(lastMonth));
  return countStreakDaysInMonth(days, lastMonth, throughDay);
}

/* -------------------------------------------------------------------------- */
/* One streak per category                                                    */
/* -------------------------------------------------------------------------- */

/**
 * A streak for each spending category you have bought from at least three times, biggest current
 * streak first (ties: longer best streak, then name). Categories that aren't a choice are left out.
 *
 *   categoryStreaks(database, { today })
 *   → [{ category: 'Dining Out', group: 'Food', current: { length, from, to }, best: { … }, lastSpentDate }]
 */
export function categoryStreaks(database, { today = referenceDate(database) } = {}) {
  // Count the purchases in each category (a split transaction counts once for every category it holds).
  const purchaseCounts = new Map();
  for (const transaction of database.transactions) {
    if (transaction.status === 'reversed') continue;
    for (const category of new Set(transaction.parts.filter((part) => isSpendingKind(part.kind) && part.amount < 0).map((part) => part.category))) {
      purchaseCounts.set(category, (purchaseCounts.get(category) || 0) + 1);
    }
  }

  const context = prepare(database, today);
  const rows = [];
  for (const [category, count] of purchaseCounts) {
    const details = database.categories.get(category);
    if (!details || details.kind !== 'spend') continue;
    if (CATEGORIES_THAT_ARE_NOT_A_CHOICE.has(category) || count < FEWEST_PURCHASES_FOR_A_CATEGORY) continue;

    const history = historyFor(context, category);
    rows.push({ category, group: details.group || 'Other', current: history.current, best: history.best, lastSpentDate: history.lastSpentDate });
  }

  return rows.sort((a, b) => b.current.length - a.current.length || b.best.length - a.best.length || a.category.localeCompare(b.category));
}

/* -------------------------------------------------------------------------- */
/* Small helpers the screens share                                            */
/* -------------------------------------------------------------------------- */

/** The newest no-spend or bills-only day in the history, or null. Used for "Your last no-spend day was Oct 12". */
export function lastStreakDayIn(history) {
  const day = [...history.days].reverse().find((entry) => isStreakDay(entry.status));
  return day ? day.date : null;
}
