// Rent and other housing payments that are coming, worked out from history alone (nothing to set up).
//
// They only matter while housing is set apart from regular spending (see kinds.js). Then the daily pace
// leaves rent out, so "how long it lasts" and the 30-day forecast add rent back as a dip on each due day.
// When housing counts as regular spending, rent is already inside the pace and there is nothing to add.

import { addDays, formatOrdinal } from '../core/format.js';
import { addCalendarMonths, findRecurring } from './recurring.js';
import { HOUSING_CATEGORY, isHousingKind } from './kinds.js';
import { housingIn, merchantKey } from './spending.js';

// With no recurring Housing charge found, the newest Housing payment in this many days is taken as the rent
// (a bit over two months, so a payment that is a little late is still seen).
const LATEST_PAYMENT_WITHIN_DAYS = 62;

/**
 * The housing payments to expect, as [{ merchant, amount, cadence, nextDate, dueDay, isGuess }] (amount in positive
 * dollars; cadence as in recurring.js; dueDay is the day of the month a monthly or yearly one is due; isGuess is
 * true for the fallback below, which findRecurring knows nothing about).
 *
 * First choice is what findRecurring found in the Housing category: its next date, rhythm and latest amount.
 * One that has lapsed (stopped coming) is not expected. When the newest Housing payment of the last two months
 * belongs to none of those (say a first rent next to a weekly laundry card), it is assumed to repeat monthly on
 * the same day of the month, at the same amount, and is added. No Housing history gives none. Always none when housing counts as regular spending.
 * Pass `recurring` (findRecurring's list) when the caller has it already.
 */
export function housingPayments(database, { today, recurring = findRecurring(database, { today }) }) {
  if (database.housingIsRegular) return [];

  const found = recurring.filter((item) => item.category === HOUSING_CATEGORY);
  const expected = found.filter((item) => !item.isLapsed).map((item) => ({
    merchant: item.merchant,
    amount: item.latestAmount,
    cadence: item.cadence,
    nextDate: item.nextDate,
    isGuess: false,
    // A due day past a short month's end lands on its last day (Jan 31 → Feb 28), so the larger of the two days is the real one.
    dueDay: Math.max(Number(item.lastDate.slice(8)), Number(item.nextDate.slice(8))),
  }));

  // A lapsed item still covers its payments: a rent that stopped must not be brought back as a guess.
  const isCovered = (transaction) => found.some((item) => item.transactionIds.includes(transaction.id) || item.key === merchantKey(transaction.merchant));
  const latest = latestHousingPayment(database, today, isCovered);
  if (!latest) return expected;

  const dueDay = Number(latest.date.slice(8));
  let nextDate = latest.date;
  for (let step = 1; nextDate <= today; step++) nextDate = addCalendarMonths(latest.date, step, dueDay);
  return [...expected, { merchant: latest.merchant, amount: latest.amount, cadence: 'monthly', nextDate, dueDay, isGuess: true }];
}

/**
 * The newest Housing payment (a charge, not a refund) within LATEST_PAYMENT_WITHIN_DAYS before `today`, or null.
 * Payments that `isCovered` says findRecurring already accounts for are passed over, and so are splits: a part of a
 * purchase that went partly to something else (a mover's bill) is not a rent.
 */
function latestHousingPayment(database, today, isCovered) {
  const oldestDay = addDays(today, -LATEST_PAYMENT_WITHIN_DAYS);
  // database.transactions is newest first, so the first match is the newest.
  for (const transaction of database.transactions) {
    if (transaction.date > today || transaction.date < oldestDay || transaction.status === 'reversed' || isCovered(transaction)) continue;
    if (!transaction.parts.every((part) => isHousingKind(part.kind))) continue;
    const amount = housingIn(transaction);
    if (amount > 0) return { date: transaction.date, merchant: transaction.merchant, amount };
  }
  return null;
}

/**
 * The days one payment lands on from tomorrow through `lastDay`, soonest first. A first date that has already passed
 * (a payment that is late but not lapsed) is placed tomorrow, the cautious guess for money going out.
 */
export function housingPaymentDates(payment, today, lastDay) {
  const tomorrow = addDays(today, 1);
  const dates = [];
  for (let step = 0; step < 400; step++) { // the cap only guards against a cadence we don't know
    const date = paymentDate(payment, step);
    if (date > lastDay) break;
    if (date >= tomorrow) { if (date !== dates[dates.length - 1]) dates.push(date); } // a late weekly payment moved to tomorrow must not land twice
    else if (step === 0) dates.push(tomorrow);
    if (payment.cadence === 'yearly' && dates.length) break;
  }
  return dates;
}

/** The `step`-th date of a payment after its next one (step 0 is its next date). */
function paymentDate(payment, step) {
  if (payment.cadence === 'weekly') return addDays(payment.nextDate, 7 * step);
  if (payment.cadence === 'every 2 weeks') return addDays(payment.nextDate, 14 * step);
  if (payment.cadence === 'monthly') return addCalendarMonths(payment.nextDate, step, payment.dueDay);
  return addCalendarMonths(payment.nextDate, 12 * step, payment.dueDay); // yearly
}

/**
 * Says what was counted, in plain words: "rent of $1,200.00 on the 1st of each month". Several payments, or ones
 * that aren't monthly, read "housing payments of $6.00 every week and …". `formatAmount` turns dollars into text,
 * so the screen can mark each amount for "Hide amounts".
 */
export function describeHousingPayments(payments, formatAmount) {
  const isOneMonthlyRent = payments.length === 1 && payments[0].cadence === 'monthly';
  const parts = payments.map((payment) => `${formatAmount(payment.amount)} ${whenText(payment)}`);
  return `${isOneMonthlyRent ? 'rent' : 'housing payments'} of ${parts.join(' and ')}`;
}

function whenText(payment) {
  if (payment.cadence === 'monthly') return `on the ${formatOrdinal(payment.dueDay)} of each month`;
  if (payment.cadence === 'weekly') return 'every week';
  if (payment.cadence === 'every 2 weeks') return 'every 2 weeks';
  return 'once a year';
}
