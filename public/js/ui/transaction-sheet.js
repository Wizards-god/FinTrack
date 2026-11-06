// The detail sheet: everything about one transaction. It slides in from the right on a laptop
// and up from the bottom on a phone.

import { escapeHtml, escapeHtmlMarkingAmounts, findElement } from '../core/dom.js';
import { formatClockTime, formatLongDate, formatMoney, formatSignedMoney } from '../core/format.js';
import { accountName } from '../data/records.js';
import { KIND_DESCRIPTIONS, transactionColor } from '../finance/kinds.js';
import { merchantHref } from '../finance/merchants.js';
import { countsAsSpending } from '../finance/spending.js';
import { currentAccessToken } from '../google/auth.js';
import { downloadFile, driveFileLink } from '../google/drive.js';
import { ICONS, iconWith } from '../icons.js';
import { flagTitle } from './flag-types.js';
import { overrideNoteLine, overrideNoteLineHtml } from './override-note.js';

const SOURCE_NAMES = { cashflow: 'Bank feed', manual: 'Added by hand', override: 'Your override note' };
const SORTED_BY_NAMES = { rule: 'A standing rule', claude: 'Claude', override: 'Your override note', receipt: 'Matched receipt', user: 'You' };

function sourceName(source) {
  if (SOURCE_NAMES[source]) return SOURCE_NAMES[source];
  if (/_screenshot$/.test(source)) return 'Card app screenshot';
  return source || '—';
}

let elementToRefocus = null; // whatever had focus before the sheet opened

export function openTransactionSheet(database, transactionId) {
  const transaction = database.transactionsById.get(transactionId);
  if (!transaction) return;

  openSheet(sheetHtml(database, transaction));

  if (transaction.receipt && database.source === 'drive' && currentAccessToken()) showReceiptImage(transaction.receipt);
}

/**
 * Puts `html` in the sheet and slides it open (or swaps the contents if it's already open).
 * Other sheets, like the PDF export options, use this too.
 */
export function openSheet(html) {
  const sheetWrapper = findElement('#sheet');
  findElement('#sheet-content').innerHTML = html;

  if (!sheetWrapper.classList.contains('open')) {
    elementToRefocus = document.activeElement;
    sheetWrapper.classList.add('open');
    sheetWrapper.setAttribute('aria-hidden', 'false');
    requestAnimationFrame(() => sheetWrapper.classList.add('show')); // next frame, so the slide-in animates
    // An extra history entry, so the phone's back gesture closes the sheet instead of leaving the page.
    history.pushState({ sheet: true }, '', location.href);
  }
  findElement('.sheet', sheetWrapper).focus({ preventScroll: true });
}

/** fromHistory: the back button already went back, so don't do it again. */
export function closeTransactionSheet({ fromHistory = false } = {}) {
  const sheetWrapper = findElement('#sheet');
  if (!sheetWrapper || !sheetWrapper.classList.contains('open')) return;

  sheetWrapper.classList.remove('show');
  sheetWrapper.setAttribute('aria-hidden', 'true');
  setTimeout(() => sheetWrapper.classList.remove('open'), 260); // after the slide-out finishes
  if (!fromHistory && history.state?.sheet) history.back(); // remove the entry openTransactionSheet added
  elementToRefocus?.focus?.({ preventScroll: true });
}

export function isSheetOpen() {
  return Boolean(findElement('#sheet')?.classList.contains('open'));
}

/** Downloads the receipt from Drive and shows it above the "Open receipt" link (images only). */
async function showReceiptImage(receipt) {
  try {
    const file = await downloadFile(receipt.fileId);
    const slot = findElement('#receipt-slot');
    if (!slot) return; // the sheet was closed while it downloaded
    if (file.type.startsWith('image/')) {
      const imageUrl = URL.createObjectURL(file);
      slot.insertAdjacentHTML('afterbegin', `<img class="receipt-image" alt="Receipt: ${escapeHtml(receipt.fileName)}" src="${imageUrl}" style="margin-bottom:10px">`);
    }
  } catch {
    // Couldn't download it. The link underneath still opens it in Drive.
  }
}

function sheetHtml(database, transaction) {
  const kind = KIND_DESCRIPTIONS[transaction.kind] || { label: transaction.kind, explain: '' };
  const isMoneyIn = transaction.amount > 0;
  const time = transaction.time ? ` · ${escapeHtml(formatClockTime(transaction.time))}` : '';
  const reversed = transaction.status === 'reversed' ? ' · reversed' : '';

  return `
    <div class="sheet-head"><span class="pill">${escapeHtml(kind.label)}</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <div class="detail-amount num ${isMoneyIn && !transaction.isExcluded ? 'positive' : ''}">${formatSignedMoney(transaction.amount)}</div>
      <div class="detail-merchant" id="sheet-title">${escapeHtmlMarkingAmounts(transaction.merchant)}</div>
      <div class="detail-when">${escapeHtml(formatLongDate(transaction.date))}${time}${reversed}</div>
      <div class="detail-kind">${kind.explain}</div>
      ${flagSection(transaction)}
      ${transaction.note ? `<div class="detail-section"><h4>Note</h4><div>${escapeHtmlMarkingAmounts(transaction.note)}</div></div>` : ''}
      ${splitSection(transaction)}
      ${receiptSection(database, transaction)}
      ${detailsSection(database, transaction)}
      ${fixItSection(transaction)}
    </div>`;
}

function flagSection(transaction) {
  if (!transaction.flag) return '';
  return `<div class="detail-flag"><span class="flag-dot">${escapeHtml(flagTitle(transaction.flag.type))}</span><div>${escapeHtmlMarkingAmounts(transaction.flag.message)}</div></div>`;
}

function splitSection(transaction) {
  if (!transaction.split) return '';
  const rows = transaction.split.map((part) => {
    const kindLabel = KIND_DESCRIPTIONS[part.kind]?.label || part.kind;
    return `<div class="split-row"><span>${escapeHtml(part.category)} <span class="small-print">· ${escapeHtml(kindLabel)}</span></span><span class="num">${formatMoney(part.amount)}</span></div>`;
  });
  return `<div class="detail-section"><h4>Split</h4>${rows.join('')}</div>`;
}

function receiptSection(database, transaction) {
  const receipt = transaction.receipt;
  if (!receipt) return '';

  const summary = receipt.summary ? `<p style="margin:0 0 10px">${escapeHtmlMarkingAmounts(receipt.summary)}</p>` : '';
  // The demo has no real files to open, so it just names the receipt.
  const receiptLink = database.source === 'demo'
    ? `<span class="small-print">${iconWith(ICONS.receipt, 'width="14" height="14" style="vertical-align:-2px;margin-right:6px"')}${escapeHtml(receipt.fileName || 'receipt')} (demo)</span>`
    : `<a class="btn small" href="${driveFileLink(receipt.fileId)}" target="_blank" rel="noopener">${ICONS.receipt}${escapeHtml(receipt.fileName || 'Open receipt')}${ICONS.externalLink}</a>`;
  return `<div class="detail-section"><h4>Receipt</h4>${summary}<div id="receipt-slot">${receiptLink}</div></div>`;
}

function detailsSection(database, transaction) {
  const account = database.accounts.get(transaction.accountId);
  const pairedTransaction = transaction.pairedId && database.transactionsById.get(transaction.pairedId);
  const counterpartyLabel = transaction.amount < 0 ? 'To' : 'From';

  return `<div class="detail-section"><h4>Details</h4><dl class="detail-list">
        <dt>Category</dt><dd><span class="dot" style="display:inline-block;margin-right:6px;background:${transactionColor(transaction)}"></span>${escapeHtml(transaction.category)}</dd>
        <dt>Account</dt><dd>${escapeHtml(account?.name || transaction.accountId)}${account?.mask ? ` ··${escapeHtml(account.mask)}` : ''}</dd>
        ${transaction.counterpartyId ? `<dt>${counterpartyLabel}</dt><dd>${escapeHtml(accountName(database, transaction.counterpartyId))}</dd>` : ''}
        ${transaction.bankText ? `<dt>Bank text</dt><dd class="small-print">${escapeHtmlMarkingAmounts(transaction.bankText)}</dd>` : ''}
        <dt>Source</dt><dd>${escapeHtml(sourceName(transaction.source))}</dd>
        <dt>Sorted by</dt><dd>${escapeHtml(SORTED_BY_NAMES[transaction.sortedBy] || transaction.sortedBy || '—')}</dd>
        ${pairedTransaction ? `<dt>Linked</dt><dd><a href="#" data-transaction-id="${escapeHtml(pairedTransaction.id)}">${escapeHtml(pairedTransaction.merchant)} · <span class="num">${formatSignedMoney(pairedTransaction.amount)}</span> · ${escapeHtml(accountName(database, pairedTransaction.accountId))}</a></dd>` : ''}
      </dl>${allPurchasesLink(transaction)}</div>`;
}

/**
 * For purchases and refunds: a link to the merchant's page, with everything you've bought there.
 * It's a plain link; app.js closes the sheet when the address changes.
 */
function allPurchasesLink(transaction) {
  if (!countsAsSpending(transaction)) return '';
  // A long merchant name is cut short with "…" rather than pushing the button past the sheet's edge.
  return `<a class="btn small" href="${escapeHtml(merchantHref(transaction.merchant))}" style="margin-top:14px;max-width:100%">`
    + `<span style="overflow:hidden;text-overflow:ellipsis">All purchases at ${escapeHtml(transaction.merchant)}</span>${ICONS.arrowRight}</a>`;
}

/** For flagged transactions: the note line to copy, finish and drop in the FinTrack folder. */
function fixItSection(transaction) {
  if (!transaction.flag) return '';
  return `<div class="detail-section"><h4>Fix it</h4><div class="note-line">${overrideNoteLineHtml(transaction)}</div>`
    + `<div style="margin-top:8px;display:flex;gap:8px;flex-wrap:wrap"><button class="btn small" data-copy-text="${escapeHtml(overrideNoteLine(transaction))}">${ICONS.copy}Copy note</button></div>`
    + '<p class="small-print" style="margin:8px 0 0">Finish the line, save it as a .txt in your FinTrack folder (or upload the receipt), and the nightly sync applies it.</p></div>';
}
