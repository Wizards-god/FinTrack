// One row in a transaction list. Tapping it opens the detail sheet.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { formatClockTime, formatShortDate, formatSignedMoney, merchantInitials } from '../core/format.js';
import { accountName } from '../data/records.js';
import { categoryLabel, KIND_DESCRIPTIONS, transactionColor } from '../finance/kinds.js';
import { ICONS, iconWith } from '../icons.js';
import { flagShortLabel } from './flag-types.js';

/**
 * showDate: put the date in the grey line (lists that aren't already grouped by day).
 * showFlagReason: for flagged rows, show why it was flagged instead of the note.
 */
export function transactionRow(database, transaction, { showDate = false, showFlagReason = false } = {}) {
  const isMoneyIn = transaction.amount > 0;
  const amountText = escapeHtml(formatSignedMoney(transaction.amount));

  // The grey line under the merchant: "Oct 14 · Dining Out · Demo Card" (a one-time purchase says "One-time · was Travel").
  const details = [
    showDate ? formatShortDate(transaction.date) : null,
    transaction.isExcluded ? KIND_DESCRIPTIONS[transaction.kind]?.label : categoryLabel(transaction),
    accountName(database, transaction.accountId),
  ].filter(Boolean).join(' · ');

  const secondLine = showFlagReason && transaction.flag
    ? transaction.flag.message
    : transaction.note || (transaction.receipt?.summary ?? '');

  const receiptIcon = transaction.receipt ? `<span title="Receipt attached">${iconWith(ICONS.receipt, 'class="receipt-icon"')}</span>` : '';
  const flagPill = transaction.flag ? `<span class="flag-dot">${flagShortLabel(transaction.flag.type)}</span>` : '';

  // No aria-label: the row's name is the text it shows, so voice control ("click Starbucks") and screen readers
  // get the same words as everyone else.
  return `<button type="button" class="transaction ${transaction.isExcluded ? 'excluded' : ''}" data-transaction-id="${escapeHtml(transaction.id)}">
    <span class="transaction-icon" style="--dot-color:${transactionColor(transaction)}" aria-hidden="true">${escapeHtml(merchantInitials(transaction.merchant))}</span>
    <span class="transaction-main">
      <span class="transaction-title"><span>${escapeHtmlMarkingAmounts(transaction.merchant)}</span>${receiptIcon}${flagPill}</span>
      <span class="transaction-meta" style="display:block">${escapeHtml(details)}</span>
      ${secondLine ? `<span class="transaction-note" style="display:block">${escapeHtmlMarkingAmounts(secondLine)}</span>` : ''}
    </span>
    <span class="transaction-amount num ${isMoneyIn && !transaction.isExcluded ? 'positive' : ''}">${amountText}${transaction.time ? `<small>${escapeHtml(formatClockTime(transaction.time))}</small>` : ''}</span>
  </button>`;
}
