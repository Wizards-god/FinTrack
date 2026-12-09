// Everything about one place you buy from: how much you've spent there, how often you go, how that
// changed month by month, and where it ranks among all the places you spend money.
// The merchant page (/merchant?m=…) is drawn from this.

import { daysBetween } from '../core/format.js';
import { median, roundToCents, sumBy } from '../core/math.js';
import { biggestPurchase, countsAsSpending, hasHousingPart, hasOneTimePart, housingIn, merchantKey, oneTimeIn, spendingByMerchant, spendingIn } from './spending.js';


/**
 * The link to a merchant's page: merchantHref("Mama Z's") → "/merchant?m=mama%20z's".
 * It goes by the merchant key (see merchantKey), so every spelling of the same place opens the same page.
 */
export function merchantHref(merchantName) {
  return `/merchant?m=${encodeURIComponent(merchantKey(merchantName))}`;
}

/**
 * Everything about one merchant, found by its key, or null when none of your spending matches it.
 *
 *   key, merchant, category, group   the merchant's name and the category most of its spending falls under
 *   total                            all-time regular spending there, refunds taken off (one-time purchases are not in it)
 *   oneTime                          all-time one-time purchases there, refunds taken off ($0 when there are none)
 *   housing                          the same for housing set apart from spending, like the rent paid to a landlord ($0 when none)
 *   count                            visits: purchases only (a refund isn't a visit)
 *   averageTicket, medianTicket      a typical purchase, as a plain average and as the middle value
 *   largest                          the biggest purchase (a transaction), or null
 *   firstDate, lastDate              the first and the latest visit, "2026-07-22"
 *   averageDaysBetween               days from one visit to the next, on average (null with fewer than 2 visits)
 *   shareOfSpending                  0..1, this merchant's part of everything you've ever spent
 *   rank, merchantCount              rank 1 is the place you've spent the most at, out of merchantCount places
 *                                    (rank 0 for a place with only one-time or housing purchases: it isn't in regular spending)
 *   byMonth                          [{ month, total, count }], one entry for every month in the database, oldest first
 *   transactions                     every transaction there, newest first, refunds and cancelled ones included
 */
export function merchantDetail(database, key) {
  // database.transactions is newest first, so these are too.
  const transactions = database.transactions.filter((transaction) => merchantKey(transaction.merchant) === key);
  const spendingTransactions = transactions.filter(countsAsSpending);
  const oneTimeTransactions = transactions.filter(hasOneTimePart);
  const housingTransactions = transactions.filter(hasHousingPart);
  // One-time and housing purchases are outside regular spending, but a place that only has those still has a page.
  const setApartTransactions = transactions.filter((transaction) => hasOneTimePart(transaction) || hasHousingPart(transaction));
  if (!spendingTransactions.length && !setApartTransactions.length) return null;

  // A visit is a transaction that added to spending. Kept oldest first, so the first and last dates are easy to read off.
  const visits = spendingTransactions.filter((transaction) => spendingIn(transaction) > 0).reverse();
  const visitAmounts = visits.map(spendingIn);

  // A place with only a refund on record has no visits, so its dates come from the refund instead.
  // A place with only one-time or housing purchases has none either, so its dates come from those.
  const datedTransactions = visits.length ? visits : (spendingTransactions.length ? spendingTransactions : setApartTransactions).slice().reverse();
  const firstDate = datedTransactions[0].date;
  const lastDate = datedTransactions[datedTransactions.length - 1].date;

  // Rank and share use the same per-merchant totals as the rest of the app. Every bit of spending
  // belongs to exactly one merchant, so adding up all the merchants gives all-time spending.
  const allMerchants = spendingByMerchant(database, database.transactions);
  const rankIndex = allMerchants.findIndex((merchant) => merchant.key === key);
  const thisMerchant = allMerchants[rankIndex] || onlySetApartMerchant(database, key, setApartTransactions);
  const allTimeSpending = sumBy(allMerchants, (merchant) => merchant.total);

  return {
    key,
    merchant: thisMerchant.merchant,
    category: thisMerchant.category,
    group: thisMerchant.group,
    total: thisMerchant.total,
    oneTime: roundToCents(sumBy(oneTimeTransactions, oneTimeIn)),
    housing: roundToCents(sumBy(housingTransactions, housingIn)),
    count: visits.length,
    averageTicket: visits.length ? roundToCents(sumBy(visitAmounts) / visits.length) : 0,
    medianTicket: roundToCents(median(visitAmounts)),
    largest: biggestPurchase(visits),
    firstDate,
    lastDate,
    averageDaysBetween: averageDaysBetweenVisits(visits),
    shareOfSpending: allTimeSpending > 0 ? Math.max(thisMerchant.total, 0) / allTimeSpending : 0,
    rank: rankIndex + 1, // 0 when the place isn't in regular spending at all
    merchantCount: allMerchants.length,
    byMonth: spendingByMonth(database, spendingTransactions),
    transactions,
  };
}

/** A merchant you only ever bought one-time or housing things from: no regular spending, so it isn't in spendingByMerchant. */
function onlySetApartMerchant(database, key, setApartTransactions) {
  const newest = setApartTransactions[0];
  const category = newest.wasCategory || newest.category;
  return { key, merchant: newest.merchant, total: 0, count: 0, category, group: database.categories.get(category)?.group || 'Other' };
}

/**
 * The average gap between visits, in days: the time from the first visit to the last, shared out
 * over the gaps between them. 5 visits across 24 days → 6 days apart. Null with fewer than 2 visits.
 */
function averageDaysBetweenVisits(visitsOldestFirst) {
  if (visitsOldestFirst.length < 2) return null;
  const firstDate = visitsOldestFirst[0].date;
  const lastDate = visitsOldestFirst[visitsOldestFirst.length - 1].date;
  const gapCount = visitsOldestFirst.length - 1;
  return Math.round((daysBetween(firstDate, lastDate) / gapCount) * 10) / 10;
}

/** Spending and visits at this merchant for every month in the database, oldest first: [{ month, total, count }]. */
function spendingByMonth(database, spendingTransactions) {
  const months = new Map(database.months.map((month) => [month, { month, total: 0, count: 0 }]));

  for (const transaction of spendingTransactions) {
    const entry = months.get(transaction.month);
    if (!entry) continue;
    const spent = spendingIn(transaction);
    entry.total += spent;
    if (spent > 0) entry.count++; // only purchases are visits
  }

  return [...months.values()].map((entry) => ({ ...entry, total: roundToCents(entry.total) }));
}
