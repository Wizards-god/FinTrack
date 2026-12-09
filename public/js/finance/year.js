// Year in review: the numbers behind the /year page and the PDF's yearly report. Everything about one
// calendar year of spending: the totals, month by month, the top categories and places, the biggest
// purchase, the busiest weekday, the subscriptions and how the year compares with the one before.
//
// The data often covers only part of a year. It may start in July, and the current year is still under
// way. So every result says which days it covers (coveredFrom to coveredTo) and whether the year is
// complete, and the averages are worked out over the days covered, never over a full 365.
//
// "Today" is referenceDate(database), like the rest of the app, so the demo's made-up October works too.

import { addMonths, countOf, daysBetween, formatMoney, formatMonthName, formatShortDate, lastDayOfMonth } from '../core/format.js';
import { roundToCents, sumBy } from '../core/math.js';
import { dailySpending, spendingByWeekday } from './patterns.js';
import { findRecurring } from './recurring.js';
import { firstTransactionDate, hasOneTimePart, housingIn, merchantKey, oneTimeIn, referenceDate, spendingByMerchant, spendingIn } from './spending.js';
import { summarizeTransactions } from './totals.js';

const TOP_CATEGORY_COUNT = 8;
const TOP_MERCHANT_COUNT = 10;

// A recurring charge only "started this year" when we saw at least this many days of history before
// its first charge. Without that, a bill that began before the data did would look like a new one.
const HISTORY_NEEDED_TO_CALL_IT_NEW_DAYS = 35;

// A place has to be visited at least this often to make it into a fun fact ("You went there 2 times" isn't news).
const FEWEST_VISITS_FOR_A_FACT = 3;

const WEEKDAY_FULL_NAMES = {
  Mon: 'Monday', Tue: 'Tuesday', Wed: 'Wednesday', Thu: 'Thursday', Fri: 'Friday', Sat: 'Saturday', Sun: 'Sunday',
};

/* -------------------------------------------------------------------------- */
/* Which years there is data for                                              */
/* -------------------------------------------------------------------------- */

/** The years that have any transactions, newest first, as text: ['2026', '2025']. */
export function yearsWithData(database) {
  const years = new Set(database.months.map((month) => month.slice(0, 4)));
  return [...years].sort().reverse();
}

/* -------------------------------------------------------------------------- */
/* The year                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Everything about one year ("2026" or 2026), or null when there are no transactions in it.
 *
 *   year                          '2026'
 *   coveredFrom, coveredTo        the first and last day the numbers cover, e.g. '2026-07-20' and '2026-10-16'
 *   dayCount                      the days from coveredFrom to coveredTo, both included
 *   startsMidYear                 true when the data starts after January 1 ("since Jul 20")
 *   isComplete                    false while the year is still under way
 *
 *   spent, moneyIn, net           the year's totals (net is money in minus spending, one-time purchases and housing included); spending is the app's usual
 *                                 definition, so transfers, card payments, investing and tuition stay out
 *   oneTime, oneTimePurchases     one-time purchases are not in `spent`: their total (refunds taken off), and each one as
 *                                 [{ id, date, merchant, amount, wasCategory }] newest first
 *   housing                       housing set apart from spending (kinds.js), refunds taken off: not in `spent` either, but in `net`
 *   purchaseCount, averagePerDay  how many purchases, and spending per day over the days covered
 *   months                        [{ month, spent, oneTime, housing, moneyIn, isFull }], every month from the first to the last day covered
 *   biggestMonth, quietestMonth   { month, spent } among the full months, or null (quietest also needs 2+ full months)
 *   topCategories                 [{ category, group, amount, share }] biggest first, share 0..1 of spending
 *   topMerchants                  [{ key, merchant, total, visits, category, group }] biggest first
 *   mostVisited                   { key, merchant, visits, total } or null
 *   biggestPurchase               a transaction, or null
 *   busiestWeekday                { weekday: 'Fri', name: 'Friday', averagePerDay, total } or null
 *   quietDayCount                 days covered with no purchase at all
 *   subscriptions                 { active, startedInYear, lapsed, yearlyCost, paidInYear } (see subscriptionsIn)
 *   previousYear                  the year before, or null when there's no data for it (see previousYearIn)
 *   funFacts                      a handful of plain sentences built from the numbers above
 *
 * Amounts are positive dollars, except net.
 */
export function yearInReview(database, year) {
  const yearText = String(year);
  const transactions = database.transactions.filter((transaction) => transaction.date.startsWith(`${yearText}-`));
  if (!transactions.length) return null;

  const today = referenceDate(database);
  const yearStart = `${yearText}-01-01`;
  const yearEnd = `${yearText}-12-31`;
  const coveredFrom = laterOf(yearStart, firstTransactionDate(database));
  const coveredTo = earlierOf(yearEnd, today);
  const dayCount = Math.max(daysBetween(coveredFrom, coveredTo) + 1, 1);

  const totals = summarizeTransactions(database, transactions);
  const averagePerDay = roundToCents(totals.spent / dayCount);

  const review = {
    year: yearText,
    coveredFrom,
    coveredTo,
    dayCount,
    startsMidYear: coveredFrom > yearStart,
    isComplete: today > yearEnd,

    spent: totals.spent,
    moneyIn: totals.moneyIn,
    net: totals.net,
    purchaseCount: totals.purchaseCount,
    averagePerDay,
    oneTime: totals.oneTime,
    housing: totals.housing,
    oneTimePurchases: oneTimePurchasesIn(transactions),

    months: monthByMonth(database, transactions, { coveredFrom, coveredTo, today }),
    topCategories: topCategoriesIn(database, totals),
    topMerchants: topMerchantsIn(database, transactions),
    mostVisited: mostVisitedIn(database, transactions),
    biggestPurchase: biggestPurchaseIn(transactions),
    busiestWeekday: busiestWeekdayIn(database, transactions, { coveredFrom, coveredTo }),
    quietDayCount: quietDaysIn(database, { coveredFrom, coveredTo }),
    subscriptions: subscriptionsIn(database, { year: yearText, coveredFrom, coveredTo }),
    previousYear: previousYearIn(database, { year: yearText, coveredFrom, coveredTo, averagePerDay }),
  };

  const fullMonths = review.months.filter((month) => month.isFull && month.spent > 0);
  review.biggestMonth = fullMonths.length ? pickBy(fullMonths, (a, b) => a.spent > b.spent) : null;
  review.quietestMonth = fullMonths.length >= 2 ? pickBy(fullMonths, (a, b) => a.spent < b.spent) : null;

  review.funFacts = funFactsFor(database, review, { coveredFrom, coveredTo });
  return review;
}

/* -------------------------------------------------------------------------- */
/* Pieces of the year                                                         */
/* -------------------------------------------------------------------------- */

/** The one-time purchases (not their refunds) in the list, newest first, for the "One-time" section. */
function oneTimePurchasesIn(transactions) {
  return transactions
    .filter((transaction) => hasOneTimePart(transaction) && oneTimeIn(transaction) > 0)
    .map((transaction) => ({
      id: transaction.id,
      date: transaction.date,
      merchant: transaction.merchant,
      amount: oneTimeIn(transaction),
      wasCategory: transaction.wasCategory,
    }));
}

/**
 * One row for every month from the first to the last day covered (a month with nothing in it is a row
 * of zeros). isFull is false for a month the data started in the middle of, or that isn't over yet.
 */
function monthByMonth(database, transactions, { coveredFrom, coveredTo, today }) {
  const rows = [];
  const lastMonth = coveredTo.slice(0, 7);

  for (let month = coveredFrom.slice(0, 7); month <= lastMonth; month = addMonths(month, 1)) {
    const totals = summarizeTransactions(database, transactions.filter((transaction) => transaction.month === month));
    const startsBeforeTheData = `${month}-01` < coveredFrom;
    const notOverYet = lastDayOfMonth(month) >= today;
    rows.push({ month, spent: totals.spent, oneTime: totals.oneTime, housing: totals.housing, moneyIn: totals.moneyIn, isFull: !startsBeforeTheData && !notOverYet });
  }
  return rows;
}

/** The categories you spent the most on: [{ category, group, amount, share }], biggest first. */
function topCategoriesIn(database, totals) {
  return [...totals.spentByCategory.entries()]
    .filter(([, amount]) => amount > 0.004)
    .sort((a, b) => b[1] - a[1])
    .slice(0, TOP_CATEGORY_COUNT)
    .map(([category, amount]) => ({
      category,
      group: database.categories.get(category)?.group || 'Other',
      amount: roundToCents(amount),
      share: totals.spent > 0 ? amount / totals.spent : 0,
    }));
}

/**
 * How many purchases (not refunds) were made at each place, by merchant key: Map(key → { merchant, visits, total }).
 * spendingByMerchant counts refunds as a transaction too, which isn't a visit, so the visits are counted here.
 * `total` is the gross spent over those visits (refunds ignored); it only breaks ties between places.
 */
function visitsByMerchant(transactions) {
  const places = new Map();
  for (const transaction of transactions) {
    const spent = spendingIn(transaction);
    if (spent <= 0 || transaction.status === 'reversed') continue;

    const key = merchantKey(transaction.merchant);
    if (!places.has(key)) places.set(key, { key, merchant: transaction.merchant, visits: 0, total: 0 });
    const place = places.get(key);
    place.visits++;
    place.total += spent;
  }
  return places;
}

/** The ten places you spent the most at: [{ key, merchant, total, visits, category, group }]. */
function topMerchantsIn(database, transactions) {
  const visits = visitsByMerchant(transactions);
  return spendingByMerchant(database, transactions)
    .filter((merchant) => merchant.total > 0.004)
    .slice(0, TOP_MERCHANT_COUNT)
    .map((merchant) => ({
      key: merchant.key,
      merchant: merchant.merchant,
      total: merchant.total,
      visits: visits.get(merchant.key)?.visits || 0,
      category: merchant.category,
      group: merchant.group,
    }));
}

/**
 * The place you went to most often (the one you spent more at breaks a tie), or null when there were no purchases.
 * Its total is the net-of-refunds one from spendingByMerchant, so it always matches the "top places" list.
 */
function mostVisitedIn(database, transactions) {
  const places = [...visitsByMerchant(transactions).values()];
  if (!places.length) return null;

  const mostVisited = pickBy(places, (a, b) => a.visits > b.visits || (a.visits === b.visits && a.total > b.total));
  const netTotal = spendingByMerchant(database, transactions).find((merchant) => merchant.key === mostVisited.key)?.total;
  return { key: mostVisited.key, merchant: mostVisited.merchant, visits: mostVisited.visits, total: netTotal ?? roundToCents(mostVisited.total) };
}

/** The single purchase that cost the most, or null when there were none. */
function biggestPurchaseIn(transactions) {
  const purchases = transactions.filter((transaction) => spendingIn(transaction) > 0 && transaction.status !== 'reversed');
  if (!purchases.length) return null;
  return pickBy(purchases, (a, b) => spendingIn(a) > spendingIn(b));
}

/**
 * The weekday you spend the most on, counting an average Monday, Tuesday…: a weekday with more
 * days in the range isn't "busier" just because it came round more often.
 */
function busiestWeekdayIn(database, transactions, { coveredFrom, coveredTo }) {
  const weekdays = spendingByWeekday(database, transactions, { from: coveredFrom, to: coveredTo });
  const busiest = pickBy(weekdays, (a, b) => a.averagePerDay > b.averagePerDay);
  if (!busiest || busiest.averagePerDay <= 0) return null;

  return { weekday: busiest.weekday, name: WEEKDAY_FULL_NAMES[busiest.weekday], averagePerDay: busiest.averagePerDay, total: busiest.total };
}

/** How many of the days covered had no purchase at all. */
function quietDaysIn(database, { coveredFrom, coveredTo }) {
  return dailySpending(database, { from: coveredFrom, to: coveredTo }).filter((day) => day.count === 0).length;
}

/* -------------------------------------------------------------------------- */
/* Subscriptions                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The recurring charges (finance/recurring.js) that were charged during the year, as judged on the
 * last day covered, so a past year shows what was going on then:
 *
 *   active         every one charged during the year, biggest yearly cost first, each:
 *                  { key, merchant, cadence, yearlyCost, paidInYear, firstDate, lastDate, startedInYear, isLapsed }
 *   startedInYear  the ones whose first charge was this year (and not just the first the data happens to show)
 *   lapsed         the ones that seem to have stopped (probably cancelled)
 *   yearlyCost     what the ones still going cost over a year at today's prices
 *   paidInYear     what all of them actually charged during this year
 */
function subscriptionsIn(database, { year, coveredFrom, coveredTo }) {
  const yearStart = `${year}-01-01`;
  const historyStart = firstTransactionDate(database) ?? coveredFrom;

  const active = findRecurring(database, { today: coveredTo })
    .filter((item) => item.lastDate >= yearStart && item.firstDate <= coveredTo)
    .map((item) => ({
      key: item.key,
      merchant: item.merchant,
      cadence: item.cadence,
      yearlyCost: item.yearlyCost,
      paidInYear: paidInYear(database, item.transactionIds, year),
      firstDate: item.firstDate,
      lastDate: item.lastDate,
      startedInYear: item.firstDate >= yearStart && daysBetween(historyStart, item.firstDate) >= HISTORY_NEEDED_TO_CALL_IT_NEW_DAYS,
      isLapsed: item.isLapsed,
    }));

  const stillGoing = active.filter((item) => !item.isLapsed);
  return {
    active,
    startedInYear: active.filter((item) => item.startedInYear),
    lapsed: active.filter((item) => item.isLapsed),
    yearlyCost: roundToCents(sumBy(stillGoing, (item) => item.yearlyCost)),
    paidInYear: roundToCents(sumBy(active, (item) => item.paidInYear)),
  };
}

/** What a recurring charge's transactions added up to during one year (rent counts, even when housing is set apart). */
function paidInYear(database, transactionIds, year) {
  let paid = 0;
  for (const id of transactionIds) {
    const transaction = database.transactionsById.get(id);
    if (transaction?.date.startsWith(`${year}-`)) paid += Math.max(spendingIn(transaction) + housingIn(transaction), 0);
  }
  return roundToCents(paid);
}

/* -------------------------------------------------------------------------- */
/* Last year                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * The year before, for "vs. last year", or null when the data has nothing for it.
 *
 * It's the same days of the year, so a year that's half over is set against last year's first half:
 * Jul 20 – Oct 16 this year against Jul 20 – Oct 16 last year. When the data for last year starts later
 * than that, only the days it has are used, and isSameSpan is false.
 *
 *   { year, from, to, spent, moneyIn, net, averagePerDay, isSameSpan,
 *     spentChangePercent }   how much the spending per day went up (+) or down (−), whole percent, or null
 *                            when last year had no spending. Per day, so a shorter span is still a fair comparison.
 */
function previousYearIn(database, { year, coveredFrom, coveredTo, averagePerDay }) {
  const lastYear = String(Number(year) - 1);
  const sameDayLastYear = (isoDate) => sameDayInYear(isoDate, lastYear);

  const wantedFrom = sameDayLastYear(coveredFrom);
  const to = sameDayLastYear(coveredTo);
  const firstDate = firstTransactionDate(database);
  const from = laterOf(wantedFrom, firstDate);
  if (from > to) return null;

  const transactions = database.transactions.filter((transaction) => transaction.date >= from && transaction.date <= to);
  if (!transactions.length) return null;

  const totals = summarizeTransactions(database, transactions);
  const dayCount = daysBetween(from, to) + 1;
  const previousAveragePerDay = roundToCents(totals.spent / dayCount);

  return {
    year: lastYear,
    from,
    to,
    spent: totals.spent,
    moneyIn: totals.moneyIn,
    net: totals.net,
    averagePerDay: previousAveragePerDay,
    isSameSpan: from === wantedFrom,
    spentChangePercent: previousAveragePerDay > 0 ? Math.round(((averagePerDay - previousAveragePerDay) / previousAveragePerDay) * 100) : null,
  };
}

/** The same month and day in another year. February 29 becomes February 28 in a year without one. */
function sameDayInYear(isoDate, year) {
  const monthAndDay = isoDate.slice(5);
  if (monthAndDay === '02-29') return lastDayOfMonth(`${year}-02`);
  return `${year}-${monthAndDay}`;
}

/* -------------------------------------------------------------------------- */
/* Fun facts                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * A handful of plain sentences, each worked out from the numbers above. They're plain text with the
 * amounts written in ("$12.00"), so the page runs them through escapeHtmlMarkingAmounts.
 * A fact that doesn't apply (no purchases, too few visits…) is simply left out.
 */
function funFactsFor(database, review, { coveredFrom, coveredTo }) {
  const facts = [];

  const { mostVisited } = review;
  if (mostVisited && mostVisited.visits >= FEWEST_VISITS_FOR_A_FACT) {
    facts.push(`You went to ${mostVisited.merchant} ${mostVisited.visits} times, spending ${formatMoney(mostVisited.total)} there.`);
  }

  const { biggestPurchase } = review;
  if (biggestPurchase) {
    facts.push(`Your biggest purchase was ${formatMoney(spendingIn(biggestPurchase))} at ${biggestPurchase.merchant} on ${formatShortDate(biggestPurchase.date)}.`);
  }

  const { busiestWeekday } = review;
  if (busiestWeekday) {
    facts.push(`${busiestWeekday.name}s are your biggest spending day: about ${formatMoney(busiestWeekday.averagePerDay)} on an average one.`);
  }

  const { biggestMonth, quietestMonth } = review;
  if (biggestMonth) {
    facts.push(`${formatMonthName(biggestMonth.month)} was your biggest month, with ${formatMoney(biggestMonth.spent)} spent.`);
  }
  if (quietestMonth) {
    facts.push(`${formatMonthName(quietestMonth.month)} was your quietest, with ${formatMoney(quietestMonth.spent)}.`);
  }

  const priciestDay = priciestDayIn(database, { coveredFrom, coveredTo });
  if (priciestDay) {
    facts.push(`Your priciest day was ${formatShortDate(priciestDay.date)}, when you spent ${formatMoney(priciestDay.total)}.`);
  }

  if (review.quietDayCount > 0) {
    facts.push(`You went ${countOf(review.quietDayCount, 'day')} without buying anything.`);
  }

  if (review.purchaseCount > 0) {
    facts.push(`That’s ${countOf(review.purchaseCount, 'purchase')}, about ${formatMoney(review.averagePerDay)} a day.`);
  }

  const { subscriptions } = review;
  if (subscriptions.paidInYear > 0) {
    facts.push(`Subscriptions and other regular charges took ${formatMoney(subscriptions.paidInYear)} of it.`);
  }

  return facts;
}

/** The day with the most spending, or null when nothing was spent. */
function priciestDayIn(database, { coveredFrom, coveredTo }) {
  const priciest = pickBy(dailySpending(database, { from: coveredFrom, to: coveredTo }), (a, b) => a.total > b.total);
  return priciest && priciest.total > 0 ? priciest : null;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** The later of two calendar days. ISO dates sort as text, so a plain comparison works. */
function laterOf(firstDate, secondDate) {
  return firstDate > secondDate ? firstDate : secondDate;
}

function earlierOf(firstDate, secondDate) {
  return firstDate < secondDate ? firstDate : secondDate;
}

/**
 * The item that "beats" all the others, where isBetter(a, b) says whether a beats b. The first one wins a tie.
 * pickBy(months, (a, b) => a.spent > b.spent) is the month with the highest spending. Undefined for an empty list.
 */
function pickBy(items, isBetter) {
  let best;
  for (const item of items) {
    if (best === undefined || isBetter(item, best)) best = item;
  }
  return best;
}
