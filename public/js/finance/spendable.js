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
 * Money that left your bank accounts for regular purchases and card bills over the last `days` days.
 * Card charges count when you pay the card, not when you swipe, so nothing is counted twice.
 * Transfers between your own accounts, tuition and investing aren't counted at all.
 *
 * One-time purchases are left out, so one big trip doesn't make the money look like it runs out in days:
 *   - one made straight from a bank account is simply not counted;
 *   - one put on the card is inside a later card payment, so that payment is reduced by the one-time money it
 *     paid off. See oneTimePaidByCardPayments for how the payments and the charges are matched up.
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
    // A cancelled (reversed) one never left your accounts.
    if (transaction.date < start || transaction.date > end || transaction.status === 'reversed') continue;
    const account = database.accounts.get(transaction.accountId);
    if (account && isCreditCard(account)) continue;

    for (const part of transaction.parts) {
      if (isOneTimeKind(part.kind)) bankOneTime += -part.amount;
      else if (isSpendingKind(part.kind)) regularPurchases += -part.amount;
      else if (part.kind === 'card_payment' && part.amount < 0) cardPayments += -part.amount;
    }
  }

  // Never more than the window's card payments, so the pace can't go below zero.
  const removedFromCardPayments = Math.min(oneTimePaidByCardPayments(database, start, end), cardPayments);
  const total = roundToCents(Math.max(regularPurchases + cardPayments - removedFromCardPayments, 0));
  const oneTime = roundToCents(Math.max(bankOneTime, 0) + removedFromCardPayments);
  return { total, oneTime, perDay: roundToCents(total / days), days, start, end };
}

/**
 * How much of the card payments made from `start` to `end` went to one-time card charges.
 *
 * A card payment pays the card's oldest charges first, regular and one-time alike, the way a statement does:
 * paying last month's bill pays last month's charges, not this week's flight. So each card's history is walked
 * in date order, from what was owed before its first itemized charge, keeping a queue of the charges not paid
 * yet. A charge joins the end of the queue (anything else that adds to what you owe, such as interest, is a
 * regular charge); a refund takes back the newest unpaid charge of its own kind (one-time or regular), and what
 * is left of it pays the oldest charges, as any other credit (such as a reward) does; a payment pays from the
 * front. What was owed then is dated the first day the screenshots cover, so a payment from before that day was
 * already taken off it and pays nothing here. The one-time money that the payments made inside the window reached is what's counted.
 * So a one-time charge still owed takes nothing off, and one a payment before the window paid isn't taken off
 * again. A payment bigger than the card's known charges pays charges the screenshots haven't shown yet, which
 * are regular. A payment that doesn't say which card it paid goes to the card the screenshots follow (or the
 * first card there is). On the same day, charges come first, then refunds and other credits, then payments.
 */
function oneTimePaidByCardPayments(database, start, end) {
  const cardIds = [...database.accounts.values()].filter(isCreditCard).map((account) => account.id);
  if (!cardIds.length) return 0;
  const followedCardId = database.card && cardIds.includes(database.card.accountId) ? database.card.accountId : null;
  const unnamedCardId = followedCardId ?? cardIds[0];

  // Oldest first, so the same day's charges keep their order (the list is newest first).
  const events = []; // { date, cardId, order, charge | refund | credit | payment, oneTime, inWindow }
  // What was owed before the first itemized charge: the oldest charge of all, and regular.
  if (followedCardId && database.card.openingOwed > 0) {
    events.push({ date: database.card.itemizedSince, cardId: followedCardId, order: -1, charge: database.card.openingOwed, oneTime: false });
  }
  for (const transaction of [...database.transactions].reverse()) {
    if (transaction.date > end || transaction.status === 'reversed') continue;
    const account = database.accounts.get(transaction.accountId);
    const onCard = Boolean(account && isCreditCard(account));
    const date = transaction.date;

    if (!onCard) {
      // A payment seen from the bank's side: money that left your accounts toward a card.
      for (const part of transaction.parts) {
        if (part.kind !== 'card_payment' || part.amount >= 0) continue;
        const paidCardId = cardIds.includes(transaction.counterpartyId) ? transaction.counterpartyId : unnamedCardId;
        events.push({ date, cardId: paidCardId, order: 2, payment: -part.amount, inWindow: date >= start });
      }
      continue;
    }

    const cardId = transaction.accountId;
    // A payment seen only from the card's side (its bank half isn't in the data) still pays the card, though
    // the money didn't leave your accounts, so it is never counted.
    const otherHalfIsHere = transaction.pairedId && database.transactionsById.has(transaction.pairedId);
    for (const part of transaction.parts) {
      const oneTime = isOneTimeKind(part.kind);
      if (oneTime || isSpendingKind(part.kind)) {
        if (part.amount < 0) events.push({ date, cardId, order: 0, charge: -part.amount, oneTime });
        else if (part.amount > 0) events.push({ date, cardId, order: 1, refund: part.amount, oneTime });
      } else if (part.kind === 'card_payment') {
        if (part.amount > 0 && !otherHalfIsHere) events.push({ date, cardId, order: 2, payment: part.amount, inWindow: false });
      } else if (part.kind !== 'void') {
        if (part.amount < 0) events.push({ date, cardId, order: 0, charge: -part.amount, oneTime: false });
        else if (part.amount > 0) events.push({ date, cardId, order: 1, credit: part.amount });
      }
    }
  }
  events.sort((a, b) => (a.date < b.date ? -1 : a.date > b.date ? 1 : a.order - b.order));

  // Each card's unpaid charges, oldest first: { amount, oneTime }.
  const unpaid = new Map(cardIds.map((cardId) => [cardId, []]));

  let oneTimePaidInWindow = 0;
  const payFromFront = (queue, amount, counted) => {
    let left = amount;
    while (left > 0 && queue.length) {
      const oldest = queue[0];
      const used = Math.min(oldest.amount, left);
      oldest.amount -= used;
      left -= used;
      if (counted && oldest.oneTime) oneTimePaidInWindow += used;
      if (oldest.amount <= 0) queue.shift();
    }
  };

  for (const event of events) {
    const queue = unpaid.get(event.cardId);
    if (event.charge != null) {
      queue.push({ amount: event.charge, oneTime: event.oneTime });
    } else if (event.refund != null) {
      // Take back the newest unpaid charge of the same kind first; anything left is a credit on the card.
      let left = event.refund;
      for (let index = queue.length - 1; index >= 0 && left > 0; index--) {
        if (queue[index].oneTime !== event.oneTime) continue;
        const used = Math.min(queue[index].amount, left);
        queue[index].amount -= used;
        left -= used;
      }
      for (let index = queue.length - 1; index >= 0; index--) if (queue[index].amount <= 0) queue.splice(index, 1);
      payFromFront(queue, left, false);
    } else if (event.credit != null) {
      payFromFront(queue, event.credit, false);
    } else {
      payFromFront(queue, event.payment, event.inWindow);
    }
  }
  return oneTimePaidInWindow;
}
