// The "Copy note line" text: the start of an instruction for the nightly sync, for you to finish.

import { escapeHtml } from '../core/dom.js';
import { formatShortDate, formatSignedMoney } from '../core/format.js';

/**
 * A transaction as one short piece of text: "Aug 31 · Alex (Zelle) · +$28.00".
 * Takes anything with a date, a merchant and an amount. The note lines the app writes for the nightly sync
 * (data/changes.js) start with this, so they read just like the lines you'd write yourself.
 */
export function transactionSummary({ date, merchant, amount }) {
  return `${formatShortDate(date)} · ${merchant} · ${formatSignedMoney(amount)}`;
}

/** The note line in three pieces, so the page can put the amount in its own element. */
function noteLinePieces(transaction) {
  const prompt = transaction.flag?.type === 'needs_receipt' ? 'this was for: ' : 'this was: ';
  const shortId = transaction.id.slice(0, 8);
  return {
    before: `${formatShortDate(transaction.date)} · ${transaction.merchant} · `,
    amount: formatSignedMoney(transaction.amount),
    after: ` (${shortId}) → ${prompt}`,
  };
}

/**
 * e.g. "Aug 31 · Alex (Zelle) · +$28.00 (7e87c5ad) → this was: "
 * The 8 characters in brackets are the start of the transaction's id, so the sync finds the
 * right one even when two look alike. Finish the line, save it as a .txt in the FinTrack folder.
 */
export function overrideNoteLine(transaction) {
  const { before, amount, after } = noteLinePieces(transaction);
  return before + amount + after;
}

/** The same line as HTML for the page: escaped, with the amount in .num so "Hide amounts" blurs it. */
export function overrideNoteLineHtml(transaction) {
  const { before, amount, after } = noteLinePieces(transaction);
  return `${escapeHtml(before)}<span class="num">${escapeHtml(amount)}</span>${escapeHtml(after)}`;
}
