// The weekly digest: the last 7 days in a few plain sentences. Insights shows it, and it's also the
// body of the weekly notification (ui/notifications.js).

import { addDays, countOf, formatMoney, formatShortDate } from '../core/format.js';
import { roundToCents, sumBy } from '../core/math.js';
import { findAnomalies } from './anomalies.js';
import { findRecurring, upcomingCharges } from './recurring.js';
import { setApartPhrase } from './set-apart.js';
import { biggestPurchase, firstTransactionDate, referenceDate, spendingIn } from './spending.js';
import { summarizeTransactions } from './totals.js';

const DAYS_IN_A_WEEK = 7;
const WEEKS_FOR_USUAL = 4; // a "usual week" is the average of the 4 weeks before this one
const ABOUT_THE_SAME_PERCENT = 5; // within 5% of a usual week reads as "about the same as usual"
const TOP_CATEGORY_COUNT = 3;
const UPCOMING_NAMED = 3; // "Coming up: A, B and C" names three at most, then "and 2 more"

/**
 * The 7 days ending `today` (today included):
 *   { from, to,
 *     spent, purchaseCount,
 *     oneTime,          one-time purchases of the week (refunds taken off): money out that isn't in `spent`
 *     housing,          housing set apart from spending, the same way
 *     usualWeek,        average spending of the 4 weeks before, or null with no history to compare
 *     changePercent,    this week against usualWeek, e.g. −12 for 12% less; null without a usualWeek
 *     topCategories,    up to 3: [{ category, group, amount }], biggest first
 *     biggestPurchase,  the transaction, or null
 *     upcoming,         recurring charges due in the next 7 days (see upcomingCharges)
 *     anomalies,        unusual items from these 7 days, leaving out the ones `isDismissed` says you marked as fine
 *     headline,         "You spent $142.10 this week, 12% less than usual."
 *     lines }           2 to 5 short sentences for a notification or a card
 *
 * headline and lines are plain text with the amounts written in, for notifications. On screen, build
 * the markup from the numbers instead, so each amount can sit in a .num element (privacy mode blurs those).
 *
 * `isDismissed(anomaly)` says whether you've marked an unusual item as fine. ui/dismissals.js keeps them in this
 * browser, and the caller passes the test in (dismissalChecker()), so this file reads nothing from storage.
 */
export function weeklyDigest(database, { today = referenceDate(database), isDismissed = () => false } = {}) {
  const from = addDays(today, -(DAYS_IN_A_WEEK - 1));
  const to = today;

  const thisWeek = transactionsBetween(database, from, to);
  const totals = summarizeTransactions(database, thisWeek);
  const purchases = thisWeek.filter((transaction) => spendingIn(transaction) > 0); // refunds aren't purchases

  const usualWeek = averageOfEarlierWeeks(database, from);
  const changePercent = usualWeek > 0 ? Math.round(((totals.spent - usualWeek) / usualWeek) * 100) : null;

  const digest = {
    from,
    to,
    spent: totals.spent,
    oneTime: totals.oneTime,
    housing: totals.housing,
    purchaseCount: purchases.length,
    usualWeek,
    changePercent,
    topCategories: topCategoriesIn(database, totals),
    biggestPurchase: biggestPurchase(purchases),
    upcoming: upcomingCharges(findRecurring(database, { today }), { today, days: DAYS_IN_A_WEEK }),
    anomalies: findAnomalies(database, { today })
      .filter((anomaly) => anomaly.date >= from && anomaly.date <= to && !isDismissed(anomaly)),
  };
  digest.headline = headlineFor(digest);
  digest.lines = linesFor(digest);
  return digest;
}

/* -------------------------------------------------------------------------- */
/* The numbers                                                                */
/* -------------------------------------------------------------------------- */

/** Transactions dated from `from` to `to`, both included. */
function transactionsBetween(database, from, to) {
  return database.transactions.filter((transaction) => transaction.date >= from && transaction.date <= to);
}

/**
 * Average spending per week over the 4 weeks before `from`, or null when the history doesn't reach back
 * a full week. Weeks the history only partly covers are skipped, so a half-empty first week of data
 * doesn't drag the average down.
 */
function averageOfEarlierWeeks(database, from) {
  const historyStart = firstTransactionDate(database);
  if (!historyStart) return null;

  const weekTotals = [];
  for (let weeksBack = 1; weeksBack <= WEEKS_FOR_USUAL; weeksBack++) {
    const weekStart = addDays(from, -DAYS_IN_A_WEEK * weeksBack);
    const weekEnd = addDays(weekStart, DAYS_IN_A_WEEK - 1);
    if (weekStart < historyStart) continue;
    weekTotals.push(summarizeTransactions(database, transactionsBetween(database, weekStart, weekEnd)).spent);
  }

  if (!weekTotals.length) return null;
  return roundToCents(sumBy(weekTotals) / weekTotals.length);
}

/** The categories with the most spending, biggest first: [{ category, group, amount }]. */
function topCategoriesIn(database, totals) {
  return [...totals.spentByCategory.entries()]
    .filter(([, amount]) => amount > 0.004) // a category where refunds cancelled the spending isn't "top"
    .sort((a, b) => b[1] - a[1])
    .slice(0, TOP_CATEGORY_COUNT)
    .map(([category, amount]) => ({
      category,
      group: database.categories.get(category)?.group || 'Other',
      amount: roundToCents(amount),
    }));
}

/* -------------------------------------------------------------------------- */
/* The words                                                                  */
/* -------------------------------------------------------------------------- */

/** "You spent $142.10 this week, 12% less than usual." */
function headlineFor(digest) {
  // A week whose only purchases were one-time or housing still had purchases, just not regular ones.
  if (digest.purchaseCount === 0) return digest.oneTime > 0.004 || digest.housing > 0.004 ? 'No regular purchases this week.' : 'No purchases this week.';

  const spentThisWeek = `You spent ${formatMoney(digest.spent)} this week`;
  if (digest.changePercent == null) return `${spentThisWeek}.`;
  if (Math.abs(digest.changePercent) < ABOUT_THE_SAME_PERCENT) return `${spentThisWeek}, about the same as usual.`;
  if (digest.changePercent < 0) return `${spentThisWeek}, ${-digest.changePercent}% less than usual.`;

  // "223% more than usual" is hard to picture; "about 3× a usual week" isn't.
  if (digest.changePercent >= 100) return `${spentThisWeek}, about ${Math.round(digest.spent / digest.usualWeek)}× a usual week.`;
  return `${spentThisWeek}, ${digest.changePercent}% more than usual.`;
}

/** "Plus $389.00 one-time, not counted." Empty when the week had no one-time purchases. */
export function oneTimeSentence(digest) {
  return digest.oneTime > 0.004 ? `Plus ${formatMoney(digest.oneTime)} one-time, not counted.` : '';
}

/**
 * "Plus $389.00 one-time and $1,200.00 housing, not counted." Only the parts above zero; empty when there is neither.
 * `formatAmount` is formatMoney for plain text, or a function that marks each amount for "Hide amounts" on screen.
 */
export function setApartSentence(digest, formatAmount = formatMoney) {
  const phrase = setApartPhrase(digest.oneTime, digest.housing, formatAmount);
  return phrase ? `Plus ${phrase}, not counted.` : '';
}

/** Two to five short sentences: where it went, the biggest purchase, one-time and housing, what's coming up, and anything unusual. */
function linesFor(digest) {
  const lines = [];

  if (digest.topCategories.length) {
    const categories = digest.topCategories.map((top) => `${top.category} ${formatMoney(top.amount)}`);
    lines.push(`Top spending: ${categories.join(', ')}.`);
  }

  if (digest.biggestPurchase) {
    const purchase = digest.biggestPurchase;
    lines.push(`Biggest purchase: ${formatMoney(spendingIn(purchase))} at ${purchase.merchant} on ${formatShortDate(purchase.date)}.`);
  }

  if (setApartSentence(digest)) lines.push(setApartSentence(digest));

  if (digest.upcoming.length) {
    lines.push(`Coming up: ${upcomingText(digest.upcoming)}.`);
  }

  if (digest.anomalies.length) {
    lines.push(`${countOf(digest.anomalies.length, 'unusual thing')} to look at on the Insights page.`);
  }

  // A quiet week still gets two lines, so a notification never looks cut off.
  if (lines.length < 2 && !digest.anomalies.length) lines.push('Nothing looks unusual.');
  if (lines.length < 2 && !digest.upcoming.length) lines.push('No recurring charges due in the next 7 days.');
  return lines;
}

/** "Laundry Card $6.00 on Oct 18, StreamBox $14.99 on Nov 5 and 2 more charges". A late one is "due Oct 3". */
function upcomingText(upcoming) {
  // The latest charge is the best guess for the next one (it already has any new price).
  const named = upcoming
    .slice(0, UPCOMING_NAMED)
    .map((item) => {
      const when = item.daysUntil < 0 ? `due ${formatShortDate(item.nextDate)}` : `on ${formatShortDate(item.nextDate)}`;
      return `${item.merchant} ${formatMoney(item.latestAmount)} ${when}`;
    });
  const notNamed = upcoming.length - named.length;
  if (notNamed > 0) return `${named.join(', ')} and ${countOf(notNamed, 'more charge')}`;
  if (named.length === 1) return named[0];
  return `${named.slice(0, -1).join(', ')} and ${named[named.length - 1]}`;
}
