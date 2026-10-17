// The numbers behind the money-flow diagram: where money came from (left) and where it went (right).

import { roundToCents, sumBy } from '../core/math.js';
import { groupColor } from './kinds.js';
import { summarizeTransactions } from './totals.js';

const TOO_SMALL_TO_DRAW = 0.004; // anything under half a cent is floating-point dust

/**
 * Sources are money in by category. Uses are spending by group, then investing.
 * The two sides rarely match, so one extra node balances them:
 *   more came in than went out → "Kept" on the right
 *   more went out than came in → "From your balances" on the left
 */
export function moneyFlow(database, transactions) {
  const totals = summarizeTransactions(database, transactions);

  const sources = [...totals.moneyInByCategory.entries()]
    .filter(([, amount]) => amount > TOO_SMALL_TO_DRAW)
    .map(([category, amount]) => ({ label: category, value: roundToCents(amount) }));

  const uses = [...totals.spentByGroup.entries()]
    .filter(([, amount]) => amount > TOO_SMALL_TO_DRAW)
    .map(([group, amount]) => ({ label: group, value: roundToCents(amount), color: groupColor(group) }));
  if (totals.invested > TOO_SMALL_TO_DRAW) {
    uses.push({ label: 'Invested', value: totals.invested, color: 'var(--faint)', muted: true });
  }

  sources.sort((a, b) => b.value - a.value);
  // Biggest first, but muted nodes (Invested) always sit at the bottom.
  uses.sort((a, b) => (a.muted ? 1 : 0) - (b.muted ? 1 : 0) || b.value - a.value);

  const totalUsed = roundToCents(sumBy(uses, (use) => use.value));
  const totalIn = roundToCents(sumBy(sources, (source) => source.value));
  if (totalIn > totalUsed + TOO_SMALL_TO_DRAW) {
    uses.push({ label: 'Kept', value: roundToCents(totalIn - totalUsed), color: 'var(--axis-line)', muted: true, kept: true });
  }
  if (totalUsed > totalIn + TOO_SMALL_TO_DRAW) {
    sources.push({ label: 'From your balances', value: roundToCents(totalUsed - totalIn), muted: true });
  }

  return { sources, uses, total: Math.max(totalIn, totalUsed) };
}
