// Budgets on screen: the progress card on Overview, and the sheet where you set the limits.
//
// The card shows each budget as a bar that fills as you spend, with a thin marker for where an even
// pace would be today (so a bar past its marker means you're spending faster than the month).
// The sheet lists every spending category with a box for its monthly limit. Blank means no budget.
//
// The limits themselves are saved as part of the app settings (data/settings.js): like every setting
// they take effect on this device at once and reach Google Drive when saving is allowed.

import { escapeHtml, findElement, findElements } from '../core/dom.js';
import { formatMoney, formatMonthName, formatWholeDollars } from '../core/format.js';
import { currentSettings, changeSettings } from '../data/settings.js';
import { budgetProgress, parseBudgetAmount, suggestedBudgets, typicalMonthlySpending } from '../finance/budgets.js';
import { GROUP_ORDER } from '../finance/kinds.js';
import { ICONS } from '../icons.js';
import { closeTransactionSheet, openSheet } from './transaction-sheet.js';

// What each status says in words, so the bar's color is never the only clue. 'fine' says nothing.
const STATUS_WORDS = { over: 'Over budget', 'heading-over': 'Heading over', close: 'Close to the limit', fine: '' };

/* -------------------------------------------------------------------------- */
/* The Overview card                                                          */
/* -------------------------------------------------------------------------- */

/**
 * The "Budgets" card for Overview. Budgets are monthly, so there's nothing to show for "All time" (an empty string).
 * With no budgets set yet it's a small invitation to set some.
 */
export function budgetsCardHtml(database, settings, period) {
  if (period.mode !== 'month') return '';

  const budgets = settings?.budgets;
  if (!hasAnyBudget(budgets)) return emptyBudgetsCardHtml();

  const progress = budgetProgress(database, budgets, period.month);
  const rows = [progress.total, ...progress.categories].filter(Boolean);

  return `<section class="card span-12">
      <div class="card-head">
        <div><h2 class="card-title">Budgets</h2><p class="card-sub">${escapeHtml(subtitleFor(progress))}</p></div>
        <button type="button" class="btn small" data-action="edit-budgets">${ICONS.edit}Edit budgets</button>
      </div>
      <div class="budget-rows">${rows.map((row) => budgetRowHtml(row, progress) + (row === progress.total ? oneTimeNoteHtml(progress) : '')).join('')}${progress.total ? '' : oneTimeNoteHtml(progress)}</div>
      ${unbudgetedNoteHtml(progress)}
    </section>`;
}

function hasAnyBudget(budgets) {
  const hasTotal = Number(budgets?.total) > 0;
  const hasCategory = Object.values(budgets?.categories || {}).some((limit) => Number(limit) > 0);
  return hasTotal || hasCategory;
}

function emptyBudgetsCardHtml() {
  return `<section class="card span-12">
      <div class="card-head">
        <div><h2 class="card-title">Budgets</h2><p class="card-sub">Set a limit for the month and see how you’re doing</p></div>
        <button type="button" class="btn small primary" data-action="edit-budgets">${ICONS.target}Set budgets</button>
      </div>
      <p class="small-print">We can suggest limits based on your last few full months of spending.</p>
    </section>`;
}

/** "Day 16 of 31 · the line marks an even pace" for the month under way; "How October ended" for a finished one. */
function subtitleFor(progress) {
  if (progress.isCurrentMonth) return `Day ${progress.dayOfMonth} of ${progress.daysInMonth} · the line marks an even pace`;
  if (progress.dayOfMonth === 0) return `${formatMonthName(progress.month)} hasn’t started yet`;
  return `How ${formatMonthName(progress.month)} ended`;
}

/** One budget: its name and "spent of limit", the bar, then how much is left (or over) and what that means. */
function budgetRowHtml(row, progress) {
  const isCategory = row.name !== 'All spending';
  const name = isCategory
    ? `<a class="budget-name" href="/activity?cat=${encodeURIComponent(row.name)}">${escapeHtml(row.name)}</a>`
    : `<span class="budget-name">${escapeHtml(row.name)}</span>`;

  const fillPercent = Math.round(Math.min(row.share, 1) * 100);
  const paceMarker = progress.isCurrentMonth
    ? `<span class="budget-pace" style="left:${(progress.paceShare * 100).toFixed(1)}%"></span>`
    : '';
  const statusWords = STATUS_WORDS[row.status];

  return `<div class="budget-row budget-${row.status}">
      <div class="budget-line">
        ${name}
        <span class="budget-amounts"><span class="num">${formatMoney(row.spent)}</span> of <span class="num">${formatMoney(row.limit)}</span></span>
      </div>
      <div class="budget-track" role="progressbar" aria-label="${escapeHtml(row.name)} budget" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${fillPercent}">
        <span class="budget-fill" style="width:${fillPercent}%"></span>${paceMarker}
      </div>
      <div class="budget-line budget-note">
        <span>${leftOrOverHtml(row)}</span>
        ${statusWords ? `<span class="budget-status">${statusWords}</span>` : ''}
      </div>
    </div>`;
}

/** "$37.39 left · on pace for $126.13", or "$12.00 over". */
function leftOrOverHtml(row) {
  if (row.left < 0) return `<span class="num">${formatMoney(-row.left)}</span> over`;

  const left = `<span class="num">${formatMoney(row.left)}</span> left`;
  if (row.projected === null) return left;
  return `${left} · on pace for <span class="num">${formatMoney(row.projected)}</span>`;
}

/**
 * "+ $389.00 one-time + $1,200.00 housing, not counted": one-time purchases and housing are not counted against
 * the "All spending" budget, so this says where they went. It sits right under "All spending" (or at the end when
 * there is no overall budget).
 */
function oneTimeNoteHtml(progress) {
  const parts = [];
  if (progress.oneTime > 0.004) parts.push(`+ <span class="num">${formatMoney(progress.oneTime)}</span> one-time`);
  if (progress.housing > 0.004) parts.push(`+ <span class="num">${formatMoney(progress.housing)}</span> housing`);
  if (!parts.length) return '';
  return `<p class="small-print budget-one-time">${parts.join(' ')}, not counted</p>`;
}

/** A line under the bars saying how much went to categories nobody set a budget for (only when some have one). */
function unbudgetedNoteHtml(progress) {
  if (!progress.categories.length || progress.unbudgetedSpending < 0.5) return '';
  return `<p class="small-print budget-unbudgeted"><span class="num">${formatMoney(progress.unbudgetedSpending)}</span> went to categories without a budget.</p>`;
}

/* -------------------------------------------------------------------------- */
/* The edit sheet                                                             */
/* -------------------------------------------------------------------------- */

/**
 * The actions the page's buttons run (app.js spreads these into its action list). `app` is
 * { database, rebuild(), … }: see the `app` object in app.js.
 */
export function budgetActions(app) {
  return {
    'edit-budgets': () => openBudgetSheet(app),
    'use-suggested-budgets': () => fillInSuggestions(app),
    'save-budgets': () => saveBudgets(app),
  };
}

function openBudgetSheet(app) {
  openSheet(budgetSheetHtml(app.database, currentSettings()?.budgets));
}

function budgetSheetHtml(database, budgets) {
  const typical = typicalMonthlySpending(database);
  const spendCategories = [...database.categories.values()].filter((category) => category.kind === 'spend');

  // Categories under a heading for each group (Food, Shopping…), in the same order as the charts' legends.
  // A group the app doesn't know goes under "Other", so every spend category gets a box: saving rebuilds
  // the budgets from the boxes on screen, so a category without one would lose its budget.
  const groupOf = (category) => (GROUP_ORDER.includes(category.group) ? category.group : 'Other');
  const groupNames = GROUP_ORDER.filter((group) => spendCategories.some((category) => groupOf(category) === group));
  const groupsHtml = groupNames.map((group) => {
    const rows = spendCategories
      .filter((category) => groupOf(category) === group)
      .map((category) => editRowHtml({
        label: category.name,
        category: category.name,
        usual: typical.byCategory.get(category.name)?.average,
        value: budgets?.categories?.[category.name],
      }));
    return `<h3 class="budget-edit-group">${escapeHtml(group)}</h3>${rows.join('')}`;
  }).join('');

  // A budget for a name that is no longer a spend category (removed, or no longer spending) still counts
  // and still shows on Overview, so it gets a box too: emptying it is how you clear it.
  const spendNames = new Set(spendCategories.map((category) => category.name));
  const leftOverRows = Object.entries(budgets?.categories || {})
    .filter(([name, limit]) => !spendNames.has(name) && Number(limit) > 0)
    .map(([name, limit]) => editRowHtml({ label: name, category: name, value: limit }));
  const leftOverHtml = leftOverRows.length
    ? `<h3 class="budget-edit-group">No longer a category</h3>${leftOverRows.join('')}`
    : '';

  // No <form> on purpose: the site's security policy blocks form submissions, so the buttons just run on click.
  return `
    <div class="sheet-head"><span class="pill">Budgets</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <h2 class="export-title" id="sheet-title">Monthly budgets</h2>
      <p class="export-intro">Set a limit for each month. Leave a box empty for no budget.</p>
      <div class="budget-edit-tools">
        <button type="button" class="btn small" data-action="use-suggested-budgets">Use suggestions</button>
        <span class="small-print">Based on your last few full months</span>
      </div>
      ${editRowHtml({ label: 'All spending', id: 'budget-total', usual: typical.months.length ? typical.total : undefined, value: budgets?.total })}
      ${groupsHtml}
      ${leftOverHtml}
      <div class="budget-edit-buttons">
        <button type="button" class="btn primary" data-action="save-budgets">Save budgets</button>
        <button type="button" class="btn" data-action="close-sheet">Cancel</button>
      </div>
    </div>`;
}

/** One line in the sheet: the name, "usually $142" under it, and a box for the limit. */
function editRowHtml({ label, category, id, usual, value }) {
  const identity = category ? `data-category="${escapeHtml(category)}"` : `id="${id}"`;
  const hint = usual > 0 ? `<span class="budget-edit-hint">usually <span class="num">${formatWholeDollars(usual)}</span> a month</span>` : '';
  return `<label class="budget-edit-row">
      <span class="budget-edit-name"><span>${escapeHtml(label)}</span>${hint}</span>
      <span class="budget-edit-box"><span aria-hidden="true">$</span><input class="form-input budget-input" type="text" inputmode="decimal" autocomplete="off" placeholder="None" aria-label="${escapeHtml(label)} budget" ${identity} value="${value > 0 ? escapeHtml(String(value)) : ''}"></span>
    </label>`;
}

/** Every box in the open sheet: the total's, then one per category. */
function budgetInputs() {
  const sheet = findElement('#sheet-content');
  return {
    totalInput: findElement('#budget-total', sheet),
    categoryInputs: findElements('.budget-input[data-category]', sheet),
  };
}

/** "Use suggestions": fills the boxes with the suggested limits (categories without a suggestion are left as they are). */
function fillInSuggestions(app) {
  const suggestions = suggestedBudgets(app.database);
  const { totalInput, categoryInputs } = budgetInputs();

  let filledIn = 0;
  for (const input of categoryInputs) {
    const suggestion = suggestions.categories[input.dataset.category];
    if (suggestion === undefined) continue;
    input.value = String(suggestion);
    markInvalid(input, false);
    filledIn++;
  }
  if (suggestions.total) totalInput.value = String(suggestions.total);

  if (filledIn) app.showToast('Filled in from your recent months. Change anything, then save.');
  else app.showToast('Not enough history to suggest budgets yet');
}

/** Flags a box as holding something that isn't an amount (screen readers announce it), or clears the flag. */
function markInvalid(input, isInvalid) {
  if (isInvalid) input.setAttribute('aria-invalid', 'true');
  else input.removeAttribute('aria-invalid');
}

/** "Save budgets": checks every box, then saves the limits as a settings change and redraws. */
function saveBudgets(app) {
  const { totalInput, categoryInputs } = budgetInputs();

  const categories = {};
  let firstProblem = null;
  for (const input of categoryInputs) {
    const parsed = parseBudgetAmount(input.value);
    markInvalid(input, !parsed.isValid);
    if (!parsed.isValid) firstProblem ??= input;
    else if (parsed.value !== null) categories[input.dataset.category] = parsed.value;
  }

  const total = parseBudgetAmount(totalInput.value);
  markInvalid(totalInput, !total.isValid);
  if (!total.isValid) firstProblem ??= totalInput;

  if (firstProblem) {
    firstProblem.focus();
    app.showToast('Use amounts like 150 or 49.99');
    return;
  }

  changeSettings({ type: 'set-budgets', budgets: { total: total.value, categories } });
  closeTransactionSheet();
  app.rebuild();
  app.showToast(app.database?.source === 'demo' ? 'Budgets saved. In the demo they stay on this device.' : 'Budgets saved');
}
