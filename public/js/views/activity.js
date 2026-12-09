// Activity: every transaction, newest first, grouped by day, with search and filters.
// The filters live in the address bar (/activity?q=uber&cat=Transport), so a filtered view can be
// bookmarked and the Back button works. The search box understands filters of its own, like cat:food
// or >50 (see data/search-query.js), and any mix of filters can be saved as a chip to come back to.

import { escapeHtml, showToast } from '../core/dom.js';
import { countOf, formatDayHeading, formatMoney, formatMonthAndYear } from '../core/format.js';
import { groupBy, sumBy } from '../core/math.js';
import { accountName } from '../data/records.js';
import { changeSettings, currentSettings } from '../data/settings.js';
import { describeSearch, matchesSearch, parseSearch } from '../data/search-query.js';
import { EXCLUDED_KINDS, isSpendingKind } from '../finance/kinds.js';
import { isInPeriod, summarizeTransactions } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { transactionRow } from '../ui/transaction-row.js';

const SEARCH_DELAY_MS = 120; // wait for a pause in typing before filtering
const LONGEST_SUGGESTED_NAME = 40; // a suggested name for a saved search is cut short here, so its chip stays small
const LONGEST_NAME = 60; // the most you can type as a saved search's name

/** The "type" filter's choices, and which transaction kinds each one keeps. */
const TYPE_FILTERS = {
  '': { label: 'All types', kinds: null },
  spend: { label: 'Spending', kinds: ['spend', 'refund'] },
  in: { label: 'Money in', kinds: ['family', 'income'] },
  moves: { label: 'Transfers & card payments', kinds: ['transfer', 'card_payment'] },
  tuition: { label: 'Tuition', kinds: ['tuition'] },
  invest: { label: 'Invested', kinds: ['invest'] },
  void: { label: 'Cancelled', kinds: ['void'] },
  onetime: { label: 'One-time', kinds: ['one_off'] },
  housing: { label: 'Housing', kinds: ['housing'] }, // finds nothing when housing counts as regular spending
};

/** The filters and the short names they use in the address bar, in the order they appear there. */
const FILTER_PARAMS = { search: 'q', accountId: 'acct', category: 'cat', type: 'type', flaggedOnly: 'flag', hideTransfers: 'hide' };

/** The cheat-sheet under the search box: what to type, and what it finds. The full rules are in data/search-query.js. */
const SEARCH_TIPS = [
  ['coffee "gas station"', 'Words and phrases. Every one has to match'],
  ['12.50', 'An amount'],
  ['-starbucks  -cat:food', 'Leave out what matches. Works with any filter'],
  ['>50  <=20  =12.50  10..50', 'By amount, whether money went out or came in'],
  ['cat:food', 'A category or a whole group'],
  ['m:target  acct:card', 'A merchant, an account'],
  ['type:refund', 'spend, refund, in, family, income, transfer, card, tuition, invest, onetime, housing, void. type:spend doesn’t include one-time purchases, or housing while it is set apart from spending'],
  ['is:flagged', 'Also pending, excluded, in, out'],
  ['has:receipt', 'Also note, time'],
  ['on:2026-09-05  month:2026-09', 'A day or a month. Looks through every month'],
  ['from:2026-09-01  to:2026-09-30', 'A date range. A month like 2026-09 works too'],
  ['day:sat', 'A day of the week'],
  ['cat:"dining out"', 'Quotes keep spaces together'],
];

/* -------------------------------------------------------------------------- */
/* Questions typed into the search box                                        */
/* -------------------------------------------------------------------------- */

/** Words a question starts with. "how much did I spend on coffee" is a question for Ask, not a search for Activity. */
const QUESTION_OPENERS = /^(?:how|what|when|where|why|which|did|am|compare)\b/i;

/** True when the search box holds something that reads like a question ("how much on uber", "uber?"). */
function readsLikeAQuestion(text) {
  const trimmed = text.trim();
  return QUESTION_OPENERS.test(trimmed) || trimmed.endsWith('?');
}

/** The Ask page's address for a question. */
const askAddressFor = (text) => `/ask?q=${encodeURIComponent(text.trim())}`;

/* -------------------------------------------------------------------------- */
/* Filters                                                                    */
/* -------------------------------------------------------------------------- */

function readFilters(params) {
  return {
    search: params.get('q') || '',
    accountId: params.get('acct') || '',
    category: params.get('cat') || '',
    type: params.get('type') || '',
    flaggedOnly: params.get('flag') === '1',
    hideTransfers: params.get('hide') === '1',
  };
}

function filtersAsQueryString(filters) {
  const params = new URLSearchParams();
  for (const [filterName, paramName] of Object.entries(FILTER_PARAMS)) {
    const value = filters[filterName];
    if (value) params.set(paramName, value === true ? '1' : value);
  }
  return params.toString();
}

/**
 * The filters as address-bar text, tidied so the same filters always give the same text: extra spaces
 * in the search box don't count. That's how a saved search is recognised as the one on screen.
 * An empty result means no filter is on.
 */
function tidyQuery(queryString) {
  const filters = readFilters(new URLSearchParams(queryString));
  const tidySearch = filters.search.trim().replace(/\s+/g, ' ');
  return filtersAsQueryString({ ...filters, search: tidySearch });
}

function matchesType(transaction, type) {
  const kinds = TYPE_FILTERS[type]?.kinds;
  if (!kinds) return true;
  return transaction.parts.some((part) => kinds.includes(part.kind));
}

function hasCategory(transaction, category) {
  return transaction.category === category || transaction.parts.some((part) => part.category === category);
}

/** True when a transaction gets through the dropdowns, the two toggles and the search box. */
function passesFilters(database, transaction, filters, parsedSearch) {
  if (filters.accountId && transaction.accountId !== filters.accountId) return false;
  if (filters.category && !hasCategory(transaction, filters.category)) return false;
  if (!matchesType(transaction, filters.type)) return false;
  if (filters.flaggedOnly && !transaction.flag) return false;
  if (filters.hideTransfers && transaction.isExcluded) return false;
  return matchesSearch(transaction, parsedSearch, database);
}

/**
 * The transactions that pass every filter, in the period picked at the top. A search with a date in
 * it (on:, from:, to:, month:) looks through every month instead: the date you typed wins over the picker.
 */
function filterTransactions(database, period, filters, parsedSearch) {
  return database.transactions.filter((transaction) => (parsedSearch.usesDates || isInPeriod(transaction, period))
    && passesFilters(database, transaction, filters, parsedSearch));
}

/* -------------------------------------------------------------------------- */
/* Drawing                                                                    */
/* -------------------------------------------------------------------------- */

/** The list, with a heading for each day showing what was spent that day. */
function transactionListHtml(database, transactions, parsedSearch) {
  if (!transactions.length) {
    // type:housing finds nothing while housing counts as regular spending (its rows are plain spending then), so say where to look.
    const asksForHousingType = parsedSearch.terms.some((term) => term.field === 'type' && !term.negated && term.kinds?.includes('housing'));
    const hint = database.housingIsRegular && asksForHousingType
      ? 'Housing counts as regular spending now, so try cat:Housing.'
      : 'Try another period or clear a filter.';
    return `<div class="empty"><b>No matches</b>${hint}</div>`;
  }

  let html = '';
  for (const [date, transactionsThatDay] of groupBy(transactions, (transaction) => transaction.date)) {
    const spentThatDay = sumBy(transactionsThatDay, (transaction) => sumBy(transaction.parts.filter((part) => isSpendingKind(part.kind)), (part) => -part.amount));
    html += `<div class="day-heading"><span>${escapeHtml(formatDayHeading(date))}</span><span class="num">${spentThatDay > 0.004 ? `${formatMoney(spentThatDay)} spent` : ''}</span></div>`;
    html += transactionsThatDay.map((transaction) => transactionRow(database, transaction)).join('');
  }
  return html;
}

function summaryLine(database, transactions, period, parsedSearch) {
  const totals = summarizeTransactions(database, transactions);
  let line = `${countOf(transactions.length, 'transaction')} · <span class="num">${formatMoney(totals.spent)}</span> spent · <span class="num">${formatMoney(totals.moneyIn)}</span> in`;
  if (totals.oneTime > 0.004) line += ` · <span class="num">${formatMoney(totals.oneTime)}</span> one-time`;
  if (totals.housing > 0.004) line += ` · <span class="num">${formatMoney(totals.housing)}</span> housing`;

  // The list reaches outside the month shown at the top, so say why.
  const dateTerm = parsedSearch.terms.find((term) => term.field === 'date');
  if (dateTerm && period.mode === 'month') line += ` · Searching all months because of ${escapeHtml(dateTerm.operator)}:`;

  return line;
}

/** What couldn't be read in the search box, one line each. */
function problemsHtml(problems) {
  return problems.map((problem) => `<div>${escapeHtml(problem)}</div>`).join('');
}

function searchTipsHtml() {
  const rows = SEARCH_TIPS.map(([example, meaning]) => `<dt><code>${escapeHtml(example)}</code></dt><dd>${escapeHtml(meaning)}</dd>`);
  return `<details class="search-tips"><summary>Search tips</summary><dl class="search-tips-list">${rows.join('')}</dl></details>`;
}

/* -------------------------------------------------------------------------- */
/* Saved searches                                                             */
/* -------------------------------------------------------------------------- */

/** Your saved searches, in the order you saved them: [{ name, query }]. They are part of your settings (data/settings.js). */
function readSavedSearches() {
  return currentSettings().savedSearches;
}

/**
 * Saves a set of filters under a name. Saving the same filters again, or reusing a name, replaces the
 * old one, so the row never shows two chips that look alike (the settings do that: data/settings.js).
 */
function saveSearch(name, query) {
  changeSettings({ type: 'save-search', name, query });
}

/** Deleting goes by name as well as position, so it still hits the right search if another device changed the list. */
function deleteSavedSearch(index) {
  const name = readSavedSearches()[index]?.name;
  changeSettings({ type: 'delete-search', name, index });
}

/**
 * The row of saved-search chips. Tapping a chip's name opens its filters (a normal link, so app.js
 * redraws the page); the × deletes it. The chip matching what's on screen is highlighted.
 */
function savedSearchesHtml(savedSearches, currentQuery) {
  const chips = savedSearches.map((saved, index) => {
    const isOnScreen = tidyQuery(saved.query) === currentQuery;
    const deleteLabel = escapeHtml(`Delete saved search ${saved.name}`);
    return `<span class="chip saved-search ${isOnScreen ? 'active' : ''}">`
      + `<a href="/activity?${escapeHtml(saved.query)}" ${isOnScreen ? 'aria-current="true"' : ''}>${escapeHtml(saved.name)}</a>`
      + `<button type="button" class="saved-search-delete" data-delete-saved-search="${index}" aria-label="${deleteLabel}">${ICONS.close}</button>`
      + '</span>';
  });
  return `<span class="saved-searches-label">Saved:</span>${chips.join('')}`;
}

/**
 * The name offered when you save: the search described in words, then the dropdowns and toggles,
 * e.g. "Over $50 · in food · Demo Card · Flagged".
 */
function suggestedName(database, filters) {
  const parsedSearch = parseSearch(filters.search);
  const pieces = [];
  if (parsedSearch.terms.length) pieces.push(describeSearch(parsedSearch));
  if (filters.accountId) pieces.push(accountName(database, filters.accountId));
  if (filters.category) pieces.push(filters.category);
  if (filters.type) pieces.push(TYPE_FILTERS[filters.type]?.label || filters.type);
  if (filters.flaggedOnly) pieces.push('Flagged');
  if (filters.hideTransfers) pieces.push('No transfers');

  const name = pieces.join(' · ') || 'My search';
  if (name.length <= LONGEST_SUGGESTED_NAME) return name;
  return `${name.slice(0, LONGEST_SUGGESTED_NAME - 1).trimEnd()}…`;
}

/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

export function activityPage({ database, period, params }) {
  const filters = readFilters(params);
  const parsedSearch = parseSearch(filters.search);
  const categoryNames = [...database.categories.values()].filter((category) => !EXCLUDED_KINDS.has(category.kind)).map((category) => category.name);
  const accounts = [...database.accounts.values()];
  const matching = filterTransactions(database, period, filters, parsedSearch);
  const savedSearches = readSavedSearches();
  const currentQuery = tidyQuery(filtersAsQueryString(filters));

  const accountOptions = accounts.map((account) => `<option value="${escapeHtml(account.id)}" ${account.id === filters.accountId ? 'selected' : ''}>${escapeHtml(account.name)}</option>`).join('');
  const categoryOptions = categoryNames.map((name) => `<option ${name === filters.category ? 'selected' : ''}>${escapeHtml(name)}</option>`).join('');
  const typeOptions = Object.entries(TYPE_FILTERS).map(([value, { label }]) => `<option value="${value}" ${value === filters.type ? 'selected' : ''}>${escapeHtml(label)}</option>`).join('');

  // Rows that come and go use the hidden attribute (see .activity-tools [hidden] in the CSS).
  const hideProblems = parsedSearch.problems.length ? '' : 'hidden';
  const hideSavedRow = savedSearches.length ? '' : 'hidden';
  const hideSaveButton = currentQuery ? '' : 'hidden'; // nothing to save until some filter is on

  const html = `
  <section class="card">
    <div class="activity-tools" style="display:flex;flex-direction:column;gap:12px;margin-bottom:8px">
      <div>
        <label class="search">${ICONS.search}<span class="visually-hidden">Search</span><input id="activity-search" type="search" placeholder="Search merchant, note, amount, or try cat:food >20" value="${escapeHtml(filters.search)}" autocomplete="off"></label>
        <a class="card-link ask-hint" id="activity-ask-hint" href="${escapeHtml(askAddressFor(filters.search))}" ${readsLikeAQuestion(filters.search) ? '' : 'hidden'}>Ask this instead →</a>
        <div class="search-problems" id="search-problems" role="status" ${hideProblems}>${problemsHtml(parsedSearch.problems)}</div>
        ${searchTipsHtml()}
      </div>
      <div class="chips">
        <select class="chip ${filters.accountId ? 'active' : ''}" id="filter-account" aria-label="Account"><option value="">All accounts</option>${accountOptions}</select>
        <select class="chip ${filters.category ? 'active' : ''}" id="filter-category" aria-label="Category"><option value="">All categories</option>${categoryOptions}</select>
        <select class="chip ${filters.type ? 'active' : ''}" id="filter-type" aria-label="Type">${typeOptions}</select>
        <button type="button" class="chip" id="filter-flagged" aria-pressed="${filters.flaggedOnly}">Flagged</button>
        <button type="button" class="chip" id="filter-hide-transfers" aria-pressed="${filters.hideTransfers}">Hide transfers</button>
      </div>
      <div class="chips saved-searches" id="saved-searches" ${hideSavedRow}>${savedSearchesHtml(savedSearches, currentQuery)}</div>
      <div class="activity-summary-row">
        <div class="card-sub" id="activity-summary">${summaryLine(database, matching, period, parsedSearch)}</div>
        <button type="button" class="btn small" id="save-search-open" ${hideSaveButton}>Save search</button>
      </div>
      <form class="save-search-form" id="save-search-form" hidden>
        <label class="visually-hidden" for="save-search-name">Name for this search</label>
        <input id="save-search-name" type="text" maxlength="${LONGEST_NAME}" autocomplete="off" enterkeyhint="done">
        <button type="submit" class="btn small primary">Save</button>
        <button type="button" class="btn small ghost" id="save-search-cancel">Cancel</button>
      </form>
    </div>
    <div class="list" id="activity-list">${transactionListHtml(database, matching, parsedSearch)}</div>
  </section>`;

  const mount = (page) => {
    const find = (selector) => page.querySelector(selector);
    const saveForm = find('#save-search-form');
    const saveButton = find('#save-search-open');
    const nameInput = find('#save-search-name');
    const queryOnScreen = () => tidyQuery(filtersAsQueryString(filters));

    /** Redraws the saved-search chips, and shows "Save search" only while some filter is on. */
    const refreshSavedSearches = () => {
      const savedNow = readSavedSearches();
      const savedRow = find('#saved-searches');
      savedRow.innerHTML = savedSearchesHtml(savedNow, queryOnScreen());
      savedRow.hidden = !savedNow.length;

      const anyFilterOn = Boolean(queryOnScreen());
      if (!anyFilterOn) saveForm.hidden = true; // nothing left to save
      saveButton.hidden = !anyFilterOn || !saveForm.hidden;
    };

    const refresh = () => {
      const queryString = filtersAsQueryString(filters);
      // Update the address bar without adding a history entry for every keystroke.
      history.replaceState(history.state, '', `/activity${queryString ? `?${queryString}` : ''}`);

      const search = parseSearch(filters.search);
      const results = filterTransactions(database, period, filters, search);
      find('#activity-list').innerHTML = transactionListHtml(database, results, search);
      find('#activity-summary').innerHTML = summaryLine(database, results, period, search);

      const askHint = find('#activity-ask-hint');
      askHint.hidden = !readsLikeAQuestion(filters.search);
      askHint.setAttribute('href', askAddressFor(filters.search));

      const problemsBox = find('#search-problems');
      problemsBox.innerHTML = problemsHtml(search.problems);
      problemsBox.hidden = !search.problems.length;

      find('#filter-account').classList.toggle('active', Boolean(filters.accountId));
      find('#filter-category').classList.toggle('active', Boolean(filters.category));
      find('#filter-type').classList.toggle('active', Boolean(filters.type));
      refreshSavedSearches();
    };

    let searchTimer;
    find('#activity-search').addEventListener('input', (event) => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        filters.search = event.target.value;
        refresh();
      }, SEARCH_DELAY_MS);
    });
    find('#filter-account').addEventListener('change', (event) => { filters.accountId = event.target.value; refresh(); });
    find('#filter-category').addEventListener('change', (event) => { filters.category = event.target.value; refresh(); });
    find('#filter-type').addEventListener('change', (event) => { filters.type = event.target.value; refresh(); });

    for (const [buttonId, filterName] of [['#filter-flagged', 'flaggedOnly'], ['#filter-hide-transfers', 'hideTransfers']]) {
      find(buttonId).addEventListener('click', (event) => {
        filters[filterName] = !filters[filterName];
        event.currentTarget.setAttribute('aria-pressed', String(filters[filterName]));
        refresh();
      });
    }

    // Saving: "Save search" swaps itself for a small form with a name already filled in.
    const openSaveForm = () => {
      nameInput.value = suggestedName(database, filters);
      saveForm.hidden = false;
      saveButton.hidden = true;
      nameInput.focus();
      nameInput.select();
    };

    const closeSaveForm = () => {
      saveForm.hidden = true;
      refreshSavedSearches();
      if (!saveButton.hidden) saveButton.focus();
    };

    saveButton.addEventListener('click', openSaveForm);
    find('#save-search-cancel').addEventListener('click', closeSaveForm);

    // Enter submits the form; Escape backs out of it.
    nameInput.addEventListener('keydown', (event) => {
      if (event.key !== 'Escape') return;
      event.preventDefault();
      closeSaveForm();
    });

    saveForm.addEventListener('submit', (event) => {
      event.preventDefault(); // stay on the page; the search is saved with your settings
      const name = nameInput.value.trim() || suggestedName(database, filters);
      saveSearch(name, queryOnScreen());
      closeSaveForm();
      showToast(`Saved “${name}”`);
    });

    find('#saved-searches').addEventListener('click', (event) => {
      const deleteButton = event.target.closest('[data-delete-saved-search]');
      if (!deleteButton) return;
      const index = Number(deleteButton.dataset.deleteSavedSearch);
      const name = readSavedSearches()[index]?.name || 'search';
      deleteSavedSearch(index);
      refreshSavedSearches();

      // The button that had focus is gone. Hand focus to the chip that took its place, or, when that
      // was the last one, to "Save search", so keyboard and screen-reader users don't lose their place.
      const remainingChips = find('#saved-searches').querySelectorAll('a');
      if (remainingChips.length) remainingChips[Math.min(index, remainingChips.length - 1)].focus({ preventScroll: true });
      else if (!saveButton.hidden) saveButton.focus({ preventScroll: true });
      showToast(`Deleted “${name}”`);
    });
  };

  const subtitle = period.mode === 'month' ? escapeHtml(formatMonthAndYear(period.month)) : 'All time';
  return { title: 'Activity', subtitle, html, mount };
}
