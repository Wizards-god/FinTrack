// One merchant's page (/merchant?m=campus%20burrito): how much you've spent there, how often you go,
// how that changed month by month, and every purchase. Opened from Insights, Compare and the detail sheet.

import { escapeHtml } from '../core/dom.js';
import {
  countOf, formatMoney, formatMonthAndYear, formatMonthName, formatShortDate, formatShortMonthName, splitMoney,
} from '../core/format.js';
import { groupBy, sumBy } from '../core/math.js';
import { groupColor } from '../finance/kinds.js';
import { merchantDetail } from '../finance/merchants.js';
import { findRecurring } from '../finance/recurring.js';
import { referenceDate, spendingIn } from '../finance/spending.js';
import { drawStackedColumns } from '../ui/charts/stacked-columns.js';
import { merchantComparisonHtml } from '../ui/comparisons.js';
import { transactionRow } from '../ui/transaction-row.js';

const MONTHS_IN_CHART = 12; // the chart shows up to a year; the list underneath has everything
const LESS_THAN_HALF_A_CENT = 0.004; // a month that came to less than this counts as nothing
const AVERAGE_DAYS_IN_MONTH = 30.44; // 365.25 days ÷ 12 months

// How the "How often" tile words the visits per month (see visitsPerMonthText).
const FEW_TIMES_A_MONTH_FROM = 1.5; // 1.5 or more a month reads as "About 2× a month", "About 5× a month"…
const ONCE_A_MONTH_FROM = 0.75; // 0.75 up to 1.5 reads as "About once a month"; below that it's counted per year
const SHORTEST_GAP_DAYS = 0.1; // several visits a day: keeps the visits-per-month sum away from dividing by zero

export function merchantPage({ database, params }) {
  const today = referenceDate(database);
  const detail = merchantDetail(database, params.get('m') || '');
  if (!detail) return unknownMerchantPage();

  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <div class="grid">
    ${spentHero(detail, today)}
    <div class="stats span-6">
      ${visitsTile(detail)}
      ${averageTile(detail)}
      ${howOftenTile(detail)}
      ${shareTile(detail)}
    </div>

    ${merchantComparisonHtml(detail)}

    ${recurringCard(database, detail, today)}

    <section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Month by month</h2><p class="card-sub">Spending here each month, refunds taken off</p></div></div>
      <div id="merchant-months"></div>
      ${busiestMonthCaption(detail)}
      <div class="legend"><span><i style="background:${groupColor(detail.group)}"></i>${escapeHtml(detail.category)}</span></div>
    </section>

    ${transactionsCard(database, detail)}
  </div>`;

  const mount = (page) => drawMonthlyColumns(page.querySelector('#merchant-months'), detail);

  // app.js escapes the title itself; the subtitle goes in as HTML, so it's escaped here.
  return { title: detail.merchant, subtitle: subtitleHtml(detail, today), html, mount };
}

/** Shown when the link names a merchant that isn't in your spending (an old link, or a name that changed). */
function unknownMerchantPage() {
  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <section class="card">
    <div class="empty"><b>No purchases here</b>Nothing in your spending matches this place. Its name may have changed since this link was made.</div>
  </section>`;
  return { title: 'Merchant', subtitle: 'Nothing to show', html };
}

/** "Dining Out · 14 visits since Jul 22" */
function subtitleHtml(detail, today) {
  if (!detail.count && (detail.oneTime || detail.housing)) return `${escapeHtml(detail.category)} · ${onlySetApartWords(detail)} only`;
  if (!detail.count) return `${escapeHtml(detail.category)} · refunds only`;
  return `${escapeHtml(detail.category)} · ${countOf(detail.count, 'visit')} since ${escapeHtml(shortDateWithYear(detail.firstDate, today))}`;
}

/** "Jul 22", or "Jul 22, 2025" when the day isn't in the current year. */
function shortDateWithYear(isoDate, today) {
  const year = isoDate.slice(0, 4);
  return year === today.slice(0, 4) ? formatShortDate(isoDate) : `${formatShortDate(isoDate)}, ${year}`;
}

/** The big number: everything you've spent here, with this month's part and the biggest purchase underneath. */
function spentHero(detail, today) {
  const amount = splitMoney(detail.total);

  const thisMonth = detail.byMonth.find((entry) => entry.month === today.slice(0, 7));
  const thisMonthPart = thisMonth
    ? `<span><b class="num" style="color:var(--text)">${formatMoney(thisMonth.total)}</b> in ${escapeHtml(formatMonthName(thisMonth.month))}</span>`
    : '';

  // The biggest purchase opens in the detail sheet (app.js handles any data-transaction-id click).
  const largest = detail.largest;
  const largestPart = largest
    ? `<a href="#" data-transaction-id="${escapeHtml(largest.id)}" style="text-decoration:none">Biggest <b class="num" style="color:var(--text)">${formatMoney(spendingIn(largest))}</b> on ${escapeHtml(formatShortDate(largest.date))} →</a>`
    : '';

  // One-time purchases and housing are not in "Spent here"; they're named under it when there are any.
  const setApartParts = [];
  if (detail.oneTime > 0.004) setApartParts.push(`<span class="one-time-line">+ <span class="num">${formatMoney(detail.oneTime)}</span> one-time</span>`);
  if (detail.housing > 0.004) setApartParts.push(`<span class="one-time-line">+ <span class="num">${formatMoney(detail.housing)}</span> housing</span>`);
  const setApartPart = setApartParts.length ? `<div class="apart-lines">${setApartParts.join('')}</div>` : '';

  return `<section class="card hero span-6" aria-label="Spent here">
      <div>
        <div class="hero-label">Spent here, all time</div>
        <div class="hero-value num">${escapeHtml(amount.whole)}<span class="cents">${escapeHtml(amount.cents)}</span></div>
        ${setApartPart}
      </div>
      <div class="hero-meta">${thisMonthPart}${largestPart}</div>
    </section>`;
}

/** A small figure card: label, number, note. `value` and `note` are HTML. */
function statTile(label, value, note) {
  return `<section class="card stat">
        <div class="stat-label">${label}</div>
        <div class="stat-value">${value}</div>
        <div class="stat-note">${note}</div>
      </section>`;
}

/** What a place with no regular purchases has instead: "one-time purchases", "housing payments" or both. */
function onlySetApartWords(detail) {
  if (detail.oneTime && detail.housing) return 'one-time and housing purchases';
  return detail.housing ? 'housing payments' : 'one-time purchases';
}

/** Why a place has no regular purchases to average: only one-time or housing ones, or just a refund. */
function noPurchasesNote(detail) {
  return detail.oneTime || detail.housing ? `Only ${onlySetApartWords(detail)}` : 'No purchases yet';
}

function visitsTile(detail) {
  // A place with only a refund on record has no visits; its date is the refund's.
  if (!detail.count && (detail.oneTime || detail.housing)) {
    const what = detail.oneTime ? 'One-time purchase' : 'Housing payment';
    return statTile('Visits', '0', `${what} on ${escapeHtml(formatShortDate(detail.lastDate))}`);
  }
  if (!detail.count) return statTile('Visits', '0', `Refund on ${escapeHtml(formatShortDate(detail.lastDate))}`);
  return statTile('Visits', String(detail.count), `Latest on ${escapeHtml(formatShortDate(detail.lastDate))}`);
}

function averageTile(detail) {
  if (!detail.count) return statTile('Average', '—', noPurchasesNote(detail));
  return statTile(
    'Average',
    `<span class="num">${formatMoney(detail.averageTicket)}</span>`,
    `Median <span class="num">${formatMoney(detail.medianTicket)}</span>`,
  );
}

/**
 * How often you go: "Every 6 days", with "About 5× a month" underneath.
 * Both lines come from the average gap between visits, so they always agree.
 */
function howOftenTile(detail) {
  if (!detail.count) return statTile('How often', '—', noPurchasesNote(detail));
  if (detail.averageDaysBetween == null) {
    return statTile('How often', 'Once so far', `On ${escapeHtml(formatShortDate(detail.firstDate))}`);
  }

  // Every visit on the same day: there's no rhythm to describe yet.
  if (detail.firstDate === detail.lastDate) {
    return statTile('How often', 'All on one day', `${countOf(detail.count, 'visit')} on ${escapeHtml(formatShortDate(detail.firstDate))}`);
  }

  const days = Math.round(detail.averageDaysBetween);
  const value = days <= 1 ? 'Every day or so' : `Every ${days} days`;
  const visitsPerMonth = AVERAGE_DAYS_IN_MONTH / Math.max(detail.averageDaysBetween, SHORTEST_GAP_DAYS);
  return statTile('How often', value, visitsPerMonthText(visitsPerMonth));
}

/** 5.2 → "About 5× a month", 1.1 → "About once a month", 0.3 → "About 4× a year". */
function visitsPerMonthText(visitsPerMonth) {
  if (visitsPerMonth >= FEW_TIMES_A_MONTH_FROM) return `About ${Math.round(visitsPerMonth)}× a month`;
  if (visitsPerMonth >= ONCE_A_MONTH_FROM) return 'About once a month';

  const visitsPerYear = Math.max(Math.round(visitsPerMonth * 12), 1);
  return visitsPerYear === 1 ? 'About once a year' : `About ${visitsPerYear}× a year`;
}

/** This merchant's part of all your spending, and where it ranks: "12%", "#2 of 23 places". */
function shareTile(detail) {
  if (!detail.rank) return statTile('Share of spending', '—', 'Not in regular spending');
  return statTile(
    'Share of spending',
    `<span class="num">${escapeHtml(formatShare(detail.shareOfSpending))}</span>`,
    `#${detail.rank} of ${countOf(detail.merchantCount, 'place')}`,
  );
}

/** 0.123 → "12%". Anything above zero but under half a percent shows as "<1%" rather than a misleading "0%". */
function formatShare(share) {
  const percent = share * 100;
  if (percent > 0 && percent < 0.5) return '<1%';
  return `${Math.round(percent)}%`;
}

/**
 * "Comes back on a schedule": what the app knows about this place charging you regularly (how often, the
 * price, what it costs a month, when it's next). Nothing at all when this place isn't a recurring charge.
 */
function recurringCard(database, detail, today) {
  const item = findRecurring(database, { today }).find((charge) => charge.key === detail.key);
  if (!item) return '';

  // The price, with what changed when it did.
  const price = item.priceChange
    ? `was <span class="num">${formatMoney(item.priceChange.from)}</span>, now <span class="num">${formatMoney(item.priceChange.to)}</span>`
    : `usually <span class="num">${formatMoney(item.typicalAmount)}</span>`;

  // Never print a date that has passed as "next": a late charge is "due", a lapsed one shows when it last came.
  let whenLabel = 'Next charge';
  let whenValue = formatShortDate(item.nextDate);
  if (item.isLapsed) {
    whenLabel = 'Last charged';
    whenValue = formatShortDate(item.lastDate);
  } else if (item.isOverdue) {
    whenLabel = 'Due';
    whenValue = `${formatShortDate(item.nextDate)}, not charged yet`;
  }

  const cadence = item.cadence.charAt(0).toUpperCase() + item.cadence.slice(1);
  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Comes back on a schedule</h2><p class="card-sub">${item.isLapsed ? 'Probably cancelled' : 'Found across all your history'}</p></div></div>
      <dl class="detail-list">
        <dt>How often</dt><dd>${escapeHtml(cadence)}</dd>
        <dt>Price</dt><dd>${price}</dd>
        <dt>Costs about</dt><dd><span class="num">${formatMoney(item.monthlyCost)}</span> a month</dd>
        <dt>${whenLabel}</dt><dd>${escapeHtml(whenValue)}</dd>
      </dl>
    </section>`;
}

/**
 * The tallest month in words, under the chart: "Most in October 2026: $212.40 over 6 visits". It says
 * nothing when no month came to more than half a cent (a place with only refunds).
 */
function busiestMonthCaption(detail) {
  let busiest = null;
  for (const entry of detail.byMonth.slice(-MONTHS_IN_CHART)) {
    if (!busiest || entry.total > busiest.total) busiest = entry; // the earliest wins a tie
  }
  if (!busiest || busiest.total <= LESS_THAN_HALF_A_CENT) return '';

  return `<p class="small-print" style="margin:12px 0 0">Most in ${escapeHtml(formatMonthAndYear(busiest.month))}: <span class="num">${formatMoney(busiest.total)}</span> over ${escapeHtml(countOf(busiest.count, 'visit'))}</p>`;
}

/** One column per month in the merchant's group color. Hovering a column shows the amount and the number of visits. */
function drawMonthlyColumns(chartElement, detail) {
  const months = detail.byMonth.slice(-MONTHS_IN_CHART);
  const color = groupColor(detail.group);

  drawStackedColumns(chartElement, {
    height: 220,
    columns: months.map((entry) => ({
      label: formatShortMonthName(entry.month),
      title: formatMonthAndYear(entry.month),
      // A single part per column, so the stacked chart draws plain columns. A month where refunds
      // outweighed purchases would be negative; it's drawn as zero.
      parts: [{ label: countOf(entry.count, 'visit'), value: Math.max(entry.total, 0), color }],
    })),
  });
}

/** Every transaction here, newest first, under a heading for each month with what you spent that month. */
function transactionsCard(database, detail) {
  let rows = '';
  for (const [month, transactionsThatMonth] of groupBy(detail.transactions, (transaction) => transaction.month)) {
    const spentThatMonth = sumBy(transactionsThatMonth, spendingIn);
    const spentText = spentThatMonth > 0.004 ? `${formatMoney(spentThatMonth)} spent` : '';
    rows += `<div class="day-heading"><span>${escapeHtml(formatMonthAndYear(month))}</span><span class="num">${spentText}</span></div>`;
    rows += transactionsThatMonth.map((transaction) => transactionRow(database, transaction, { showDate: true })).join('');
  }

  // Activity's search understands merchant:"…" and finds this place by name. The from: date (your
  // first visit) makes Activity look through every month, not just the one its period picker is on.
  const activityLink = `/activity?q=${encodeURIComponent(`merchant:"${detail.merchant}" from:${detail.firstDate}`)}`;

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Every purchase</h2><p class="card-sub">Newest first · refunds, one-time, housing and cancelled charges included</p></div><a class="card-link" href="${escapeHtml(activityLink)}">Search in Activity →</a></div>
      <div class="list">${rows}</div>
    </section>`;
}
