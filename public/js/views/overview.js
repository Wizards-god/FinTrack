// Overview: what you spent this month, how it compares with last month, where it went, and (for the
// month that's still under way) where it's heading.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import {
  addMonths, countOf, daysInMonth, formatBalance, formatMoney, formatMonthAndYear, formatMonthName,
  formatShortDate, formatShortMonthName, formatSignedMoney, formatWholeDollars, lastDayOfMonth, splitMoney,
} from '../core/format.js';
import { failedEdits } from '../data/failed-edits.js';
import { currentSettings } from '../data/settings.js';
import { groupColor, HOUSING_CATEGORY, ONE_TIME_CATEGORY } from '../finance/kinds.js';
import { projectMonthEnd } from '../finance/projection.js';
import { spendableMoney } from '../finance/spendable.js';
import { referenceDate } from '../finance/spending.js';
import { isInPeriod, netNote, paceAgainstLastMonth, runningSpendingByDay, summarizeTransactions } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { budgetsCardHtml } from '../ui/budgets.js';
import { categoryBars } from '../ui/charts/category-bars.js';
import { drawLineChart } from '../ui/charts/line-chart.js';
import { drawMonthlySpending } from '../ui/monthly-spending.js';
import { transactionRow } from '../ui/transaction-row.js';
import { askBoxHtml } from './ask.js';
import { unusualActivity } from './insights.js';
import { streakStripHtml } from './streaks.js';
import { subscriptionAlertCountFor, subscriptionAlertRowHtml } from './subscriptions.js';

const RECENT_COUNT = 7;
const FLAGGED_PREVIEW_COUNT = 3;

// The pace chart's colors: last month in neutral gray, this month (and its forecast) in blue.
const LAST_MONTH_COLOR = 'var(--palette-0)';
const THIS_MONTH_COLOR = 'var(--palette-1)';

// How the "Needs a look" card names each kind of unusual item: [one, several].
const UNUSUAL_TYPE_NAMES = {
  duplicate: ['possible duplicate', 'possible duplicates'],
  large: ['large purchase', 'large purchases'],
  surge: ['category running high', 'categories running high'],
};

export function overviewPage({ database, period, setPeriod }) {
  const transactions = database.transactions.filter((transaction) => isInPeriod(transaction, period));
  const totals = summarizeTransactions(database, transactions);
  const isMonth = period.mode === 'month';

  // "Today" for the numbers: the data's own date in the demo (see referenceDate). Only the month that
  // contains it has a forecast; projectMonthEnd gives null for any other month.
  const today = referenceDate(database);
  const projection = isMonth ? projectMonthEnd(database, period.month, { today }) : null;
  const unusual = unusualActivity(database, { today }).needsALook;

  const paceSubtitle = projection ? 'Running total through the month, and where it’s heading' : 'Running total through the month';

  const html = `
  <div class="grid">
    ${spentHero(database, period, totals, { today, projection })}
    <div class="stats span-6">
      ${moneyInTile(totals)}
      <section class="card stat">
        <div class="stat-label">Net</div>
        <div class="stat-value num ${totals.net > 0 ? 'positive' : ''}">${formatSignedMoney(totals.net)}</div>
        <div class="stat-note">${netNote(totals.oneTime, totals.housing)}</div>
      </section>
      ${spendableTile(database)}
      ${investedTile(totals)}
    </div>

    ${askBoxHtml()}
    ${streakStripHtml(database, today)}

    <section class="card span-7">
      <div class="card-head"><div><h2 class="card-title">Where it went</h2><p class="card-sub">Spending by category${isMonth ? '' : ', all time'}</p></div><a class="card-link" href="/activity">All activity →</a></div>
      ${categoryBars(categoryRows(database, totals), { total: totals.spent, apart: setApartRows(totals) })}
    </section>

    <section class="card span-5">
      ${isMonth
        ? `<div class="card-head"><div><h2 class="card-title">Spending pace</h2><p class="card-sub">${paceSubtitle}</p></div></div><div id="pace"></div><div class="legend" id="pace-legend"></div>`
        : '<div class="card-head"><div><h2 class="card-title">Monthly spending</h2><p class="card-sub">By group, last 6 months</p></div></div><div id="months"></div><div class="legend" id="months-legend"></div>'}
    </section>

    ${budgetsCardHtml(database, currentSettings(), period)}

    ${recentCard(database, transactions)}
    ${needsALookCard(database, transactions, totals, unusual, today)}
  </div>`;

  const mount = (page) => {
    if (isMonth) drawPaceChart(page, database, period.month, projection);
    else drawMonthlySpending(page.querySelector('#months'), page.querySelector('#months-legend'), database, (month) => setPeriod({ mode: 'month', month }));
  };

  const greeting = database.ownerName ? `Hi ${escapeHtml(database.ownerName)}, here's` : "Here's";
  const what = isMonth ? escapeHtml(formatMonthAndYear(period.month)) : 'everything so far';
  return { title: 'Overview', subtitle: `${greeting} ${what}.`, html, mount };
}

/**
 * The big number: spent this month, how that compares with last month at the same point, per day,
 * and, while the month is still under way, what it's on pace to come to.
 */
function spentHero(database, period, totals, { today, projection }) {
  const isMonth = period.mode === 'month';
  const amount = splitMoney(totals.spent);
  const pace = isMonth ? paceAgainstLastMonth(database, period.month) : null;

  let daysSoFar = null;
  if (isMonth) daysSoFar = today.startsWith(period.month) ? Number(today.slice(8)) : daysInMonth(period.month);

  const comparison = pace ? paceComparison(pace) : '';
  const purchases = `<span>${countOf(totals.purchaseCount, 'purchase')}</span>`;
  const perDay = daysSoFar ? `<span><span class="num">${formatMoney(totals.spent / Math.max(daysSoFar, 1))}</span>/day</span>` : '';
  const label = isMonth ? `in ${escapeHtml(formatMonthName(period.month))}` : 'all time';

  return `<section class="card hero span-6" aria-label="Spending">
      <div>
        <div class="hero-label">Spent ${label}</div>
        <div class="hero-value num">${escapeHtml(amount.whole)}<span class="cents">${escapeHtml(amount.cents)}</span></div>
        ${setApartLineHtml(totals)}
      </div>
      <div class="hero-meta">${comparison}${purchases}${perDay}${onPaceHtml(projection)}</div>
    </section>`;
}

/**
 * "+ $389.00 one-time + $1,200.00 housing" under the big number, when there is any: both are left out of the
 * number above, so this says they exist. Each links to Activity filtered to its category (for the period shown).
 */
function setApartLineHtml(totals) {
  const link = (amount, category, word) => `<a class="one-time-line" href="/activity?cat=${encodeURIComponent(category)}">+ <span class="num">${formatMoney(amount)}</span> ${word}</a>`;
  const lines = [];
  if (totals.oneTime > 0.004) lines.push(link(totals.oneTime, ONE_TIME_CATEGORY, 'one-time'));
  if (totals.housing > 0.004) lines.push(link(totals.housing, HOUSING_CATEGORY, 'housing'));
  return lines.length ? `<div class="apart-lines">${lines.join('')}</div>` : '';
}

/** The separate One-time and Housing rows under "Where it went" (none when there is nothing set apart). */
function setApartRows(totals) {
  const rows = [];
  if (totals.oneTime > 0.004) rows.push({ label: ONE_TIME_CATEGORY, value: totals.oneTime, href: `/activity?cat=${encodeURIComponent(ONE_TIME_CATEGORY)}` });
  if (totals.housing > 0.004) rows.push({ label: HOUSING_CATEGORY, value: totals.housing, href: `/activity?cat=${encodeURIComponent(HOUSING_CATEGORY)}` });
  return rows;
}

/** "↓ $42.10 (18%) vs September by day 16": green when you've spent less than last month had by now. */
function paceComparison(pace) {
  const difference = pace.spentSoFar - pace.lastMonthByThen;
  const spentLess = difference <= 0;
  const percent = pace.lastMonthByThen > 0 ? Math.round((Math.abs(difference) / pace.lastMonthByThen) * 100) : null;
  const size = `${formatMoney(Math.abs(difference))}${percent != null ? ` (${percent}%)` : ''}`;
  return `<span class="delta ${spentLess ? 'good' : 'bad'}">${spentLess ? ICONS.arrowDown : ICONS.arrowUp}<span class="num">${size}</span></span>`
    + `<span>vs ${escapeHtml(formatMonthName(pace.previousMonth))} by day ${pace.day}</span>`;
}

/**
 * "On pace for about $1,166 by Oct 31", from the month-end forecast (finance/projection.js).
 * Nothing for a month that's over, on its last day (nothing left to forecast), or with nothing to go on yet.
 */
function onPaceHtml(projection) {
  if (!projection || projection.daysLeft === 0 || projection.projected < 0.5) return '';
  const lastDay = lastDayOfMonth(projection.month);
  return `<span>On pace for about <span class="num">${formatWholeDollars(projection.projected)}</span> by ${escapeHtml(formatShortDate(lastDay))}</span>`;
}

function moneyInTile(totals) {
  const otherMoneyIn = totals.moneyIn - totals.familySupport;
  const familyPart = totals.familySupport > 0 ? `Family Support <span class="num">${formatMoney(totals.familySupport)}</span>` : 'No Family Support';
  const otherPart = otherMoneyIn > 0.004 ? ` · other <span class="num">${formatMoney(otherMoneyIn)}</span>` : '';
  return `<section class="card stat">
        <div class="stat-label">Money in</div>
        <div class="stat-value num">${formatMoney(totals.moneyIn)}</div>
        <div class="stat-note">${familyPart}${otherPart}</div>
      </section>`;
}

function spendableTile(database) {
  const money = spendableMoney(database);
  const note = money.creditCards.length ? `After <span class="num">${formatMoney(money.owed)}</span> owed on the card` : 'Cash across your accounts';
  return `<a class="card stat stat-link" href="/spendable">
        <div class="stat-label">Spendable</div>
        <div class="stat-value num ${money.spendable > 0 ? 'positive' : ''}">${formatBalance(money.spendable)}</div>
        <div class="stat-note">${note}</div>
      </a>`;
}

function investedTile(totals) {
  const tuitionLeftOut = totals.tuitionIn || totals.tuitionOut;
  const note = tuitionLeftOut ? `Tuition <span class="num">${formatMoney(totals.tuitionOut || totals.tuitionIn)}</span> left out` : 'Not counted as spending';
  return `<section class="card stat">
        <div class="stat-label">Invested</div>
        <div class="stat-value num">${formatMoney(totals.invested)}</div>
        <div class="stat-note">${note}</div>
      </section>`;
}

/** One bar per category, biggest first; each links to that category in Activity. */
function categoryRows(database, totals) {
  return [...totals.spentByCategory.entries()]
    .filter(([, amount]) => amount > 0.004)
    .sort((a, b) => b[1] - a[1])
    .map(([category, amount]) => ({
      label: category,
      value: amount,
      color: groupColor(database.categories.get(category)?.group || 'Other'),
      href: `/activity?cat=${encodeURIComponent(category)}`,
    }));
}

function recentCard(database, transactions) {
  const recent = transactions.filter((transaction) => !transaction.isExcluded).slice(0, RECENT_COUNT);
  const rows = recent.length
    ? recent.map((transaction) => transactionRow(database, transaction, { showDate: true })).join('')
    : '<div class="empty"><b>Quiet period</b>No transactions here.</div>';
  return `<section class="card span-7">
      <div class="card-head"><div><h2 class="card-title">Recent</h2><p class="card-sub">Spending and money in · transfers are on the Activity tab</p></div><a class="card-link" href="/activity">See all →</a></div>
      <div class="list">${rows}</div>
    </section>`;
}

/**
 * Unusual activity (one row for all of it) and flagged items (from any month), money in by source,
 * and the tuition note when there's a tuition wire.
 */
function needsALookCard(database, transactions, totals, unusual, today) {
  const flagged = database.transactions.filter((transaction) => transaction.flag);

  const refused = failedEdits(database); // changes and notes the nightly sync couldn't apply (shown on Review)

  const waiting = [];
  if (refused.length) waiting.push(`${countOf(refused.length, 'change')} couldn't be applied`);
  if (flagged.length) waiting.push(`${countOf(flagged.length, 'item')} Claude couldn't settle alone`);
  if (unusual.length) waiting.push(`${countOf(unusual.length, 'unusual thing')} to check`);
  const subscriptionAlerts = subscriptionAlertCountFor(database, today);
  const hasReviewItems = waiting.length > 0; // the Review link is only for items that are in Review
  if (subscriptionAlerts) waiting.push(countOf(subscriptionAlerts, 'subscription alert'));
  const subtitle = waiting.length ? waiting.join(' · ') : 'Nothing waiting on you';

  const reviewLink = hasReviewItems ? '<a class="card-link" href="/review">Review →</a>' : '';
  const unusualRow = unusual.length ? unusualActivityRow(unusual) : '';
  const flaggedRows = flagged.slice(0, FLAGGED_PREVIEW_COUNT).map((transaction) => flaggedRow(database, transaction)).join('');

  const moneyInSources = [...totals.moneyInByCategory.entries()].sort((a, b) => b[1] - a[1]);
  const moneyInHtml = moneyInSources.length
    ? `<div class="detail-section"><h4>Money in, by source</h4>${moneyInSources.map(([category, amount]) => `<div class="split-row"><span>${escapeHtml(category)}</span><span class="num">${formatMoney(amount)}</span></div>`).join('')}</div>`
    : '';

  // A wire that was split into tuition and Family Support carries a note explaining the split.
  const tuitionWire = transactions.find((transaction) => transaction.split?.some((part) => part.kind === 'tuition') && transaction.amount > 0);
  // The note is plain text from the data; escapeHtmlMarkingAmounts escapes it and puts its amounts in .num.
  const tuitionHtml = tuitionWire ? `<div class="note-box" style="margin-top:14px"><b>Tuition pass-through.</b> ${escapeHtmlMarkingAmounts(tuitionWire.note)}</div>` : '';

  return `<section class="card span-5">
      <div class="card-head"><div><h2 class="card-title">Needs a look</h2><p class="card-sub">${subtitle}</p></div>${reviewLink}</div>
      <div class="list">${unusualRow}${subscriptionAlertRowHtml(database, today)}${flaggedRows}</div>
      ${moneyInHtml}
      ${tuitionHtml}
    </section>`;
}

/** A flagged transaction's row, with "Looks right" under it so a glance is enough to clear it. */
function flaggedRow(database, transaction) {
  const about = `${transaction.merchant}, ${formatShortDate(transaction.date)}`;
  return `<div class="flagged-row">
      ${transactionRow(database, transaction, { showDate: true, showFlagReason: true })}
      <div class="flagged-row-actions"><button type="button" class="btn small" data-action="looks-right" data-for-transaction="${escapeHtml(transaction.id)}" aria-label="Looks right: ${escapeHtml(about)}">${ICONS.check}Looks right</button></div>
    </div>`;
}

/**
 * One row standing for all the unusual activity, styled like a transaction row and linking to Review,
 * where each item is listed: "5 unusual things" over "1 possible duplicate, 1 large purchase…".
 */
function unusualActivityRow(unusual) {
  return `<a class="transaction" href="/review">
      <span class="transaction-icon" style="--dot-color:var(--warning)" aria-hidden="true">${unusual.length}</span>
      <span class="transaction-main">
        <span class="transaction-title"><span>${countOf(unusual.length, 'unusual thing')}</span></span>
        <span class="transaction-meta" style="display:block">${escapeHtml(unusualSummaryText(unusual))}</span>
      </span>
      <span class="transaction-amount" aria-hidden="true">→</span>
    </a>`;
}

/** "1 possible duplicate, 1 large purchase and 3 categories running high" */
function unusualSummaryText(unusual) {
  const parts = [];
  for (const [type, [oneName, severalName]] of Object.entries(UNUSUAL_TYPE_NAMES)) {
    const count = unusual.filter((anomaly) => anomaly.type === type).length;
    if (count) parts.push(`${count} ${count === 1 ? oneName : severalName}`);
  }
  if (parts.length < 2) return parts.join('');
  return `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`;
}

/**
 * Running totals through the month, this month against last month. For the month that's still under
 * way, the forecast carries on from today as a dashed "Projected" line inside a soft band (its likely range).
 */
function drawPaceChart(page, database, month, projection) {
  const previousMonth = addMonths(month, -1);
  const thisMonth = runningSpendingByDay(database, month);
  const lastMonth = database.months.includes(previousMonth) ? runningSpendingByDay(database, previousMonth) : [];

  const chartElement = page.querySelector('#pace');
  if (!thisMonth.length) {
    chartElement.innerHTML = '<div class="empty"><b>Nothing yet</b>This month hasn’t started.</div>';
    return;
  }

  const lastMonthLine = { name: formatMonthName(previousMonth), color: LAST_MONTH_COLOR, points: lastMonth, muted: true };
  const thisMonthLine = { name: formatMonthName(month), color: THIS_MONTH_COLOR, points: thisMonth };
  const projectedLine = projection
    ? { name: 'Projected', color: THIS_MONTH_COLOR, points: projection.path.map(({ day, value }) => ({ day, value })), dashed: true }
    : null;

  // Drawn in this order, so last month sits underneath.
  const series = [lastMonth.length ? lastMonthLine : null, thisMonthLine, projectedLine].filter(Boolean);

  drawLineChart(chartElement, {
    series,
    band: projection ? projection.path : null, // [{ day, low, high }]; the chart reads just those
    days: daysInMonth(month),
    height: 230,
    dayLabel: (day) => `${formatShortMonthName(month)} ${day}`,
  });

  // Legend: this month first, then the forecast, then last month.
  const legendOrder = [thisMonthLine, projectedLine, lastMonth.length ? lastMonthLine : null].filter(Boolean);
  page.querySelector('#pace-legend').innerHTML = legendOrder
    .map((line) => `<span><i class="line${line.dashed ? ' dashed' : ''}" style="background:${line.color}"></i>${escapeHtml(line.name)}</span>`)
    .join('');
}
