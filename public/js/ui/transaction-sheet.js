// The detail sheet: everything about one transaction. It slides in from the right on a laptop
// and up from the bottom on a phone. The same sheet also holds the edit form (category, note) that
// the Edit button opens; data/changes.js does the saving.

import { escapeHtml, escapeHtmlMarkingAmounts, findElement } from '../core/dom.js';
import { formatClockTime, formatLongDate, formatMoney, formatSignedMoney } from '../core/format.js';
import { accountName, allowedCategoryKinds } from '../data/records.js';
import { categoryLabel, HOUSING_KIND, isOneTimeKind, KIND_DESCRIPTIONS, ONE_TIME_KIND, transactionColor } from '../finance/kinds.js';
import { merchantHref } from '../finance/merchants.js';
import { countsAsSpending, hasHousingPart, hasOneTimePart } from '../finance/spending.js';
import { currentAccessToken } from '../google/auth.js';
import { downloadFile, driveFileLink } from '../google/drive.js';
import { ICONS, iconWith } from '../icons.js';
import { flagTitle } from './flag-types.js';
import { overrideNoteLine, overrideNoteLineHtml } from './override-note.js';
import { attachSelectMenu, selectMenuHtml } from './select-menu.js';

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
  // Housing that is set apart says so here, though its saved kind is plain spending (see data/records.js).
  const shownKind = hasHousingPart(transaction) && !transaction.split ? HOUSING_KIND : transaction.kind;
  const kind = KIND_DESCRIPTIONS[shownKind] || { label: transaction.kind, explain: '' };
  const isMoneyIn = transaction.amount > 0;
  const time = transaction.time ? ` · ${escapeHtml(formatClockTime(transaction.time))}` : '';
  const reversed = transaction.status === 'reversed' ? ' · reversed' : '';

  return `
    <div class="sheet-head"><span class="pill">${escapeHtml(kind.label)}</span><div class="sheet-head-actions">${editButton(transaction)}<button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div></div>
    <div class="sheet-body" data-shows-transaction="${escapeHtml(transaction.id)}">
      <div class="detail-amount num ${isMoneyIn && !transaction.isExcluded ? 'positive' : ''}">${formatSignedMoney(transaction.amount)}</div>
      <div class="detail-merchant" id="sheet-title">${escapeHtmlMarkingAmounts(transaction.merchant)}</div>
      <div class="detail-when">${escapeHtml(formatLongDate(transaction.date))}${time}${reversed}</div>
      <div class="detail-kind">${kind.explain}</div>
      ${pendingNotice(database, transaction)}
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
  const rows = transaction.split.map((part, index) => {
    // The built part says "housing" when that part is set apart, as the header does for an unsplit payment.
    const shownKind = transaction.parts[index]?.kind || part.kind;
    const kindLabel = KIND_DESCRIPTIONS[shownKind]?.label || shownKind;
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
        <dt>Category</dt><dd><span class="dot" style="display:inline-block;margin-right:6px;background:${transactionColor(transaction)}"></span>${escapeHtml(categoryLabel(transaction))}</dd>
        <dt>Account</dt><dd>${escapeHtml(account?.name || transaction.accountId)}${account?.mask ? ` ··${escapeHtml(account.mask)}` : ''}</dd>
        ${transaction.counterpartyId ? `<dt>${counterpartyLabel}</dt><dd>${escapeHtml(accountName(database, transaction.counterpartyId))}</dd>` : ''}
        ${transaction.bankText ? `<dt>Bank text</dt><dd class="small-print">${escapeHtmlMarkingAmounts(transaction.bankText)}</dd>` : ''}
        <dt>Source</dt><dd>${escapeHtml(sourceName(transaction.source))}</dd>
        <dt>Sorted by</dt><dd>${escapeHtml(SORTED_BY_NAMES[transaction.sortedBy] || transaction.sortedBy || '—')}</dd>
        ${pairedTransaction ? `<dt>Linked</dt><dd><a href="#" data-transaction-id="${escapeHtml(pairedTransaction.id)}">${escapeHtml(pairedTransaction.merchant)} · <span class="num">${formatSignedMoney(pairedTransaction.amount)}</span> · ${escapeHtml(accountName(database, pairedTransaction.accountId))}</a></dd>` : ''}
      </dl>${allPurchasesLink(transaction)}</div>`;
}

/**
 * For purchases and refunds (one-time and housing ones too): a link to the merchant's page, with everything you've
 * bought there. It's a plain link; app.js closes the sheet when the address changes.
 */
function allPurchasesLink(transaction) {
  if (!countsAsSpending(transaction) && !hasOneTimePart(transaction) && !hasHousingPart(transaction)) return '';
  // A long merchant name is cut short with "…" rather than pushing the button past the sheet's edge.
  return `<a class="btn small" href="${escapeHtml(merchantHref(transaction.merchant))}" style="margin-top:14px;max-width:100%">`
    + `<span style="overflow:hidden;text-overflow:ellipsis">All purchases at ${escapeHtml(transaction.merchant)}</span>${ICONS.arrowRight}</a>`;
}

/**
 * For flagged transactions: "Looks right" (Claude's guess is fine), or the note line to copy, finish and
 * drop in the FinTrack folder. Editing from the app (the Edit button) works too.
 * The buttons name their transaction with data-for-transaction, because app.js treats data-transaction-id
 * as "open this transaction's sheet".
 */
function fixItSection(transaction) {
  if (!transaction.flag) return '';
  return `<div class="detail-section"><h4>Fix it</h4><div class="note-line">${overrideNoteLineHtml(transaction)}</div>`
    + '<div style="margin-top:8px;display:flex;gap:8px;flex-wrap:wrap">'
    + `<button class="btn small primary" data-action="looks-right" data-for-transaction="${escapeHtml(transaction.id)}">${ICONS.check}Looks right</button>`
    + `<button class="btn small" data-copy-text="${escapeHtml(overrideNoteLine(transaction))}">${ICONS.copy}Copy note</button></div>`
    + '<p class="small-print" style="margin:8px 0 0">Tap Looks right if it’s fine as it is, or use Edit to change it. You can also finish the line, save it as a .txt in your FinTrack folder, and the nightly sync applies it.</p></div>';
}

/* -------------------------------------------------------------------------- */
/* Changes made in the app                                                    */
/* -------------------------------------------------------------------------- */

/** The Edit button in the sheet's top corner. A cancelled-out ("void") transaction can't be changed. */
function editButton(transaction) {
  if (transaction.kind === 'void') return '';
  return `<button class="btn small ghost" data-action="edit-transaction" data-for-transaction="${escapeHtml(transaction.id)}">${ICONS.edit}Edit</button>`;
}

/**
 * "Saved — applies at tonight’s sync", with what was changed and an Undo for each change.
 * Shown while a change you made hasn't been applied by the nightly sync yet.
 */
function pendingNotice(database, transaction) {
  if (!transaction.pendingChanges.length) return '';

  const isOnlyOnThisDevice = transaction.pendingChanges.some((pending) => pending.unsent);
  let title = 'Saved — applies at tonight’s sync';
  if (isOnlyOnThisDevice) {
    title = database.source === 'demo' ? 'Saved — in the demo, changes stay on this device' : 'Saved on this device — sent when you next sync';
  }

  const rows = transaction.pendingChanges.map((pending) => `<div class="pending-row"><span>${escapeHtmlMarkingAmounts(pending.describe)}</span>`
    + `<button class="btn small ghost" data-action="undo-change" data-change-id="${escapeHtml(pending.changeId)}">${ICONS.undo}Undo</button></div>`);
  return `<div class="pending-notice"><div class="pending-title">${escapeHtml(title)}</div>${rows.join('')}</div>`;
}

/** The id of the transaction whose details the sheet is showing right now, or '' (closed, or showing something else). */
export function shownTransactionId() {
  if (!isSheetOpen()) return '';
  return findElement('#sheet-content [data-shows-transaction]')?.dataset.showsTransaction || '';
}

/* -------------------------------------------------------------------------- */
/* The edit form                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The categories a transaction can be moved to, grouped the way the rest of the app groups them:
 * { groups: [{ heading, options: [{ value, label }] }], names }, where `names[i]` is the category
 * behind the option whose value is `category-i`. (Category names have spaces and "&", which make
 * poor element ids, so the dropdown works with these numbered values instead.)
 */
function categoryChoices(database, transaction) {
  const allowedKinds = allowedCategoryKinds(transaction);
  const names = [];
  const optionsByGroup = new Map(); // group heading → its options

  for (const category of database.categories.values()) {
    const isCurrentCategory = category.name === transaction.category;
    if (!allowedKinds.includes(category.kind) && !isCurrentCategory) continue;

    // A one-time purchase suggests the category it came from, so moving it back is one tap.
    const isSuggestion = isOneTimeKind(transaction.kind) && category.name === transaction.wasCategory;

    if (!optionsByGroup.has(category.group)) optionsByGroup.set(category.group, []);
    optionsByGroup.get(category.group).push({
      value: `category-${names.length}`,
      label: isSuggestion ? `${category.name} (was)` : category.name,
      buttonLabel: category.name,
    });
    names.push(category.name);
  }

  const groups = [...optionsByGroup].map(([heading, options]) => ({ heading, options }));
  return { groups, names };
}

/** Opens the edit form in the sheet: category, note, and for purchases "always for this merchant". */
export function showEditForm(database, transactionId) {
  const transaction = database.transactionsById.get(transactionId);
  if (!transaction || transaction.kind === 'void') return;

  openSheet(editFormHtml(database, transaction));
  const categoryMenu = findElement('#sheet-content #edit-category');
  if (!categoryMenu) return;

  // "Also for every purchase at …" is a standing rule, and those are for spending categories only,
  // so it disappears while One-time is the chosen category.
  attachSelectMenu(categoryMenu, {
    onChange: (value) => {
      const chosenName = categoryChoices(database, transaction).names[Number(value.replace('category-', ''))];
      const alwaysOption = findElement('#sheet-content #edit-always-option');
      if (alwaysOption) alwaysOption.hidden = database.categories.get(chosenName)?.kind === ONE_TIME_KIND;
    },
  });

  // "Move back to Travel": picks the category the purchase had before, the same as choosing it in the list.
  findElement('#sheet-content #edit-move-back')?.addEventListener('click', () => {
    const backIndex = categoryChoices(database, transaction).names.indexOf(transaction.wasCategory);
    categoryMenu.querySelector(`[data-value="category-${backIndex}"]`)?.click();
  });
}

/**
 * The form's markup. No <form> element on purpose: the site's security policy blocks form
 * submissions (form-action 'none' in vercel.json), so the buttons simply run on click.
 */
function editFormHtml(database, transaction) {
  const id = escapeHtml(transaction.id);
  const canChangeCategory = allowedCategoryKinds(transaction).length > 0;

  return `
    <div class="sheet-head"><span class="pill">Edit</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body edit-form" data-for-transaction="${id}">
      <h2 class="export-title" id="sheet-title">Edit transaction</h2>
      <p class="export-intro">${escapeHtmlMarkingAmounts(transaction.merchant)} · <span class="num">${formatSignedMoney(transaction.amount)}</span> · ${escapeHtml(formatLongDate(transaction.date))}</p>
      <div class="export-form">
        ${categoryField(database, transaction, canChangeCategory)}
        ${moveBackOption(database, transaction, canChangeCategory)}
        <label class="form-field"><span class="form-label">Note</span>
          <input class="form-input" type="text" id="edit-note" maxlength="300" placeholder="Add a note" value="${escapeHtml(transaction.note)}">
        </label>
        ${alwaysForMerchantOption(transaction, canChangeCategory)}
        <div class="edit-buttons">
          <button type="button" class="btn primary" data-action="save-edit" data-for-transaction="${id}">Save</button>
          <button type="button" class="btn" data-action="cancel-edit" data-for-transaction="${id}">Cancel</button>
        </div>
      </div>
    </div>`;
}

/** The category dropdown, or, when this transaction's category can't be changed here, the category as plain text. */
function categoryField(database, transaction, canChangeCategory) {
  if (!canChangeCategory) {
    const reason = transaction.split ? 'This transaction is split across categories. Ask in a note to change it.' : 'Ask in a note to change this.';
    return `<div class="form-field"><span class="form-label">Category</span><div class="edit-readonly">${escapeHtml(transaction.category)}</div><span class="small-print">${reason}</span></div>`;
  }

  const { groups, names } = categoryChoices(database, transaction);
  const currentValue = `category-${names.indexOf(transaction.category)}`;
  return `<div class="form-field"><span class="form-label" id="edit-category-label">Category</span>${selectMenuHtml({ id: 'edit-category', labelId: 'edit-category-label', groups, selectedValue: currentValue })}</div>`;
}

/** For a one-time purchase that remembers where it came from: "Was Travel" and a button to move it back. */
function moveBackOption(database, transaction, canChangeCategory) {
  const wasCategory = transaction.wasCategory;
  if (!canChangeCategory || !isOneTimeKind(transaction.kind) || !database.categories.has(wasCategory)) return '';
  return `<div class="form-field"><span class="small-print">Was ${escapeHtml(wasCategory)}</span>`
    + `<button type="button" class="btn small" id="edit-move-back">Move back to ${escapeHtml(wasCategory)}</button></div>`;
}

/** "Also for every purchase at …": a standing rule, offered for purchases and refunds only (housing ones too). */
function alwaysForMerchantOption(transaction, canChangeCategory) {
  if (!canChangeCategory || !(countsAsSpending(transaction) || hasHousingPart(transaction))) return '';
  return `<label class="export-option" id="edit-always-option">
      <input type="checkbox" id="edit-always">
      <span>
        <span class="export-option-title">Also for every purchase at ${escapeHtml(transaction.merchant)}, now and from now on</span>
        <span class="export-hint">Past purchases change tonight, and new ones are sorted the same way.</span>
      </span>
    </label>`;
}

/**
 * What is typed and chosen in the edit form right now, or null when the sheet isn't showing the form:
 * { transactionId, category, note, alwaysForMerchant }. `category` is '' when it can't be changed here.
 */
export function readEditForm(database) {
  const form = findElement('#sheet-content .edit-form');
  if (!form) return null;

  const transaction = database.transactionsById.get(form.dataset.forTransaction);
  if (!transaction) return null;

  const categoryMenu = findElement('#edit-category', form);
  let category = '';
  if (categoryMenu) {
    const chosenIndex = Number(categoryMenu.dataset.value.replace('category-', ''));
    category = categoryChoices(database, transaction).names[chosenIndex] || '';
  }

  return {
    transactionId: transaction.id,
    category,
    note: findElement('#edit-note', form).value.trim(),
    alwaysForMerchant: Boolean(findElement('#edit-always', form)?.checked),
  };
}
