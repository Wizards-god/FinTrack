// Unusual activity worth a second look: a purchase far bigger than usual, a charge that looks doubled,
// and a category running well ahead of its normal pace this month. Each comes with one plain sentence
// saying why, and an id that stays the same across reloads, so a dismissed item stays dismissed.

import { addDays, countOf, daysBetween, daysInMonth, formatMoney, formatMonthName, formatShortDate } from '../core/format.js';
import { groupBy, median, roundToCents, sumBy } from '../core/math.js';
import { isSpendingKind } from './kinds.js';
import { findRecurring } from './recurring.js';
import { firstTransactionDate, housingIn, merchantKey, oneTimeIn, purchasesUpTo, referenceDate, spendingIn } from './spending.js';
import { summarizeTransactions } from './totals.js';

/** How far back unusual activity looks, today included. Insights, Review and the nav badge all use it. */
export const UNUSUAL_WINDOW_DAYS = 60;

/* Unusually large purchases */
const LARGE_PURCHASE_MINIMUM = 25; // under $25 nothing is worth flagging, however unusual for the place
const LARGE_PURCHASE_MULTIPLE = 3; // at least 3× the usual purchase
const MERCHANT_HISTORY_NEEDED = 3; // other charges at the merchant before its "usual" means anything
const CATEGORY_HISTORY_NEEDED = 5; // other charges in the category, used when the merchant is new or rare

/* Possible duplicates */
const DUPLICATE_WITHIN_DAYS = 3; // a second charge can post a day or two after the first
const DUPLICATE_MINIMUM = 5; // two $2 bus fares in a row are normal, and a doubled $2 isn't worth your time
// When the same amount turns up 3 or more other times at a merchant, usually only days apart, it's just
// that place's price (a laundry reload, the usual lunch special), and buying it two days running is normal.
// A bill that comes once a month or once a year is different: two of those within 3 days is the classic
// double charge, so it's still reported.
const ROUTINE_PRICE_REPEATS = 3;
const ROUTINE_PRICE_TYPICAL_GAP_DAYS = 7; // "usually days apart": the median gap between charges is a week or less

/* Categories running high */
const SURGE_MULTIPLE = 2; // at least twice the usual spending by this day of the month…
const SURGE_MINIMUM_EXTRA = 30; // …and at least $30 more than usual, so small categories don't cry wolf
const SURGE_MONTHS_NEEDED = 2; // the category needs spending in 2+ earlier months before we know its usual
const SURGE_MONTHS_AVERAGED = 6; // "usual" is the average of (up to) the last 6 complete months
// Nothing is judged in the first week of a month. Shopping comes in lumps (one grocery run is a quarter of
// a month's groceries), so on the 2nd a single ordinary purchase already looks like "4× the usual by now".
const SURGE_EARLIEST_DAY = 8;

/**
 * Everything unusual in the last `lookbackDays` days (today included), newest first:
 *   [{ id, type: 'large' | 'duplicate' | 'surge', title, message, date, amount, category, transactionIds }]
 *
 * Only spending counts (one-time purchases and housing set apart are left out, except from the duplicate check). Ids look like 'large:<transaction id>', 'duplicate:<id>:<id>' or
 * 'surge:2026-10:Entertainment', and never change when the data reloads.
 * Example message: "$189.00 at Campus Bookstore, about 6× the $31.22 you usually spend there."
 *
 * Each purchase is explained once, by the most specific item:
 *   1. Duplicates, and purchases that are large for their own merchant, come first.
 *   2. A category only counts as running high if it still does without those purchases
 *      (otherwise one big purchase would show up twice). Regular bills are left out of that check too.
 *   3. A purchase at a new merchant, judged against its whole category, is left out when it's a regular
 *      bill (the recurring list covers it), or when it's part of a category running high this month (the
 *      category item covers it, and names it when it's most of the total). Category items only cover
 *      the current month, so from the 1st of the next month such a purchase shows up on its own.
 */
export function findAnomalies(database, { today = referenceDate(database), lookbackDays = UNUSUAL_WINDOW_DAYS } = {}) {
  const firstDayShown = addDays(today, -(lookbackDays - 1));
  const isInWindow = (date) => date >= firstDayShown && date <= today;
  const charges = purchasesUpTo(database, today);

  // Duplicates also look at one-time purchases and housing (a flight or the rent charged twice matters); the other checks don't.
  const chargesWithOneTime = purchasesUpTo(database, today, { includeOneTime: true, includeHousing: true });
  const duplicates = possibleDuplicates(chargesWithOneTime, isInWindow, refundedPurchaseIds(database));
  const largePurchases = unusuallyLargePurchases(charges, isInWindow);
  const largeForTheirMerchant = largePurchases.filter((found) => found.comparedWith === 'merchant').map((found) => found.anomaly);
  const largeForTheirCategory = largePurchases.filter((found) => found.comparedWith === 'category').map((found) => found.anomaly);

  const alreadyExplained = new Set([
    ...duplicates.map((anomaly) => anomaly.transactionIds[1]), // the second (extra) charge of each pair
    ...largeForTheirMerchant.map((anomaly) => anomaly.transactionIds[0]),
  ]);
  const regularBills = new Set(findRecurring(database, { today }).flatMap((item) => item.transactionIds));
  const surges = categorySurges(database, today, { regularBills, alreadyExplained, isInWindow });
  const partOfASurge = new Set(surges.flatMap((anomaly) => anomaly.transactionIds));

  const anomalies = [
    ...duplicates,
    ...largeForTheirMerchant,
    ...surges,
    // Judged against its category, a purchase is left out when something more specific covers it.
    ...largeForTheirCategory.filter((anomaly) => {
      const id = anomaly.transactionIds[0];
      return !regularBills.has(id) && !partOfASurge.has(id);
    }),
  ];
  return anomalies.sort(newestFirst);
}

/**
 * Ids of the purchases a refund has paid back. The sync links a refund to the charge it returns (its
 * pairedId), so a return followed by a re-buy at the same price isn't a double charge.
 */
function refundedPurchaseIds(database) {
  const refunded = new Set();
  for (const transaction of database.transactions) {
    const isRefund = spendingIn(transaction) + oneTimeIn(transaction) + housingIn(transaction) < 0;
    if (isRefund && transaction.pairedId) refunded.add(transaction.pairedId);
  }
  return refunded;
}

/* -------------------------------------------------------------------------- */
/* Unusually large                                                            */
/* -------------------------------------------------------------------------- */

/**
 * Purchases of $25 or more that cost at least 3× the usual.
 *
 * "Usual" is the median of the merchant's other charges, when it has at least 3. For a new or rare
 * merchant there's nothing to compare with, so it's the median purchase in the same category instead
 * (at least 5 others needed). The median rather than the average, so one earlier splurge doesn't hide
 * the next one.
 *
 * Returns [{ anomaly, comparedWith: 'merchant' | 'category' }]; findAnomalies treats the two differently.
 */
function unusuallyLargePurchases(charges, isInWindow) {
  const chargesAtMerchant = groupBy(charges, (charge) => merchantKey(charge.transaction.merchant));
  const chargesInCategory = groupBy(charges, (charge) => charge.transaction.category);
  const found = [];

  for (const charge of charges) {
    const { transaction, amount } = charge;
    if (!isInWindow(transaction.date) || amount < LARGE_PURCHASE_MINIMUM) continue;

    const otherAmountsAtMerchant = amountsExcept(chargesAtMerchant.get(merchantKey(transaction.merchant)), charge);
    const otherAmountsInCategory = amountsExcept(chargesInCategory.get(transaction.category), charge);

    const howMuch = `${formatMoney(amount)} at ${transaction.merchant}`;

    if (otherAmountsAtMerchant.length >= MERCHANT_HISTORY_NEEDED) {
      // The merchant has a history of its own: judge the purchase against that, and only that.
      const usual = median(otherAmountsAtMerchant);
      if (amount >= usual * LARGE_PURCHASE_MULTIPLE) {
        const message = `${howMuch}, about ${timesText(amount / usual)} the ${formatMoney(usual)} you usually spend there.`;
        found.push({ comparedWith: 'merchant', anomaly: largeAnomaly(transaction, amount, message) });
      }
    } else if (otherAmountsInCategory.length >= CATEGORY_HISTORY_NEEDED) {
      const usual = median(otherAmountsInCategory);
      if (amount >= usual * LARGE_PURCHASE_MULTIPLE) {
        const message = `${howMuch}, about ${timesText(amount / usual)} your usual ${transaction.category} purchase of ${formatMoney(usual)}.`;
        found.push({ comparedWith: 'category', anomaly: largeAnomaly(transaction, amount, message) });
      }
    }
  }

  return found;
}

/** The amounts of every charge in the list except `leftOut`. */
function amountsExcept(charges, leftOut) {
  return charges.filter((charge) => charge !== leftOut).map((charge) => charge.amount);
}

function largeAnomaly(transaction, amount, message) {
  return {
    id: `large:${transaction.id}`,
    type: 'large',
    title: 'Unusually large',
    message,
    date: transaction.date,
    amount: roundToCents(amount),
    category: transaction.category,
    transactionIds: [transaction.id],
  };
}

/* -------------------------------------------------------------------------- */
/* Possible duplicates                                                        */
/* -------------------------------------------------------------------------- */

/**
 * Two charges of $5 or more at the same merchant for exactly the same amount, at most 3 days apart.
 * Refunds and cancelled charges never count (they aren't purchases), nor do two transactions the sync
 * already linked to each other, nor a charge a refund has paid back, nor a price you pay there every
 * few days. When three identical charges come close together, each neighbouring pair is reported.
 */
function possibleDuplicates(charges, isInWindow, refundedIds) {
  // Grouped by merchant and amount in cents ("pizza palace|1840"), so only exact matches share a group.
  const sameMerchantAndAmount = groupBy(charges, (charge) => `${merchantKey(charge.transaction.merchant)}|${Math.round(charge.amount * 100)}`);
  const found = [];

  for (const group of sameMerchantAndAmount.values()) {
    if (group.length < 2 || group[0].amount < DUPLICATE_MINIMUM) continue;
    if (isRoutinePrice(group)) continue;

    // Each group is oldest first (charges are), so neighbours in the list are neighbours in time.
    for (let index = 1; index < group.length; index++) {
      const first = group[index - 1].transaction;
      const second = group[index].transaction;
      const areLinked = first.pairedId === second.id || second.pairedId === first.id;
      const wasRefunded = refundedIds.has(first.id) || refundedIds.has(second.id); // returned and bought again, or already put right
      const areClose = daysBetween(first.date, second.date) <= DUPLICATE_WITHIN_DAYS;
      if (areLinked || wasRefunded || !areClose || !isInWindow(second.date)) continue;

      found.push(duplicateAnomaly(first, second, group[index].amount));
    }
  }

  return found;
}

/**
 * True when this exact amount is just what the merchant usually charges, and you buy it often: it turns
 * up 3 or more other times, and the usual (median) gap from one charge to the next is a week or less.
 * A monthly $14.99 subscription fails the second test, so a second $14.99 two days later is still reported.
 */
function isRoutinePrice(group) {
  const otherTimesThisAmountAppears = group.length - 2;
  if (otherTimesThisAmountAppears < ROUTINE_PRICE_REPEATS) return false;

  // The group is oldest first, so neighbours in the list are neighbours in time.
  const daysBetweenCharges = [];
  for (let index = 1; index < group.length; index++) {
    daysBetweenCharges.push(daysBetween(group[index - 1].transaction.date, group[index].transaction.date));
  }
  return median(daysBetweenCharges) <= ROUTINE_PRICE_TYPICAL_GAP_DAYS;
}

function duplicateAnomaly(first, second, amount) {
  // The id uses the two ids in sorted order, so it never depends on which one happens to load first.
  const [lowerId, higherId] = [first.id, second.id].sort();

  let when;
  if (first.date !== second.date) {
    when = `on ${formatShortDate(first.date)} and ${formatShortDate(second.date)}`;
  } else if (first.time && second.time) {
    when = `on ${formatShortDate(second.date)}, ${timeApartText(first.time, second.time)}`;
  } else {
    when = `on ${formatShortDate(second.date)}`;
  }

  return {
    id: `duplicate:${lowerId}:${higherId}`,
    type: 'duplicate',
    title: 'Possible duplicate',
    message: `Two ${formatMoney(amount)} charges at ${second.merchant} ${when}, so you may have been charged twice.`,
    date: second.date,
    amount: roundToCents(amount),
    category: second.category,
    transactionIds: [first.id, second.id], // oldest first: the second one is the possible extra
  };
}

/** "19:02" and "19:04" → "2 minutes apart"; "09:10" and "13:40" → "5 hours apart". */
function timeApartText(firstTime, secondTime) {
  const minutesApart = Math.abs(minutesIntoDay(secondTime) - minutesIntoDay(firstTime));
  if (minutesApart === 0) return 'at the same minute';
  if (minutesApart < 60) return `${countOf(minutesApart, 'minute')} apart`;
  return `${countOf(Math.round(minutesApart / 60), 'hour')} apart`;
}

/** "13:39" → 819 */
function minutesIntoDay(time) {
  const [hours, minutes] = time.split(':').map(Number);
  return hours * 60 + minutes;
}

/* -------------------------------------------------------------------------- */
/* Categories running high                                                    */
/* -------------------------------------------------------------------------- */

/**
 * Categories running well ahead of usual in the month that contains `today`.
 *
 * "Usual by now" is the category's average monthly spending over the last few complete months, scaled
 * to how far into this month we are: on the 16th of a 31-day month, 16/31 of a usual month. A category
 * is running high when this month so far is at least 2× that and at least $30 more. Nothing is judged
 * before the 8th: until a full week has gone by, one ordinary purchase is enough to look "ahead of pace".
 * A month where refunds outweighed purchases counts as $0.
 *
 * Two kinds of purchase are left out of that check:
 *   - regular bills (the ones findRecurring found), this month and in the earlier months alike. They
 *     arrive on fixed days, so a bill paid on the 5th would make its category look far "ahead of pace"
 *     on the 6th. The recurring list covers them instead.
 *   - purchases in `alreadyExplained` (reported on their own), so one big purchase doesn't also make its
 *     whole category look high. The message still counts these, so its total is what you really spent.
 */
function categorySurges(database, today, { regularBills, alreadyExplained, isInWindow }) {
  const month = today.slice(0, 7);
  const dayOfMonth = Number(today.slice(8));
  if (dayOfMonth < SURGE_EARLIEST_DAY) return []; // too early to tell a surge from one ordinary purchase
  const shareOfMonthGone = dayOfMonth / daysInMonth(month);
  const isEverydaySpending = (transaction) => !regularBills.has(transaction.id);

  const earlierMonths = completeMonthsBefore(database, month).slice(-SURGE_MONTHS_AVERAGED);
  if (earlierMonths.length < SURGE_MONTHS_NEEDED) return [];
  const spentByCategoryEachMonth = earlierMonths.map((earlierMonth) => {
    const everydayThatMonth = database.transactions.filter((transaction) => transaction.month === earlierMonth && isEverydaySpending(transaction));
    return summarizeTransactions(database, everydayThatMonth).spentByCategory;
  });

  const thisMonthSoFar = database.transactions.filter((transaction) => transaction.month === month && transaction.date <= today);
  const everydaySoFar = thisMonthSoFar.filter(isEverydaySpending);
  const notYetExplained = everydaySoFar.filter((transaction) => !alreadyExplained.has(transaction.id));
  const spentSoFar = summarizeTransactions(database, everydaySoFar).spentByCategory;
  const spentSoFarNotYetExplained = summarizeTransactions(database, notYetExplained).spentByCategory;
  const spentSoFarWithBills = summarizeTransactions(database, thisMonthSoFar).spentByCategory;

  const found = [];
  for (const [category, spent] of spentSoFar) {
    // A month where refunds outweighed purchases counts as $0, not less. Otherwise refunds for things bought
    // before the history began could push "usual" to zero or below, and nothing compares with that.
    const spentEachEarlierMonth = spentByCategoryEachMonth.map((spentByCategory) => Math.max(0, roundToCents(spentByCategory.get(category) || 0)));
    const monthsWithSpending = spentEachEarlierMonth.filter((amount) => amount > 0).length;
    if (monthsWithSpending < SURGE_MONTHS_NEEDED) continue;

    const usualMonth = sumBy(spentEachEarlierMonth) / spentEachEarlierMonth.length; // months with $0 count too
    const usualByNow = usualMonth * shareOfMonthGone;
    const unexplained = spentSoFarNotYetExplained.get(category) || 0;
    const isRunningHigh = unexplained >= usualByNow * SURGE_MULTIPLE && unexplained - usualByNow >= SURGE_MINIMUM_EXTRA;
    if (!isRunningHigh) continue;

    const billsLeftOut = (spentSoFarWithBills.get(category) || 0) - spent > 0.004;
    const surge = surgeAnomaly({ month, dayOfMonth, category, spent, usualByNow, billsLeftOut, transactions: everydaySoFar });
    if (isInWindow(surge.date)) found.push(surge);
  }

  return found;
}

/**
 * Months before `month` that the history covers from the 1st. The first month of data usually starts
 * partway through (the history began on the 3rd, say), and counting it would make "usual" look too low.
 */
function completeMonthsBefore(database, month) {
  const historyStart = firstTransactionDate(database);
  if (!historyStart) return [];
  return database.months.filter((earlierMonth) => earlierMonth < month && `${earlierMonth}-01` >= historyStart);
}

/**
 * The item for one category running high, e.g. "$103.05 on Entertainment so far in October (mostly
 * $85.00 at Ticket Hub), about 4× the $25.39 you usually spend by day 16."
 */
function surgeAnomaly({ month, dayOfMonth, category, spent, usualByNow, billsLeftOut, transactions }) {
  // This month's purchases in the category (newest first, like database.transactions) and the biggest one.
  const inCategory = transactions.filter((transaction) => spentInCategory(transaction, category) > 0);
  let biggest = null;
  let biggestAmount = 0;
  for (const transaction of inCategory) {
    const amount = spentInCategory(transaction, category);
    if (amount > biggestAmount) {
      biggest = transaction;
      biggestAmount = amount;
    }
  }

  // Side notes in brackets: the biggest purchase when it's at least half of the total (then it's the
  // story), and a reminder when regular bills were left out (so the total won't match the category's).
  const sideNotes = [];
  if (biggest && inCategory.length === 1) sideNotes.push(`all at ${biggest.merchant}`);
  else if (biggest && biggestAmount >= spent / 2) sideNotes.push(`mostly ${formatMoney(biggestAmount)} at ${biggest.merchant}`);
  if (billsLeftOut) sideNotes.push('not counting regular bills');
  const inBrackets = sideNotes.length ? ` (${sideNotes.join('; ')})` : '';
  const byWhen = dayOfMonth === daysInMonth(month) ? 'in a whole month' : `by day ${dayOfMonth}`;

  return {
    id: `surge:${month}:${category}`,
    type: 'surge',
    title: 'Category running high',
    message: `${formatMoney(spent)} on ${category} so far in ${formatMonthName(month)}${inBrackets}, `
      + `about ${timesText(spent / usualByNow)} the ${formatMoney(usualByNow)} you usually spend ${byWhen}.`,
    date: inCategory[0]?.date || `${month}-01`,
    amount: roundToCents(spent),
    category,
    transactionIds: inCategory.map((transaction) => transaction.id),
  };
}

/** How much of one transaction was spending in this category (a split can spread across categories). */
function spentInCategory(transaction, category) {
  let spent = 0;
  for (const part of transaction.parts) {
    if (part.category === category && isSpendingKind(part.kind)) spent += -part.amount; // charges are negative, so flip
  }
  return spent;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** Newest first; items on the same day keep a fixed order (by id), so the list doesn't shuffle between reloads. */
function newestFirst(a, b) {
  if (a.date !== b.date) return a.date < b.date ? 1 : -1;
  return a.id.localeCompare(b.id);
}

/** 5.7 → "6×". Rounded, because "about 5.7×" is more precise than anyone needs. */
function timesText(ratio) {
  return `${Math.round(ratio)}×`;
}
