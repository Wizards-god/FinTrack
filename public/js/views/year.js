// Year in review (/year?y=2026): a calendar year of spending on one page. The totals, month by month,
// where the money went, the places you went to most, a few highlights, your subscriptions and, when
// there is data for it, how the year compares with the one before. The numbers come from
// finance/year.js; this file lays them out.
//
// The data may start partway through a year, and the current year is still under way, so the page
// always says which days it covers ("so far", "since Jul 3"), and averages are per day covered.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import {
  countOf, formatDateRange, formatMoney, formatMonthAndYear, formatShortDate, formatShortMonthName, formatSignedMoney, splitMoney,
} from '../core/format.js';
import { groupColor, ONE_TIME_CATEGORY } from '../finance/kinds.js';
import { merchantHref } from '../finance/merchants.js';
import { referenceDate } from '../finance/spending.js';
import { netNote } from '../finance/totals.js';
import { yearInReview, yearsWithData } from '../finance/year.js';
import { categoryBars } from '../ui/charts/category-bars.js';
import { yearComparisonHtml } from '../ui/comparisons.js';
import { drawPairedColumns } from '../ui/charts/paired-columns.js';
import { openExportSheet } from '../ui/export-sheet.js';

// The month-by-month chart uses the same two colors as Flow: money in, and spending.
const MONEY_IN_COLOR = 'var(--palette-3)';
const SPENT_COLOR = 'var(--palette-2)';

// A change of less than this many percent reads as "about the same".
const ABOUT_THE_SAME_PERCENT = 2;

export function yearPage({ database, params }) {
  const years = yearsWithData(database);
  const year = chosenYear(database, years, params.get('y'));
  const review = year ? yearInReview(database, year) : null;
  if (!review) return noDataPage(years);

  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  ${toolbarHtml(review, years)}
  <div class="grid">
    ${heroCard(review)}
    <div class="stats span-6">
      ${moneyInTile(review)}
      ${leftOverTile(review)}
      ${purchasesTile(review)}
      ${regularChargesTile(review)}
    </div>
    ${monthsCard(review)}
    ${categoriesCard(review)}
    ${merchantsCard(review)}
    ${oneTimeCard(review)}
    ${yearComparisonHtml(database, year)}
    ${highlightsCard(review)}
    ${subscriptionsCard(review)}
    ${comparisonCard(review)}
  </div>`;

  const mount = (page) => drawMonthColumns(page.querySelector('#year-months'), review);

  // app.js escapes the title itself; the subtitle goes in as HTML, so it's escaped here.
  const subtitle = escapeHtml(formatDateRange(review.coveredFrom, review.coveredTo));
  return { title: 'Year in review', subtitle, html, mount };
}

/**
 * The buttons on this page, to be spread into app.js's ACTIONS. `app` is the object app.js gives every
 * feature module; app.database is the database being shown right now.
 *   data-action="export-year" data-year="2026"   opens the Export sheet with that year chosen
 */
export function yearActions(app) {
  return {
    'export-year': (button) => openExportSheet(app.database, { mode: 'year', year: button.dataset.year }),
  };
}

/* -------------------------------------------------------------------------- */
/* Which year                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * The year to show: the one in the address (?y=2025) if there is data for it, otherwise this year,
 * or the newest year with data when this year has none. Null when there is no data at all.
 */
function chosenYear(database, years, requestedYear) {
  if (requestedYear && years.includes(requestedYear)) return requestedYear;

  const thisYear = referenceDate(database).slice(0, 4);
  if (years.includes(thisYear)) return thisYear;
  return years[0] || null; // years are newest first
}

/** Shown when there are no transactions at all. */
function noDataPage(years) {
  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <section class="card">
    <div class="empty"><b>Nothing to look back on yet</b>Once FinTrack has some spending, the year shows up here.</div>
  </section>`;
  return { title: 'Year in review', subtitle: years.length ? '' : 'No data yet', html };
}

/* -------------------------------------------------------------------------- */
/* Top of the page                                                            */
/* -------------------------------------------------------------------------- */

/** The year switcher (only when more than one year has data) and the Export button (PDF or CSV). */
function toolbarHtml(review, years) {
  const switcher = years.length > 1
    ? `<div class="chips" role="group" aria-label="Year">${years.map((year) => yearChip(year, review.year)).join('')}</div>`
    : '<span></span>';

  return `<div class="year-toolbar">
    ${switcher}
    <button type="button" class="btn small" data-action="export-year" data-year="${escapeHtml(review.year)}">Export</button>
  </div>`;
}

/** One year in the switcher: a link to /year?y=2025, marked when it's the year on screen. */
function yearChip(year, shownYear) {
  const current = year === shownYear ? ' aria-current="page"' : '';
  return `<a class="chip" href="/year?y=${encodeURIComponent(year)}"${current}>${escapeHtml(year)}</a>`;
}

/** The big number: what you spent, with the daily average and where the data starts underneath. */
function heroCard(review) {
  const amount = splitMoney(review.spent);
  const label = review.isComplete ? `Spent in ${review.year}` : `Spent in ${review.year} so far`;

  const parts = [`<span><b class="num" style="color:var(--text)">${formatMoney(review.averagePerDay)}</b> a day</span>`];
  if (review.startsMidYear) parts.push(`<span>Your data starts ${escapeHtml(formatShortDate(review.coveredFrom))}</span>`);

  return `<section class="card hero span-6" aria-label="Spent in ${escapeHtml(review.year)}">
      <div>
        <div class="hero-label">${escapeHtml(label)}</div>
        <div class="hero-value num">${escapeHtml(amount.whole)}<span class="cents">${escapeHtml(amount.cents)}</span></div>
        ${setApartLine(review)}
      </div>
      <div class="hero-meta">${parts.join('')}</div>
    </section>`;
}

/** "+ $389.00 one-time + $1,200.00 housing" under the big number: both are left out of it. Nothing when there is neither. */
function setApartLine(review) {
  const lines = [];
  if (review.oneTime > 0.004) lines.push(`<span class="one-time-line">+ <span class="num">${formatMoney(review.oneTime)}</span> one-time</span>`);
  if (review.housing > 0.004) lines.push(`<span class="one-time-line">+ <span class="num">${formatMoney(review.housing)}</span> housing</span>`);
  return lines.length ? `<div class="apart-lines">${lines.join('')}</div>` : '';
}

/** A small figure card: label, number, note. `value` and `note` are HTML. */
function statTile(label, value, note) {
  return `<section class="card stat">
        <div class="stat-label">${label}</div>
        <div class="stat-value">${value}</div>
        <div class="stat-note">${note}</div>
      </section>`;
}

function moneyInTile(review) {
  return statTile('Money in', `<span class="num">${formatMoney(review.moneyIn)}</span>`, 'Income and family support');
}

function leftOverTile(review) {
  const colorClass = review.net > 0 ? 'positive' : '';
  return statTile('Left over', `<span class="num ${colorClass}">${formatSignedMoney(review.net)}</span>`, netNote(review.oneTime, review.housing));
}

function purchasesTile(review) {
  const quietDays = review.quietDayCount ? `${countOf(review.quietDayCount, 'day')} with no spending` : 'You spent every day';
  return statTile('Purchases', String(review.purchaseCount), escapeHtml(quietDays));
}

function regularChargesTile(review) {
  const { subscriptions } = review;
  const stillGoing = subscriptions.active.filter((item) => !item.isLapsed).length;
  if (!stillGoing) return statTile('Regular charges', '—', 'None found');
  return statTile('Regular charges', `<span class="num">${formatMoney(subscriptions.yearlyCost)}</span>`, `a year, from ${countOf(stillGoing, 'charge')}`);
}

/* -------------------------------------------------------------------------- */
/* Month by month                                                             */
/* -------------------------------------------------------------------------- */

function monthsCard(review) {
  const hasPartMonth = review.months.some((month) => !month.isFull);
  const partMonthNote = hasPartMonth
    ? '<p class="small-print insight-note">A month that isn’t over yet, or that starts before your data does, only shows part of a month.</p>'
    : '';

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Month by month</h2><p class="card-sub">Money in next to spending</p></div></div>
      <div id="year-months"></div>
      <div class="legend"><span><i style="background:${MONEY_IN_COLOR}"></i>Money in</span><span><i style="background:${SPENT_COLOR}"></i>Spending</span></div>
      ${partMonthNote}
    </section>`;
}

/** Two columns for each month. Hovering a month shows both amounts and the difference. */
function drawMonthColumns(chartElement, review) {
  drawPairedColumns(chartElement, {
    height: 220,
    left: { name: 'Money in', color: MONEY_IN_COLOR },
    right: { name: 'Spending', color: SPENT_COLOR },
    columns: review.months.map((month) => ({
      label: formatShortMonthName(month.month),
      title: month.isFull ? formatMonthAndYear(month.month) : `${formatMonthAndYear(month.month)} (part of the month)`,
      left: month.moneyIn,
      // The spending column is everything that went out, so its Net agrees with the Left over tile.
      right: month.spent + month.oneTime + month.housing,
      rightOneTime: month.oneTime,
      rightHousing: month.housing,
    })),
  });
}

/* -------------------------------------------------------------------------- */
/* Where it went                                                              */
/* -------------------------------------------------------------------------- */

function categoriesCard(review) {
  // Each bar opens that category's purchases in Activity. The from: and to: dates make Activity look
  // through every month in the year, not just the month its picker is on.
  const dateSearch = `from:${review.coveredFrom} to:${review.coveredTo}`;
  const rows = review.topCategories.map((entry) => ({
    label: entry.category,
    value: entry.amount,
    color: groupColor(entry.group),
    href: `/activity?cat=${encodeURIComponent(entry.category)}&q=${encodeURIComponent(dateSearch)}`,
  }));

  return `<section class="card span-6">
      <div class="card-head"><div><h2 class="card-title">Where it went</h2><p class="card-sub">Your biggest categories</p></div></div>
      ${categoryBars(rows, { total: review.spent })}
    </section>`;
}

function merchantsCard(review) {
  const head = '<div class="card-head"><div><h2 class="card-title">Your top places</h2><p class="card-sub">Where you spent the most. Tap one to see every visit.</p></div></div>';
  if (!review.topMerchants.length) {
    return `<section class="card span-6">${head}<div class="empty"><b>No spending yet</b>Nothing to rank.</div></section>`;
  }

  const rows = review.topMerchants.map((place) => `<a class="recurring-row" href="${escapeHtml(merchantHref(place.merchant))}">
      <span class="recurring-name"><span>${escapeHtml(place.merchant)}</span></span>
      <span class="recurring-meta">${escapeHtml(countOf(place.visits, 'visit'))} · ${escapeHtml(place.category)}</span>
      <span class="recurring-cost num">${formatMoney(place.total)}</span>
    </a>`);

  return `<section class="card span-6">${head}<div class="list">${rows.join('')}</div></section>`;
}

/**
 * The year's one-time purchases, listed apart because they are not in the numbers above:
 * date, merchant, the category each came from and the amount. Nothing at all when there are none.
 */
function oneTimeCard(review) {
  if (!review.oneTimePurchases.length) return '';

  const rows = review.oneTimePurchases.map((purchase) => `<a class="recurring-row" href="#" data-transaction-id="${escapeHtml(purchase.id)}">
      <span class="recurring-name"><span>${escapeHtml(purchase.merchant)}</span></span>
      <span class="recurring-meta">${escapeHtml(formatShortDate(purchase.date))}${purchase.wasCategory ? ` · was ${escapeHtml(purchase.wasCategory)}` : ''}</span>
      <span class="recurring-cost num">${formatMoney(purchase.amount)}</span>
    </a>`);

  return `<section class="card span-6">
      <div class="card-head"><div><h2 class="card-title">${escapeHtml(ONE_TIME_CATEGORY)}</h2><p class="card-sub">Not in the totals above</p></div></div>
      <div class="list">${rows.join('')}</div>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Highlights                                                                 */
/* -------------------------------------------------------------------------- */

function highlightsCard(review) {
  const head = '<div class="card-head"><div><h2 class="card-title">Highlights</h2><p class="card-sub">A few things that stand out</p></div></div>';
  if (!review.funFacts.length) {
    return `<section class="card span-6">${head}<div class="empty"><b>Not enough yet</b>Highlights appear once there are some purchases.</div></section>`;
  }

  // The facts are plain sentences with amounts written in, so the amounts get marked for "Hide amounts".
  const items = review.funFacts.map((fact) => `<li>${escapeHtmlMarkingAmounts(fact)}</li>`);
  return `<section class="card span-6">${head}<ul class="year-facts">${items.join('')}</ul></section>`;
}

/* -------------------------------------------------------------------------- */
/* Subscriptions                                                              */
/* -------------------------------------------------------------------------- */

function subscriptionsCard(review) {
  const head = '<div class="card-head"><div><h2 class="card-title">Subscriptions and bills</h2><p class="card-sub">Regular charges during the year</p></div></div>';
  const { subscriptions } = review;
  if (!subscriptions.active.length) {
    return `<section class="card span-6">${head}<div class="empty"><b>Nothing regular found</b>Bills and subscriptions show up once they’ve charged on a schedule a couple of times.</div></section>`;
  }

  const lead = `<p class="insight-lead">They charged <span class="num">${formatMoney(subscriptions.paidInYear)}</span> ${review.isComplete ? 'this year' : 'so far this year'}.</p>`;
  const startedNote = subscriptions.startedInYear.length ? ` ${countOf(subscriptions.startedInYear.length, 'charge')} started this year.` : '';
  const lapsedNote = subscriptions.lapsed.length ? ` ${countOf(subscriptions.lapsed.length, 'charge')} seem to have stopped.` : '';
  const note = startedNote || lapsedNote ? `<p class="small-print insight-note">${escapeHtml((startedNote + lapsedNote).trim())}</p>` : '';

  const rows = subscriptions.active.map(subscriptionRowHtml);
  return `<section class="card span-6">${head}${lead}${note}<div class="list" style="margin-top:10px">${rows.join('')}</div></section>`;
}

/** One recurring charge: its name and pills, how often and what it charged this year, and its yearly cost. */
function subscriptionRowHtml(item) {
  const pills = [];
  if (item.startedInYear) pills.push('<span class="pill accent">New this year</span>');
  if (item.isLapsed) pills.push('<span class="pill">Probably cancelled</span>');

  const cadence = item.cadence.charAt(0).toUpperCase() + item.cadence.slice(1);
  return `<a class="recurring-row ${item.isLapsed ? 'is-lapsed' : ''}" href="${escapeHtml(merchantHref(item.merchant))}">
      <span class="recurring-name"><span>${escapeHtml(item.merchant)}</span>${pills.join('')}</span>
      <span class="recurring-meta">${escapeHtml(cadence)} · <span class="num">${formatMoney(item.paidInYear)}</span> charged</span>
      <span class="recurring-cost"><span class="num">${formatMoney(item.yearlyCost)}</span><small>a year</small></span>
    </a>`;
}

/* -------------------------------------------------------------------------- */
/* Against last year                                                          */
/* -------------------------------------------------------------------------- */

/** The comparison with the year before. Nothing at all when the data has nothing for it. */
function comparisonCard(review) {
  const previous = review.previousYear;
  if (!previous) return '';

  const spanNote = previous.isSameSpan
    ? `The same days of ${previous.year} (${formatDateRange(previous.from, previous.to)}).`
    : `Only the days ${previous.year} has data for (${formatDateRange(previous.from, previous.to)}), so only the daily average is compared.`;

  // The totals are only a fair comparison over the same days. When last year's data covers fewer days
  // than this year's, the totals would differ just because of that, so we show the per-day row alone
  // (trimming this year to match would mean a second set of totals that no other part of the page shows).
  const rows = [comparisonRow('Spending a day', review.averagePerDay, previous.averagePerDay)];
  if (previous.isSameSpan) {
    rows.unshift(
      comparisonRow('Spending', review.spent, previous.spent),
      comparisonRow('Money in', review.moneyIn, previous.moneyIn),
    );
  }

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Compared with ${escapeHtml(previous.year)}</h2><p class="card-sub">${escapeHtml(spanNote)}</p></div></div>
      <p class="insight-lead">${escapeHtml(changeSentence(previous))}</p>
      <div class="year-compare" role="table">
        <div class="year-compare-row year-compare-head" role="row"><span role="columnheader"></span><span role="columnheader">${escapeHtml(review.year)}</span><span role="columnheader">${escapeHtml(previous.year)}</span></div>
        ${rows.join('')}
      </div>
    </section>`;
}

function comparisonRow(label, thisYearAmount, lastYearAmount) {
  return `<div class="year-compare-row" role="row">
      <span role="cell">${escapeHtml(label)}</span>
      <span class="num" role="cell">${formatMoney(thisYearAmount)}</span>
      <span class="num" role="cell">${formatMoney(lastYearAmount)}</span>
    </div>`;
}

/** "You’re spending 8% less each day than in 2025." */
function changeSentence(previous) {
  const percent = previous.spentChangePercent;
  if (percent === null) return `You didn’t spend anything in ${previous.year} to compare with.`;
  if (Math.abs(percent) < ABOUT_THE_SAME_PERCENT) return `You’re spending about the same each day as in ${previous.year}.`;
  return `You’re spending ${Math.abs(percent)}% ${percent < 0 ? 'less' : 'more'} each day than in ${previous.year}.`;
}
