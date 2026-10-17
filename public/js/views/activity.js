// Activity: every transaction, newest first, grouped by day, with search and filters.
// The filters live in the address bar (#/activity?q=uber&cat=Transport), so a filtered view can be
// bookmarked and the Back button works.

import { escapeHtml } from '../core/dom.js';
import { countOf, formatDayHeading, formatMoney, formatMonthAndYear } from '../core/format.js';
import { groupBy, sumBy } from '../core/math.js';
import { EXCLUDED_KINDS, isSpendingKind } from '../finance/kinds.js';
import { isInPeriod, summarizeTransactions } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { transactionRow } from '../ui/transaction-row.js';

const SEARCH_DELAY_MS = 120; // wait for a pause in typing before filtering

/** The "type" filter's choices, and which transaction kinds each one keeps. */
const TYPE_FILTERS = {
  '': { label: 'All types', kinds: null },
  spend: { label: 'Spending', kinds: ['spend', 'refund'] },
  in: { label: 'Money in', kinds: ['family', 'income'] },
  moves: { label: 'Transfers & card payments', kinds: ['transfer', 'card_payment'] },
  tuition: { label: 'Tuition', kinds: ['tuition'] },
  invest: { label: 'Invested', kinds: ['invest'] },
  void: { label: 'Cancelled', kinds: ['void'] },
};

/** The filters and the short names they use in the address bar, in the order they appear there. */
const FILTER_PARAMS = { search: 'q', accountId: 'acct', category: 'cat', type: 'type', flaggedOnly: 'flag', hideTransfers: 'hide' };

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

function matchesType(transaction, type) {
  const kinds = TYPE_FILTERS[type]?.kinds;
  if (!kinds) return true;
  return transaction.parts.some((part) => kinds.includes(part.kind));
}

/** Every word you type must appear in the transaction's text, or in its amount ("12.5" finds $12.50). */
function matchesSearch(transaction, words) {
  return words.every((word) => transaction.searchText.includes(word) || String(Math.abs(transaction.amount)).includes(word));
}

function filterTransactions(database, period, filters) {
  const words = filters.search.trim().toLowerCase().split(/\s+/).filter(Boolean);
  return database.transactions.filter((transaction) => isInPeriod(transaction, period)
    && (!filters.accountId || transaction.accountId === filters.accountId)
    && (!filters.category || transaction.category === filters.category || transaction.parts.some((part) => part.category === filters.category))
    && matchesType(transaction, filters.type)
    && (!filters.flaggedOnly || transaction.flag)
    && (!filters.hideTransfers || !transaction.isExcluded)
    && matchesSearch(transaction, words));
}

/** The list, with a heading for each day showing what was spent that day. */
function transactionListHtml(database, transactions) {
  if (!transactions.length) return '<div class="empty"><b>No matches</b>Try another period or clear a filter.</div>';

  let html = '';
  for (const [date, transactionsThatDay] of groupBy(transactions, (transaction) => transaction.date)) {
    const spentThatDay = sumBy(transactionsThatDay, (transaction) => sumBy(transaction.parts.filter((part) => isSpendingKind(part.kind)), (part) => -part.amount));
    html += `<div class="day-heading"><span>${escapeHtml(formatDayHeading(date))}</span><span class="num">${spentThatDay > 0.004 ? `${formatMoney(spentThatDay)} spent` : ''}</span></div>`;
    html += transactionsThatDay.map((transaction) => transactionRow(database, transaction)).join('');
  }
  return html;
}

function summaryLine(database, transactions) {
  const totals = summarizeTransactions(database, transactions);
  return `${countOf(transactions.length, 'transaction')} · <span class="num">${formatMoney(totals.spent)}</span> spent · <span class="num">${formatMoney(totals.moneyIn)}</span> in`;
}

export function activityPage({ database, period, params }) {
  const filters = readFilters(params);
  const categoryNames = [...database.categories.values()].filter((category) => !EXCLUDED_KINDS.has(category.kind)).map((category) => category.name);
  const accounts = [...database.accounts.values()];
  const matching = filterTransactions(database, period, filters);

  const accountOptions = accounts.map((account) => `<option value="${escapeHtml(account.id)}" ${account.id === filters.accountId ? 'selected' : ''}>${escapeHtml(account.name)}</option>`).join('');
  const categoryOptions = categoryNames.map((name) => `<option ${name === filters.category ? 'selected' : ''}>${escapeHtml(name)}</option>`).join('');
  const typeOptions = Object.entries(TYPE_FILTERS).map(([value, { label }]) => `<option value="${value}" ${value === filters.type ? 'selected' : ''}>${escapeHtml(label)}</option>`).join('');

  const html = `
  <section class="card rise">
    <div style="display:flex;flex-direction:column;gap:12px;margin-bottom:8px">
      <label class="search">${ICONS.search}<span class="visually-hidden">Search</span><input id="activity-search" type="search" placeholder="Search merchant, note, receipt item, amount…" value="${escapeHtml(filters.search)}" autocomplete="off"></label>
      <div class="chips">
        <select class="chip ${filters.accountId ? 'active' : ''}" id="filter-account" aria-label="Account"><option value="">All accounts</option>${accountOptions}</select>
        <select class="chip ${filters.category ? 'active' : ''}" id="filter-category" aria-label="Category"><option value="">All categories</option>${categoryOptions}</select>
        <select class="chip ${filters.type ? 'active' : ''}" id="filter-type" aria-label="Type">${typeOptions}</select>
        <button type="button" class="chip" id="filter-flagged" aria-pressed="${filters.flaggedOnly}">Flagged</button>
        <button type="button" class="chip" id="filter-hide-transfers" aria-pressed="${filters.hideTransfers}">Hide transfers</button>
      </div>
      <div class="card-sub" id="activity-summary">${summaryLine(database, matching)}</div>
    </div>
    <div class="list" id="activity-list">${transactionListHtml(database, matching)}</div>
  </section>`;

  const mount = (page) => {
    const find = (selector) => page.querySelector(selector);

    const refresh = () => {
      const queryString = filtersAsQueryString(filters);
      // Update the address bar without adding a history entry for every keystroke.
      history.replaceState(history.state, '', `#/activity${queryString ? `?${queryString}` : ''}`);
      const results = filterTransactions(database, period, filters);
      find('#activity-list').innerHTML = transactionListHtml(database, results);
      find('#activity-summary').innerHTML = summaryLine(database, results);
      find('#filter-account').classList.toggle('active', Boolean(filters.accountId));
      find('#filter-category').classList.toggle('active', Boolean(filters.category));
      find('#filter-type').classList.toggle('active', Boolean(filters.type));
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
  };

  const subtitle = period.mode === 'month' ? escapeHtml(formatMonthAndYear(period.month)) : 'All time';
  return { title: 'Activity', subtitle, html, mount };
}
