// "How much can I spend right now?" and "how long will it last?"

import { toIsoDate, todayIsoDate } from '../core/format.js';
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

/**
 * Money that left your bank accounts for purchases and card bills over the last `days` days.
 * Card charges count when you pay the card, not when you swipe, so nothing is counted twice.
 * Transfers between your own accounts, tuition and investing aren't counted at all.
 */
export function recentBurnRate(database, days = 30) {
  const end = todayIsoDate();
  const start = toIsoDate(new Date(Date.now() - (days - 1) * ONE_DAY_MS));

  let leftYourAccounts = 0;
  for (const transaction of database.transactions) {
    if (transaction.date < start || transaction.date > end) continue;
    const account = database.accounts.get(transaction.accountId);
    if (account && isCreditCard(account)) continue;

    for (const part of transaction.parts) {
      // One-time purchases left your account just like any other purchase.
      if (isSpendingKind(part.kind) || isOneTimeKind(part.kind)) leftYourAccounts += -part.amount;
      else if (part.kind === 'card_payment' && part.amount < 0) leftYourAccounts += -part.amount;
    }
  }

  const total = roundToCents(Math.max(leftYourAccounts, 0));
  return { total, perDay: roundToCents(total / days), days, start, end };
}
