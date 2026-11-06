// Money moving between your own accounts: transfers, card payments and investing.

import { roundToCents } from '../core/math.js';

/** Kinds that only move your own money from one place to another: between accounts, onto the card, into investments. */
export const MOVE_KINDS = new Set(['transfer', 'card_payment', 'invest']);

/**
 * Groups moves by route (from → to), e.g. "Chase Checking → Zolve Credit Card, 3 times, $461".
 * A transfer appears twice in the data, once in each account. When both halves are present,
 * only the outgoing half is counted, so every move counts once.
 */
export function movesBetweenAccounts(database, transactions) {
  const movesByRoute = new Map();

  for (const transaction of transactions) {
    if (!MOVE_KINDS.has(transaction.kind) || !transaction.counterpartyId) continue;

    const otherHalfIsHere = transaction.pairedId && database.transactionsById.has(transaction.pairedId);
    if (otherHalfIsHere && transaction.amount > 0) continue;

    const leftThisAccount = transaction.amount < 0;
    const from = leftThisAccount ? transaction.accountId : transaction.counterpartyId;
    const to = leftThisAccount ? transaction.counterpartyId : transaction.accountId;

    const route = `${from}>${to}`;
    const move = movesByRoute.get(route) || { from, to, kind: transaction.kind, total: 0, count: 0, lastDate: transaction.date };
    move.total = roundToCents(move.total + Math.abs(transaction.amount));
    move.count++;
    if (transaction.date > move.lastDate) move.lastDate = transaction.date;
    movesByRoute.set(route, move);
  }

  return [...movesByRoute.values()].sort((a, b) => b.total - a.total);
}
