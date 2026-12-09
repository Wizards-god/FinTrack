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

/**
 * A one-time purchase (a plane ticket, say) is real money out, but it is kept apart from regular
 * spending so it doesn't distort the monthly numbers. It is deliberately NOT a spending kind
 * (so per-day, pace, budgets and the like ignore it) and NOT an excluded kind (so it still counts
 * as money that left your accounts and gets a color).
 */
export const ONE_TIME_KIND = 'one_off';
export const ONE_TIME_CATEGORY = 'One-time';
export const ONE_TIME_GROUP = 'One-time';

export const isOneTimeKind = (kind) => kind === ONE_TIME_KIND;

/**
 * Housing (rent, a deposit, fees) is kept apart from regular spending too, so one big rent payment doesn't swamp
 * everyday habits. Unlike one-time, it is never stored: a Housing purchase or refund is saved as plain `spend` or
 * `refund`. When the "count housing as regular spending" setting is off (the default), data/records.js gives those
 * parts this kind in memory, so every "regular spending" check leaves them out, exactly as it does for one-time.
 * Like one-time it is NOT an excluded kind: it is still money that left your accounts.
 */
export const HOUSING_KIND = 'housing';
export const HOUSING_CATEGORY = 'Housing'; // the one category that counts as housing (group Living)

export const isHousingKind = (kind) => kind === HOUSING_KIND;

/**
 * The category as shown on a row or in the detail sheet. A one-time purchase says where it came from:
 * "One-time · was Travel" (or just "One-time" when that isn't known).
 */
export function categoryLabel(transaction) {
  if (transaction.kind === ONE_TIME_KIND && transaction.wasCategory) return `${transaction.category} · was ${transaction.wasCategory}`;
  return transaction.category;
}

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
  one_off: { label: 'One-time', explain: 'A <b>one-time</b> purchase: left out of your regular spending and shown on its own.' },
  housing: { label: 'Housing', explain: '<b>Housing</b>: shown beside your spending, not in it, so it doesn’t swamp your everyday habits. You can change this under Accounts.' },
  void: { label: 'Cancelled', explain: '<b>Cancelled out.</b> A reversal, decline or verification deposit, so it doesn’t count.' },
};

/**
 * Every spending group owns one slot of the color palette (--palette-1 … --palette-8 in app.css),
 * so Food is the same orange on every chart and every page. The order was checked so neighbouring
 * colors stay easy to tell apart. Anything unknown gets the neutral --palette-0.
 */
const GROUP_PALETTE_SLOT = { Shopping: 1, Food: 2, Living: 3, 'Getting Around': 4, Fun: 5, Health: 6, Education: 7, Fees: 8, Other: 0, [ONE_TIME_GROUP]: 0 };

/** The order groups appear in legends and stacked columns. One-time is never part of those (it is shown apart), so it is left out. */
export const GROUP_ORDER = Object.keys(GROUP_PALETTE_SLOT).filter((group) => group !== ONE_TIME_GROUP);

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
