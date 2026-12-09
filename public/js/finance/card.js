// The credit card has no bank feed, so its history comes from your screenshots. This checks how
// much of what went on the card the screenshots have itemized so far.
//
// The idea: what you owe now = (everything charged) − (everything paid or credited).
// Turn it around and the payments plus what you still owe tell you what must have been charged,
// whether or not a screenshot has shown each charge yet.

import { roundToCents } from '../core/math.js';
import { isHousingKind, isOneTimeKind, isSpendingKind } from './kinds.js';

export function cardCoverage(database) {
  const card = database.card;
  if (!card) return null;
  const cardId = card.accountId;

  let paid = 0; // payments into the card
  let otherCredits = 0; // things that changed the balance without being a purchase or a payment, e.g. rewards
  let itemized = 0; // charges minus refunds that screenshots have shown

  for (const transaction of database.transactions) {
    // A payment seen from the bank's side: money left a bank account toward the card.
    const isBankSidePayment = transaction.kind === 'card_payment' && transaction.counterpartyId === cardId
      && transaction.accountId !== cardId && transaction.amount < 0;
    if (isBankSidePayment) paid += -transaction.amount;

    if (transaction.accountId !== cardId) continue;

    // A payment seen only from the card's side (its bank half isn't in the data), so it isn't counted above.
    const otherHalfIsHere = transaction.pairedId && database.transactionsById.has(transaction.pairedId);
    if (transaction.kind === 'card_payment' && transaction.amount > 0 && !otherHalfIsHere) paid += transaction.amount;

    for (const part of transaction.parts) {
      // One-time and set-apart housing purchases are still charges on the card, so they count here even though they're not regular spending.
      if (isSpendingKind(part.kind) || isOneTimeKind(part.kind) || isHousingKind(part.kind)) itemized += -part.amount;
      else if (part.kind !== 'card_payment') otherCredits += part.amount;
    }
  }

  const latestSnapshot = card.snapshots[card.snapshots.length - 1] || null;
  const owedNow = latestSnapshot ? latestSnapshot.owed : Math.abs(database.accounts.get(cardId)?.balance || 0);
  const mustHaveBeenCharged = roundToCents(paid + otherCredits + owedNow - card.openingOwed);

  return {
    paid: roundToCents(paid),
    otherCredits: roundToCents(otherCredits),
    owed: owedNow,
    mustHaveBeenCharged,
    itemized: roundToCents(itemized),
    notItemizedYet: roundToCents(Math.max(0, mustHaveBeenCharged - itemized)),
    latestSnapshot,
  };
}
