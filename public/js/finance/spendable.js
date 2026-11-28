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
 *   - one put on the card is inside the card payments, so those payments are reduced by the one-time card
 *     money (charges minus refunds), never by more than the card payments of the window, and never below zero.
 *     A one-time charge that isn't paid yet is already in what you owe on the card, so nothing is left to remove.
 * The card charges looked at start 35 days before the window, so a payment early in the window that covers
 * last month's one-time charge is reduced too.
 *
 * `oneTime` is the one-time money actually taken out of the count, for the "not counting $X one-time" note.
 */
export function recentBurnRate(database, days = 30) {
  const end = todayIsoDate();
  const start = toIsoDate(new Date(Date.now() - (days - 1) * ONE_DAY_MS));
  const cardChargesFrom = addDays(start, -CARD_CHARGE_LOOKBACK_DAYS);

  let regularPurchases = 0; // bank purchases, one-time ones left out
  let cardPayments = 0;
  let bankOneTime = 0;
  let cardOneTime = 0; // one-time charges (minus refunds) on the card, from 35 days before the window
  for (const transaction of database.transactions) {
    if (transaction.date > end) continue;
    const account = database.accounts.get(transaction.accountId);
    const onCard = Boolean(account && isCreditCard(account));
    const inWindow = transaction.date >= start;

    for (const part of transaction.parts) {
      if (isOneTimeKind(part.kind)) {
        if (onCard && transaction.date >= cardChargesFrom) cardOneTime += -part.amount;
        else if (!onCard && inWindow) bankOneTime += -part.amount;
      } else if (!onCard && inWindow) {
        if (isSpendingKind(part.kind)) regularPurchases += -part.amount;
        else if (part.kind === 'card_payment' && part.amount < 0) cardPayments += -part.amount;
      }
    }
  }

  const removedFromCardPayments = Math.min(Math.max(cardOneTime, 0), cardPayments);
  const total = roundToCents(Math.max(regularPurchases + cardPayments - removedFromCardPayments, 0));
  const oneTime = roundToCents(Math.max(bankOneTime, 0) + removedFromCardPayments);
  return { total, oneTime, perDay: roundToCents(total / days), days, start, end };
}
