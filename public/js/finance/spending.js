// Small spending sums that several insights share: how much one transaction added to spending,
// which transactions count as purchases, how purchases group by merchant, and which days count as
// "today" and as the start of the history.

import { daysBetween, todayIsoDate } from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { isHousingKind, isOneTimeKind, isSpendingKind } from './kinds.js';

/**
 * What one transaction added to spending. A $12 charge adds 12, a $5 refund takes 5 off (−5),
 * and anything that isn't spending (a transfer, money in, tuition…) adds 0.
 * A split transaction only counts its spending parts.
 */
export function spendingIn(transaction) {
  let spent = 0;
  for (const part of transaction.parts) {
    if (isSpendingKind(part.kind)) spent += -part.amount; // a charge is negative in its account, so flip it
  }
  return roundToCents(spent);
}

/**
 * What one transaction added to the one-time total: same signs as spendingIn (a charge adds, a refund
 * takes off), but only for the parts of kind one_off. These are kept out of regular spending.
 */
export function oneTimeIn(transaction) {
  let oneTime = 0;
  for (const part of transaction.parts) {
    if (isOneTimeKind(part.kind)) oneTime += -part.amount;
  }
  return roundToCents(oneTime);
}

/** True when at least part of the transaction is a one-time purchase (or a refund of one). */
export function hasOneTimePart(transaction) {
  return transaction.parts.some((part) => isOneTimeKind(part.kind));
}

/**
 * What one transaction added to the housing total, set apart from regular spending (see kinds.js): the same
 * signs as spendingIn, but only for the parts of kind housing. Always 0 when housing counts as regular spending.
 */
export function housingIn(transaction) {
  let housing = 0;
  for (const part of transaction.parts) {
    if (isHousingKind(part.kind)) housing += -part.amount;
  }
  return roundToCents(housing);
}

/** True when at least part of the transaction is housing that is set apart (a purchase or a refund). */
export function hasHousingPart(transaction) {
  return transaction.parts.some((part) => isHousingKind(part.kind));
}

/** True when at least part of the transaction is a purchase or a refund. */
export function countsAsSpending(transaction) {
  return transaction.parts.some((part) => isSpendingKind(part.kind));
}

/**
 * Every purchase up to `today`, oldest first, as [{ transaction, amount }] with `amount` in positive dollars.
 * Refunds, money in, transfers and cancelled (reversed) charges aren't purchases, so they're left out.
 * One-time purchases and housing set apart are left out too (they're outside regular spending), unless asked for:
 * the duplicate check wants both (a flight or the rent charged twice matters), and the recurring-charge
 * searches want housing (rent comes back every month, so it is one of the bills).
 */
export function purchasesUpTo(database, today, { includeOneTime = false, includeHousing = false } = {}) {
  const purchases = [];

  // database.transactions is newest first; walk it backwards so the list comes out oldest first.
  for (let index = database.transactions.length - 1; index >= 0; index--) {
    const transaction = database.transactions[index];
    let amount = spendingIn(transaction);
    if (includeOneTime) amount += oneTimeIn(transaction);
    if (includeHousing) amount += housingIn(transaction);
    amount = roundToCents(amount);
    const isPurchase = amount > 0 && transaction.status !== 'reversed';
    if (isPurchase && transaction.date <= today) purchases.push({ transaction, amount });
  }

  return purchases;
}

/** The purchase that added the most to spending, or null when there were none. */
export function biggestPurchase(transactions) {
  let biggest = null;
  for (const transaction of transactions) {
    if (!biggest || spendingIn(transaction) > spendingIn(biggest)) biggest = transaction;
  }
  return biggest;
}

/**
 * The key merchants are grouped by, so "Mama Z's" and "mama z's " count as the same place.
 * The nightly sync already cleans merchant names, so trimming and lower-casing is enough.
 */
export function merchantKey(merchantName) {
  return String(merchantName || '').trim().toLowerCase();
}

/**
 * Spending at each merchant, biggest first:
 * [{ key, merchant, total, count, category, group }]
 *
 * `count` is the number of transactions (refunds included); `category` and `group` are the ones
 * the merchant's spending most often falls under.
 */
export function spendingByMerchant(database, transactions) {
  const merchants = new Map();

  for (const transaction of transactions) {
    if (!countsAsSpending(transaction)) continue;

    const key = merchantKey(transaction.merchant);
    if (!merchants.has(key)) {
      merchants.set(key, { key, merchant: transaction.merchant, total: 0, count: 0, spentByCategory: new Map() });
    }
    const merchant = merchants.get(key);
    const spent = spendingIn(transaction);
    merchant.total += spent;
    merchant.count++;
    merchant.spentByCategory.set(transaction.category, (merchant.spentByCategory.get(transaction.category) || 0) + Math.abs(spent));
  }

  return [...merchants.values()]
    .map((merchant) => {
      const mainCategory = [...merchant.spentByCategory.entries()].sort((a, b) => b[1] - a[1])[0]?.[0] || 'Other';
      return {
        key: merchant.key,
        merchant: merchant.merchant,
        total: roundToCents(merchant.total),
        count: merchant.count,
        category: mainCategory,
        group: database.categories.get(mainCategory)?.group || 'Other',
      };
    })
    .sort((a, b) => b.total - a.total);
}

/**
 * The day the numbers are worked out for. Normally that's today. The demo's made-up history stops
 * on the day it was generated, so in the demo "today" is that day instead; otherwise every recent
 * window (the last 7 days, this month's pace…) would be empty.
 */
export function referenceDate(database) {
  if (database.source === 'demo' && database.lastSyncAt) return database.lastSyncAt.slice(0, 10);
  return todayIsoDate();
}

/**
 * The day of the very first transaction: where the history starts. Null when there are none yet.
 * database.transactions is newest first, so that's the last one's date.
 */
export function firstTransactionDate(database) {
  const transactions = database.transactions;
  return transactions.length ? transactions[transactions.length - 1].date : null;
}

/**
 * How many days from `from` to `to` (both included) there is data for: days still to come don't count
 * (October counts 16 days on the 16th), and neither do days before the very first transaction (the
 * history may start partway through a month). 0 when none of them do. Spending "per day" divides by this,
 * so a period still under way is per day so far: Compare's periods and the semesters on Insights both use it.
 */
export function daysWithData(database, from, to) {
  const today = referenceDate(database);
  const historyStart = firstTransactionDate(database) || from;
  const firstDayKnown = from > historyStart ? from : historyStart;
  const lastDayGone = to < today ? to : today;
  return lastDayGone < firstDayKnown ? 0 : daysBetween(firstDayKnown, lastDayGone) + 1;
}
