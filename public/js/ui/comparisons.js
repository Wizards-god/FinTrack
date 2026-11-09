// "What could that have been?" on screen: a card on Insights, a one-line strip on each merchant page and
// on the Year in review, and the sheet where you replace the built-in list of comparisons with your own.
//
// A comparison puts a picture to an amount: "Dining Out since Jan 1: $412.33. That’s about 27 movie
// tickets." The picking is done in finance/comparisons.js. Your own list is saved as part of the app
// settings (data/settings.js), so it reaches Google Drive like the budgets do.

import { escapeHtml, findElement, findElements } from '../core/dom.js';
import { formatMoney } from '../core/format.js';
import { currentSettings, changeSettings } from '../data/settings.js';
import {
  DEFAULT_COMPARISONS,
  comparisonFor,
  comparisonListFromRows,
  comparisonSubjects,
  isCompareCategory,
  parseComparisonRow,
} from '../finance/comparisons.js';
import { summarizeTransactions } from '../finance/totals.js';
import { referenceDate } from '../finance/spending.js';
import { ICONS } from '../icons.js';
import { closeTransactionSheet, openSheet } from './transaction-sheet.js';

// How many sentences the Insights card shows at most.
const MOST_SENTENCES = 3;

// How many subjects to look at to find that many that have a comparison that fits.
const SUBJECTS_TO_TRY = 6;

// The longest name a comparison can have, in characters.
const LONGEST_NAME = 40;

// Id of the element holding the sentences, so "Another one" can swap only them.
const SENTENCES_ID = 'comparison-sentences';

// How many times "Another one" was pressed since the page was loaded. Each press steps every sentence
// on to the next candidate (see comparisonFor), and nothing else changes, so a redraw keeps the answer.
let anotherOneCount = 0;

/** The comparisons in use: your own list, or the built-in one. */
function comparisonsInUse() {
  return currentSettings()?.comparisons ?? DEFAULT_COMPARISONS;
}

/** "27 movie tickets" is written as "about <27> movie tickets", with the count in .num because it would reveal the amount. */
function aboutHtml(comparison) {
  return `about <span class="num">${comparison.count}</span> ${escapeHtml(comparison.name)}`;
}

/* -------------------------------------------------------------------------- */
/* The Insights card                                                          */
/* -------------------------------------------------------------------------- */

/** The sentences of the card, as { windowLabel, sentences: [html] }. Subjects with no fitting comparison are skipped. */
function sentencesFor(database, today) {
  const { windowLabel, subjects } = comparisonSubjects(database, { today, limit: SUBJECTS_TO_TRY });
  const comparisons = comparisonsInUse();

  const sentences = [];
  for (const subject of subjects) {
    const comparison = comparisonFor(subject.amount, comparisons, { seed: `${subject.kind}:${subject.name}`, offset: anotherOneCount });
    if (!comparison) continue;
    sentences.push(`<p class="comparison-sentence"><a href="${escapeHtml(subject.href)}">${escapeHtml(subject.label)}</a> ${escapeHtml(windowLabel)}: <span class="num">${formatMoney(subject.amount)}</span>. That’s ${aboutHtml(comparison)}.</p>`);
    if (sentences.length >= MOST_SENTENCES) break;
  }
  return { windowLabel, sentences };
}

/**
 * The "What could that have been?" card for Insights, or '' when there is nothing to show
 * (no history yet, or no choice spending big enough to compare).
 */
export function comparisonsCardHtml(database, today) {
  const { windowLabel, sentences } = sentencesFor(database, today);
  if (!sentences.length) return '';

  return `<section class="card span-6 comparison-card">
      <div class="card-head">
        <div><h2 class="card-title">What could that have been?</h2><p class="card-sub">Your choices ${escapeHtml(windowLabel)}, in everyday things</p></div>
      </div>
      <div id="${SENTENCES_ID}">${sentences.join('')}</div>
      <p class="small-print">Prices are rough.</p>
      <div class="comparison-buttons">
        <button type="button" class="btn small" data-action="comparison-another">${ICONS.shuffle}Another one</button>
        <button type="button" class="btn small" data-action="edit-comparisons">${ICONS.edit}Your comparisons</button>
      </div>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* The slim strips                                                            */
/* -------------------------------------------------------------------------- */

/** A one-sentence strip. `sentenceHtml` is already safe. */
function stripHtml(sentenceHtml) {
  return `<section class="card span-12 comparison-strip"><p class="comparison-sentence">${sentenceHtml}</p></section>`;
}

/**
 * The strip for a merchant page: "All time here: about 12 movie tickets." `detail` is what
 * merchantDetail returns. '' when no comparison fits (for example after refunds the total is small),
 * and '' for a place that isn't a choice (rent, groceries), which the Insights card leaves out too.
 */
export function merchantComparisonHtml(detail) {
  if (!detail) return '';
  if (!isCompareCategory(detail.category, detail.group)) return '';
  const comparison = comparisonFor(detail.total, comparisonsInUse(), { seed: `merchant:${detail.key}` });
  if (!comparison) return '';
  return stripHtml(`All time here: ${aboutHtml(comparison)}.`);
}

/**
 * The strip for the Year in review: "Your 2026 so far came to about 3 flights home." "So far" is only said
 * for the year still under way. '' when the year has no spending or no comparison fits.
 */
export function yearComparisonHtml(database, year) {
  const yearText = String(year);
  const transactions = database.transactions.filter((transaction) => transaction.date.startsWith(`${yearText}-`));
  const spent = summarizeTransactions(database, transactions).spent;

  const comparison = comparisonFor(spent, comparisonsInUse(), { seed: `year:${yearText}` });
  if (!comparison) return '';

  const stillUnderWay = yearText >= referenceDate(database).slice(0, 4);
  return stripHtml(`Your ${escapeHtml(yearText)}${stillUnderWay ? ' so far' : ''} came to ${aboutHtml(comparison)}.`);
}

/* -------------------------------------------------------------------------- */
/* Actions                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * The actions the page's buttons run (app.js spreads these into its action list). `app` is
 * { database, rebuild(), showToast(), … }: see the `app` object in app.js.
 */
export function comparisonActions(app) {
  return {
    'comparison-another': () => showAnotherOne(app),
    'edit-comparisons': () => openComparisonSheet(),
    'comparison-add-row': () => addEmptyRow(),
    'comparison-remove-row': (button) => removeRow(button),
    'save-comparisons': () => saveComparisons(app),
    'reset-comparisons': () => resetComparisons(app),
  };
}

/** "Another one": steps on to the next comparison and swaps only the sentences, so the page does not jump. */
function showAnotherOne(app) {
  const container = findElement(`#${SENTENCES_ID}`);
  if (!container) return;
  anotherOneCount++;
  const { sentences } = sentencesFor(app.database, referenceDate(app.database));
  container.innerHTML = sentences.join('');
}

/* ----- The sheet ----- */

function openComparisonSheet() {
  const list = comparisonsInUse();
  // No <form> on purpose: the site's security policy blocks form submissions, so the buttons just run on click.
  openSheet(`
    <div class="sheet-head"><span class="pill">Comparisons</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <h2 class="export-title" id="sheet-title">Your comparisons</h2>
      <p class="export-intro">Things to measure your spending against. Use the plural, like flights home. Rough prices are fine.</p>
      <div id="comparison-rows">${list.map((item) => rowHtml(item.name, item.price)).join('')}</div>
      <div class="comparison-edit-tools">
        <button type="button" class="btn small" data-action="comparison-add-row">Add one</button>
        <button type="button" class="btn small ghost" data-action="reset-comparisons">Back to the built-in list</button>
      </div>
      <div class="budget-edit-buttons">
        <button type="button" class="btn primary" data-action="save-comparisons">Save</button>
        <button type="button" class="btn" data-action="close-sheet">Cancel</button>
      </div>
    </div>`);
}

/** One row of the sheet: a name box, a price box and a remove button. Both boxes may be empty. */
function rowHtml(name = '', price = '') {
  return `<div class="comparison-edit-row">
      <input class="form-input comparison-name-input" type="text" maxlength="${LONGEST_NAME}" autocomplete="off" placeholder="flights home" aria-label="Name, in the plural" value="${escapeHtml(name)}">
      <span class="budget-edit-box"><span aria-hidden="true">$</span><input class="form-input comparison-price-input" type="text" inputmode="decimal" autocomplete="off" placeholder="Price" aria-label="Price" value="${escapeHtml(String(price))}"></span>
      <button type="button" class="btn icon ghost" data-action="comparison-remove-row" aria-label="Remove this comparison">${ICONS.close}</button>
    </div>`;
}

function addEmptyRow() {
  const rows = findElement('#comparison-rows');
  if (!rows) return;
  rows.insertAdjacentHTML('beforeend', rowHtml());
  const nameBoxes = findElements('.comparison-name-input', rows);
  nameBoxes[nameBoxes.length - 1]?.focus();
}

function removeRow(button) {
  button.closest('.comparison-edit-row')?.remove();
}

/** Flags a box as holding something that isn't usable (screen readers announce it), or clears the flag. */
function markInvalid(input, isInvalid) {
  if (isInvalid) input.setAttribute('aria-invalid', 'true');
  else input.removeAttribute('aria-invalid');
}

/** "Save": checks every row, then saves the list as a settings change. An empty list means the built-in one. */
function saveComparisons(app) {
  const validRows = [];
  let firstProblem = null;

  for (const row of findElements('.comparison-edit-row', findElement('#comparison-rows'))) {
    const nameInput = findElement('.comparison-name-input', row);
    const priceInput = findElement('.comparison-price-input', row);
    const parsed = parseComparisonRow(nameInput.value, priceInput.value);
    if (parsed.isBlank) {
      markInvalid(nameInput, false);
      markInvalid(priceInput, false);
      continue;
    }

    markInvalid(nameInput, !parsed.nameIsValid);
    markInvalid(priceInput, !parsed.priceIsValid);
    if (!parsed.nameIsValid) firstProblem ??= nameInput;
    else if (!parsed.priceIsValid) firstProblem ??= priceInput;
    else validRows.push(parsed);
  }

  if (firstProblem) {
    firstProblem.focus();
    app.showToast('Give each one a name and a price like 15 or 49.99');
    return;
  }

  const comparisons = comparisonListFromRows(validRows);
  finishChange(app, comparisons, comparisons ? 'Comparisons saved' : 'Back to the built-in comparisons');
}

function resetComparisons(app) {
  finishChange(app, null, 'Back to the built-in comparisons');
}

/** Saves the list (null = built-in), closes the sheet and redraws. */
function finishChange(app, comparisons, message) {
  changeSettings({ type: 'set-comparisons', comparisons });
  closeTransactionSheet();
  app.rebuild();
  app.showToast(app.database?.source === 'demo' ? `${message}. In the demo they stay on this device.` : message);
}
