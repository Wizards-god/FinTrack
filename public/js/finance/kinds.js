// What each kind of transaction means for the totals, and which color each spending group gets.

/**
 * Kinds that never count as money in or as spending:
 *   tuition       arrives for tuition and goes straight to the university
 *   transfer      money moving between your own accounts
 *   card_payment  paying the card off (the card charges themselves are the spending)
 *   invest        money moved into investments, shown separately as "Invested"
 *   void          things that cancel out: reversals, declines, account-verification cents
 */
export const EXCLUDED_KINDS = new Set(['tuition', 'transfer', 'card_payment', 'invest', 'void']);

/** Spending, counting a refund as negative spending in its category. */
export const isSpendingKind = (kind) => kind === 'spend' || kind === 'refund';

/** The short label for each kind, and the line that explains it in the detail sheet (it may hold <b>). */
export const KIND_DESCRIPTIONS = {
  spend: { label: 'Spending', explain: 'Counts as <b>spending</b>.' },
  refund: { label: 'Refund', explain: 'A <b>refund</b>: it lowers spending in its category.' },
  family: { label: 'Family Support', explain: 'Counts as <b>Family Support</b> (money in from home).' },
  income: { label: 'Money in', explain: 'Counts as <b>money in</b>.' },
  tuition: { label: 'Tuition pass-through', explain: '<b>Tuition pass-through.</b> Money that arrives for tuition and goes straight to your university is left out of money in and spending.' },
  transfer: { label: 'Transfer', explain: '<b>Transfer between your own accounts.</b> Left out of money in and spending.' },
  card_payment: { label: 'Card payment', explain: '<b>Credit card payment.</b> The card charges themselves are the spending, so the payment is left out.' },
  invest: { label: 'Invested', explain: '<b>Moved to investments.</b> Not spending; shown separately as invested.' },
  void: { label: 'Cancelled', explain: '<b>Cancelled out.</b> A reversal, decline or verification deposit, so it doesn’t count.' },
};

/**
 * Every spending group owns one slot of the color palette (--palette-1 … --palette-8 in app.css),
 * so Food is the same orange on every chart and every page. The order was checked so neighbouring
 * colors stay easy to tell apart. Anything unknown gets the neutral --palette-0.
 */
const GROUP_PALETTE_SLOT = { Shopping: 1, Food: 2, Living: 3, 'Getting Around': 4, Fun: 5, Health: 6, Education: 7, Fees: 8, Other: 0 };

/** The order groups appear in legends and stacked columns. */
export const GROUP_ORDER = Object.keys(GROUP_PALETTE_SLOT);

const NEUTRAL_COLOR = 'var(--palette-0)';

/** Which palette slot (0–8) a group uses. Charts drawn outside the page, like the PDF report, need the number itself. */
export function groupPaletteSlot(group) {
  return GROUP_PALETTE_SLOT[group] ?? 0;
}

export function groupColor(group) {
  return `var(--palette-${groupPaletteSlot(group)})`;
}

/** A transaction's dot: its group's color, or neutral gray when it doesn't count toward anything. */
export function transactionColor(transaction) {
  return transaction.isExcluded ? NEUTRAL_COLOR : groupColor(transaction.group);
}
