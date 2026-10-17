// The "Copy note line" text: the start of an instruction for the nightly sync, for you to finish.

import { formatShortDate, formatSignedMoney } from '../core/format.js';

/**
 * e.g. "Aug 31 · Alex (Zelle) · +$28.00 (7e87c5ad) → this was: "
 * The 8 characters in brackets are the start of the transaction's id, so the sync finds the
 * right one even when two look alike. Finish the line, save it as a .txt in the FinTrack folder.
 */
export function overrideNoteLine(transaction) {
  const prompt = transaction.flag?.type === 'needs_receipt' ? 'this was for: ' : 'this was: ';
  const shortId = transaction.id.slice(0, 8);
  return `${formatShortDate(transaction.date)} · ${transaction.merchant} · ${formatSignedMoney(transaction.amount)} (${shortId}) → ${prompt}`;
}
