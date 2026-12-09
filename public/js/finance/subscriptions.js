// Subscription watch: the money logic behind the Subscription watch page. Pure, no DOM.
//
// It builds on finance/recurring.js (which finds the charges that come back on a schedule) and adds
// what a person actually wants to know about them:
//   - trials: "$0.99 then $11.99" is recognised by finance/recurring.js (introChargeIn), which leaves
//     the trial charge out of the pattern search itself; here it only becomes an alert;
//   - alerts: a price rise, a trial that turned into a subscription, a brand-new subscription, and a
//     charge from something you planned to cancel;
//   - "Still using it?": bank data cannot show whether you still use something, so the app asks, and
//     remembers the answer (the "marks" kept in the app settings);
//   - cancelling: what you planned to cancel, what has stopped for good, and the yearly money saved.
//
// Everything is worked out for the `today` you pass in, never the real clock.

import { addDays, daysBetween, formatMoney, formatShortDate } from '../core/format.js';
import { groupBy, roundToCents, sumBy } from '../core/math.js';
import { findRecurring, introChargeIn, isLapsedAsOf } from './recurring.js';
import { housingIn, merchantKey, purchasesUpTo, spendingIn } from './spending.js';
import { lastCompleteDay } from './streaks.js';

/* -------------------------------------------------------------------------- */
/* Numbers                                                                    */
/* -------------------------------------------------------------------------- */

// How recent news has to be to be worth an alert.
const PRICE_NEWS_DAYS = 90;
const TRIAL_NEWS_DAYS = 60;

// A "keep" answer is trusted for about six months, then the app asks again.
const KEEP_ASK_AGAIN_DAYS = 180;

// A mark on a subscription that no longer appears in the data: after this many days without a charge
// it counts as stopped. A bit more than one monthly cycle, to allow for late posting.
const MISSING_COUNTS_AS_STOPPED_AFTER_DAYS = 35;

// A later charge only counts as "it charged again" when it costs about what the subscription did
// (within 25% of the price saved with the mark). An $899 purchase at Apple is not the $10.99 plan.
const STILL_CHARGING_PRICE_TOLERANCE = 0.25;

// Categories that are not a choice you make each month: rent and taxes are not "still using it?" questions.
const CATEGORIES_NOT_A_CHOICE = ['Housing', 'Fees & Taxes'];

// How many charges a year each cadenceDays value in finance/recurring.js stands for.
const CHARGES_PER_YEAR = { 7: 52, 14: 26, 30: 12, 365: 1 };

/* -------------------------------------------------------------------------- */
/* The main function                                                          */
/* -------------------------------------------------------------------------- */

/**
 * Everything Subscription watch shows.
 *   marks      what you decided about each subscription: { [merchantKey]: { status: 'keep' | 'cancelling', at, merchant, yearlyCost, price } }
 *   dismissed  ids of alerts you have answered with "Got it" (the settings' dismissed list)
 *
 * Gives back:
 *   items         every recurring charge (findRecurring's, lapsed ones included), each with
 *                 paidSoFar (all it has charged in its current run) and its `mark` (or undefined)
 *   totals        { monthly, yearly, count } over the items that have not lapsed
 *   alerts        [{ id, type, merchant, key, date, message, amount }], newest news first
 *   toReview      items worth asking "still using it?" about, biggest yearly cost first
 *   cancelling    [{ key, merchant, nextDate, yearlyCost, mark, dataThrough }] planned cancellations that have not
 *                 stopped yet. dataThrough is the last day the data is complete when it is quiet today but
 *                 that can't be confirmed yet (data may be missing), else null
 *   cancelled     [{ key, merchant, yearlyCost, mark }] planned cancellations that did stop charging, with the
 *                 data known past the expected charge
 *   savedPerYear  what the cancelled ones used to cost in a year
 *   lapsed        lapsed items you made no decision about ("Probably cancelled": never counted as savings)
 */
export function subscriptionWatch(database, { today, marks = {}, dismissed = [] }) {
  // Housing set apart from spending is still a charge that comes back each month, so it stays in (as findRecurring does).
  const purchasesByMerchant = groupBy(purchasesUpTo(database, today, { includeHousing: true }), (purchase) => merchantKey(purchase.transaction.merchant));
  const trials = findTrials(database, purchasesByMerchant);

  // findRecurring leaves each trial charge out by itself, so a trial doesn't hide a subscription.
  const items = findRecurring(database, { today }).map((item) => ({
    ...item,
    paidSoFar: paidSoFar(database, item),
    mark: marks[item.key],
  }));

  const alerts = findAlerts({ items, trials, purchasesByMerchant, marks, today })
    .filter((alert) => alert.type === 'still-charging' || !dismissed.includes(alert.id))
    .sort((a, b) => b.date.localeCompare(a.date));

  const stopped = splitCancelling({ items, purchasesByMerchant, marks, today, knownThrough: lastCompleteDay(database, today) });
  const notLapsed = items.filter((item) => !item.isLapsed);

  return {
    items,
    totals: {
      monthly: roundToCents(sumBy(notLapsed, (item) => item.monthlyCost)),
      yearly: roundToCents(sumBy(notLapsed, (item) => item.yearlyCost)),
      count: notLapsed.length,
    },
    alerts,
    toReview: itemsToReview(items, today),
    cancelling: stopped.cancelling,
    cancelled: stopped.cancelled,
    savedPerYear: roundToCents(sumBy(stopped.cancelled, (entry) => entry.yearlyCost)),
    lapsed: items.filter((item) => item.isLapsed && !item.mark),
  };
}

/** How many alerts there are, for a badge or a summary: subscriptionAlertCount(watch) → 2. */
export function subscriptionAlertCount(watch) {
  return watch.alerts.length;
}

/* -------------------------------------------------------------------------- */
/* Trials                                                                     */
/* -------------------------------------------------------------------------- */

/**
 * Merchants whose first purchase looks like a trial (finance/recurring.js decides, see introChargeIn). Each one:
 *   { key, merchant, trialDate, trialAmount, fullDate, fullAmount }
 * "FitTrack Plus": $0.99 on Sep 28, then $11.99 on Oct 12 → one trial.
 * The merchant's purchases come in oldest first (as purchasesUpTo gives them).
 */
function findTrials(database, purchasesByMerchant) {
  const trials = [];

  for (const [key, charges] of purchasesByMerchant) {
    const intro = introChargeIn(charges, database);
    if (!intro) continue;

    const second = charges[1];
    trials.push({
      key,
      merchant: second.transaction.merchant,
      trialDate: intro.transaction.date,
      trialAmount: intro.amount,
      fullDate: second.transaction.date,
      fullAmount: second.amount,
    });
  }

  return trials;
}

/* -------------------------------------------------------------------------- */
/* Alerts                                                                     */
/* -------------------------------------------------------------------------- */

/** All four kinds of alert, before dismissed ones are taken out and before they are sorted. */
function findAlerts({ items, trials, purchasesByMerchant, marks, today }) {
  const alerts = [];
  const trialKeys = new Set(trials.map((trial) => trial.key));

  for (const item of items) {
    if (item.isLapsed) continue;

    if (item.priceChange && item.priceChange.percent > 0 && item.priceChange.date >= addDays(today, -PRICE_NEWS_DAYS)) {
      alerts.push(priceUpAlert(item));
    } else if (item.isNew && !item.priceChange && !trialKeys.has(item.key)) {
      alerts.push(newAlert(item));
    }
  }

  for (const trial of trials) {
    if (trial.fullDate >= addDays(today, -TRIAL_NEWS_DAYS)) alerts.push(trialEndedAlert(trial));
  }

  for (const [key, mark] of Object.entries(marks)) {
    if (mark.status !== 'cancelling') continue;
    const chargeAfterwards = chargesAfterMark(purchasesByMerchant.get(key), mark)[0];
    if (chargeAfterwards) alerts.push(stillChargingAlert(key, mark, chargeAfterwards));
  }

  return alerts;
}

/** "StreamBox went from $12.99 to $14.99 on Oct 5. That’s about $24.00 more a year." */
function priceUpAlert(item) {
  const { from, to, date } = item.priceChange;
  const chargesPerYear = CHARGES_PER_YEAR[item.cadenceDays] ?? 12;
  const moreEachYear = roundToCents(item.yearlyCost - from * chargesPerYear); // yearly cost at the new price minus the old
  return {
    id: `sub:price:${safeKey(item.key)}:${to}`,
    type: 'price-up',
    merchant: item.merchant,
    key: item.key,
    date,
    message: `${item.merchant} went from ${formatMoney(from)} to ${formatMoney(to)} on ${formatShortDate(date)}. That’s about ${formatMoney(moreEachYear)} more a year.`,
    amount: to,
  };
}

/** "FitTrack Plus charged $0.99 on Sep 28, then $11.99 on Oct 12. That looks like a trial turning into a subscription." */
function trialEndedAlert(trial) {
  return {
    id: `sub:trial:${safeKey(trial.key)}:${trial.fullDate}`,
    type: 'trial-ended',
    merchant: trial.merchant,
    key: trial.key,
    date: trial.fullDate,
    message: `${trial.merchant} charged ${formatMoney(trial.trialAmount)} on ${formatShortDate(trial.trialDate)}, then ${formatMoney(trial.fullAmount)} on ${formatShortDate(trial.fullDate)}. That looks like a trial turning into a subscription.`,
    amount: trial.fullAmount,
  };
}

/** "Cloud Storage started on Sep 8. It costs $2.99 a month, about $35.88 a year. Did you mean to sign up?" */
function newAlert(item) {
  const perCharge = `${formatMoney(item.latestAmount)} ${cadencePhrase(item.cadence)}`;
  const aboutPerYear = item.cadence === 'yearly' ? '' : `, about ${formatMoney(item.yearlyCost)} a year`;
  return {
    id: `sub:new:${safeKey(item.key)}:${item.firstDate}`,
    type: 'new',
    merchant: item.merchant,
    key: item.key,
    date: item.firstDate,
    message: `${item.merchant} started on ${formatShortDate(item.firstDate)}. It costs ${perCharge}${aboutPerYear}. Did you mean to sign up?`,
    amount: item.latestAmount,
  };
}

/** "You planned to cancel StreamBox on Oct 1, but it charged $14.99 on Oct 5." */
function stillChargingAlert(key, mark, charge) {
  const merchant = charge.transaction.merchant || mark.merchant || key;
  return {
    id: `sub:still:${safeKey(key)}:${charge.transaction.date}`,
    type: 'still-charging',
    merchant,
    key,
    date: charge.transaction.date,
    message: `You planned to cancel ${merchant} on ${formatShortDate(mark.at)}, but it charged ${formatMoney(charge.amount)} on ${formatShortDate(charge.transaction.date)}.`,
    amount: charge.amount,
  };
}

/** "monthly" → "a month", "every 2 weeks" → "every 2 weeks". */
function cadencePhrase(cadence) {
  const phrases = { weekly: 'a week', monthly: 'a month', yearly: 'a year' };
  return phrases[cadence] ?? cadence;
}

/** A merchant key is part of an alert id, and ids use "|" to join an id to what it covers, so none may appear in one. */
function safeKey(key) {
  return key.replaceAll('|', '/');
}

/* -------------------------------------------------------------------------- */
/* Still using it?                                                            */
/* -------------------------------------------------------------------------- */

/**
 * The subscriptions to ask about: still charging, and either never answered or answered "keep" more than
 * KEEP_ASK_AGAIN_DAYS ago. Rent and taxes are not a choice, so they are left out. Biggest yearly cost first.
 */
function itemsToReview(items, today) {
  return items
    .filter((item) => !item.isLapsed)
    .filter((item) => !CATEGORIES_NOT_A_CHOICE.includes(item.category))
    .filter((item) => {
      if (!item.mark) return true;
      return item.mark.status === 'keep' && daysBetween(item.mark.at, today) > KEEP_ASK_AGAIN_DAYS;
    })
    .sort((a, b) => b.yearlyCost - a.yearlyCost);
}

/* -------------------------------------------------------------------------- */
/* Planning to cancel                                                         */
/* -------------------------------------------------------------------------- */

/**
 * Splits the "cancelling" marks that have no charge since the day you decided into:
 *   cancelling  not stopped yet: still on the schedule, or too soon to tell
 *   cancelled   stopped: the expected charge is overdue, or the item is gone from the data and the mark is
 *               old enough, and the data is known to be complete past that point
 * Card purchases only arrive through uploaded screenshots, so "no charge" can mean "no data yet". Savings
 * are only claimed once the data is known (`knownThrough`, finance/streaks.js lastCompleteDay) past the
 * expected charge plus the lapse grace. A mark whose merchant has vanished from the data is handled by the
 * second rule, never an error.
 */
function splitCancelling({ items, purchasesByMerchant, marks, today, knownThrough }) {
  const cancelling = [];
  const cancelled = [];
  const itemsByKey = new Map(items.map((item) => [item.key, item]));

  for (const [key, mark] of Object.entries(marks)) {
    if (mark.status !== 'cancelling') continue;
    if (chargesAfterMark(purchasesByMerchant.get(key), mark).length) continue; // it charged again: see the alert

    const item = itemsByKey.get(key);
    const merchant = item?.merchant || mark.merchant || key;
    const markedYearlyCost = Number.isFinite(mark.yearlyCost) ? mark.yearlyCost : 0;

    const hasStopped = item ? isLapsedAsOf(item, knownThrough) : daysBetween(mark.at, knownThrough) > MISSING_COUNTS_AS_STOPPED_AFTER_DAYS;
    if (hasStopped) {
      cancelled.push({ key, merchant, yearlyCost: markedYearlyCost || item?.yearlyCost || 0, mark });
    } else {
      // Quiet by today's date but not provable yet: remember how far the data goes, so the page can say so.
      const looksStoppedToday = item ? item.isLapsed : daysBetween(mark.at, today) > MISSING_COUNTS_AS_STOPPED_AFTER_DAYS;
      cancelling.push({
        key, merchant, nextDate: item?.nextDate ?? null, yearlyCost: item?.yearlyCost ?? markedYearlyCost, mark,
        dataThrough: looksStoppedToday ? knownThrough : null,
      });
    }
  }

  return { cancelling, cancelled };
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The purchases (oldest first) that count as "it charged again" after a plan to cancel: dated after the
 * mark, and within STILL_CHARGING_PRICE_TOLERANCE of the price saved with it. A mark with no price (an
 * older one) counts any later purchase. No purchases at all gives none.
 */
function chargesAfterMark(charges, mark) {
  const price = Number.isFinite(mark.price) ? mark.price : 0;
  return (charges || []).filter((charge) => {
    if (charge.transaction.date <= mark.at) return false;
    return price <= 0 || Math.abs(charge.amount - price) <= price * STILL_CHARGING_PRICE_TOLERANCE;
  });
}

/** Everything an item has charged in its current run, in dollars (housing set apart from spending included). */
function paidSoFar(database, item) {
  const transactions = item.transactionIds.map((id) => database.transactionsById.get(id)).filter(Boolean);
  return roundToCents(sumBy(transactions, (transaction) => spendingIn(transaction) + housingIn(transaction)));
}
