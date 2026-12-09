// Words for the money that is kept apart from regular spending: one-time purchases and housing (see kinds.js).
// Every place that says "+ $389.00 one-time" learns about housing through here, so they all read the same.

/** Amounts under half a cent are rounding noise, not money. */
const NOTHING = 0.004;

/**
 * The parts above zero as a phrase: "$389.00 one-time", "$1,200.00 housing" or "$389.00 one-time and $1,200.00 housing".
 * Empty when there is neither. `formatAmount` turns dollars into text; the screens pass one that marks each
 * amount for "Hide amounts", the notifications and the PDF pass plain formatMoney.
 */
export function setApartPhrase(oneTime, housing, formatAmount) {
  const parts = [];
  if (oneTime > NOTHING) parts.push(`${formatAmount(oneTime)} one-time`);
  if (housing > NOTHING) parts.push(`${formatAmount(housing)} housing`);
  return parts.join(' and ');
}
