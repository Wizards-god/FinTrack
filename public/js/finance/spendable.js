// "How much can I spend right now?" and "how long will it last?"

import { addDays, toIsoDate, todayIsoDate } from '../core/format.js';
import { roundToCents, sumBy } from '../core/math.js';
import { isOneTimeKind, isSpendingKind } from './kinds.js';

const ONE_DAY_MS = 24 * 60 * 60 * 1000;

const isCreditCard = (account) => account.type === 'credit';

/** Cash in a bank account. The available balance, when the bank gives one, already has pending debits taken out. */
export const cashIn = (account) => account.available ?? account.balance;

/** What you owe on a card. Its balance is negative when you owe money, so flip it (and never below zero). */
export const amountOwed = (card) => Math.max(0, -card.balance);

/**
 * Spendable = cash across your bank accounts − what you owe on your cards.
 * Spend up to this and you can still pay every card off in full. Money already moved into
 * investments lives outside these accounts, so it never counts.
 */
export function spendableMoney(database) {
  const allAccounts = [...database.accounts.values()];
  const bankAccounts = allAccounts.filter((account) => !isCreditCard(account));
  const creditCards = allAccounts.filter(isCreditCard);

  const cash = roundToCents(sumBy(bankAccounts, cashIn));
  const owed = roundToCents(sumBy(creditCards, amountOwed));
  return { bankAccounts, creditCards, cash, owed, spendable: roundToCents(cash - owed) };
}

/** How far before the window a one-time card charge can sit and still be paid off inside it (a card bill covers about a month of charges). */
const CARD_CHARGE_LOOKBACK_DAYS = 35;

/**
 * Money that left your bank accounts for regular purchases and card bills over the last `days` days.
 * Card charges count when you pay the card, not when you swipe, so nothing is counted twice.
 * Transfers between your own accounts, tuition and investing aren't counted at all.
 *
 * One-time purchases are left out, so one big trip doesn't make the money look like it runs out in days:
 *   - one made straight from a bank account is simply not counted;
 *   - one put on the card is inside a later card payment, so that payment is reduced by the one-time money it
 *     paid off. See oneTimePaidOffByCardPayments for how the payments and the charges are matched up.
 *
 * `oneTime` is the one-time money actually taken out of the count, for the "not counting $X one-time" note.
 */
export function recentBurnRate(database, days = 30) {
  const end = todayIsoDate();
  const start = toIsoDate(new Date(Date.now() - (days - 1) * ONE_DAY_MS));

  let regularPurchases = 0; // bank purchases, one-time ones left out
  let cardPayments = 0;
  let bankOneTime = 0;
  for (const transaction of database.transactions) {
    if (transaction.date < start || transaction.date > end) continue;
    const account = database.accounts.get(transaction.accountId);
    if (account && isCreditCard(account)) continue;

    for (const part of transaction.parts) {
      if (isOneTimeKind(part.kind)) bankOneTime += -part.amount;
      else if (isSpendingKind(part.kind)) regularPurchases += -part.amount;
      else if (part.kind === 'card_payment' && part.amount < 0) cardPayments += -part.amount;
    }
  }

  // Never more than the window's card payments, so the pace can't go below zero.
  const removedFromCardPayments = Math.min(oneTimePaidOffByCardPayments(database, start, end), cardPayments);
  const total = roundToCents(Math.max(regularPurchases + cardPayments - removedFromCardPayments, 0));
  const oneTime = roundToCents(Math.max(bankOneTime, 0) + removedFromCardPayments);
  return { total, oneTime, perDay: roundToCents(total / days), days, start, end };
}

/**
 * How much of the card payments made from `start` to `end` went to one-time card charges.
 *
 * Each card's one-time money still owed is followed day by day: a one-time charge adds to it, a refund of one
 * takes off (never below zero), and each payment to the card uses it up first, as far as the payment goes.
 * Only what the payments inside the window use up is counted. So:
 *   - a one-time charge made after the last payment isn't paid yet (it is in what you owe on the card), and
 *     takes nothing off;
 *   - a payment made before the window uses up the one-time charges it paid, so they aren't taken off again;
 *   - one card's one-time charges never reduce a payment to another card.
 * The charges looked at start 35 days before the window, so a payment early in the window that covers last
 * month's one-time charge is reduced too. A payment that doesn't say which card it paid can use up any card's.
 * On the same day, charges come first (a payment that day may well include them), then refunds (so a refund
 * always finds its charge, whatever the times), then payments that name their card, then payments that don't.
 */
/** Where an event goes among the same day's: charges, refunds, payments to a named card, then other payments. */
function sameDayOrder(event) {
  if (event.payment == null) return event.oneTime >= 0 ? 0 : 1;
  return event.cardId != null ? 2 : 3;
}

function oneTimePaidOffByCardPayments(database, start, end) {
  const from = addDays(start, -CARD_CHARGE_LOOKBACK_DAYS);
  const events = []; // { date, cardId, oneTime } for charges and refunds, { date, cardId, payment } for payments
  for (const transaction of database.transactions) {
    if (transaction.date < from || transaction.date > end) continue;
    const account = database.accounts.get(transaction.accountId);
    const onCard = Boolean(account && isCreditCard(account));

    for (const part of transaction.parts) {
      if (onCard && isOneTimeKind(part.kind)) {
        events.push({ date: transaction.date, cardId: transaction.accountId, oneTime: -part.amount });
      } else if (!onCard && part.kind === 'card_payment' && part.amount < 0) {
        const paidCard = database.accounts.get(transaction.counterpartyId);
        const cardId = paidCard && isCreditCard(paidCard) ? transaction.counterpartyId : null;
        events.push({ date: transaction.date, cardId, payment: -part.amount });
      }
    }
  }
  events.sort((a, b) => (a.date < b.date ? -1 : a.date > b.date ? 1 : sameDayOrder(a) - sameDayOrder(b)));

  const stillOwed = new Map(); // card id → one-time money on it not yet paid off
  let paidOffInWindow = 0;
  for (const event of events) {
    if (event.payment == null) {
      stillOwed.set(event.cardId, Math.max((stillOwed.get(event.cardId) ?? 0) + event.oneTime, 0));
      continue;
    }
    let left = event.payment;
    for (const [cardId, owed] of stillOwed) {
      if (left <= 0) break;
      if (event.cardId != null && cardId !== event.cardId) continue;
      const used = Math.min(owed, left);
      stillOwed.set(cardId, owed - used);
      left -= used;
      if (event.date >= start) paidOffInWindow += used;
    }
  }
  return paidOffInWindow;
}
