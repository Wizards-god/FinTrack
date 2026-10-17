// Overview: what you spent this month, how it compares with last month, and where it went.

import { escapeHtml } from '../core/dom.js';
import {
  addMonths, countOf, daysInMonth, formatBalance, formatMoney, formatMonthAndYear, formatMonthName,
  formatShortMonthName, formatSignedMoney, splitMoney, todayIsoDate,
} from '../core/format.js';
import { groupColor } from '../finance/kinds.js';
import { spendableMoney } from '../finance/spendable.js';
import { isInPeriod, paceAgainstLastMonth, runningSpendingByDay, summarizeTransactions } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { categoryBars } from '../ui/charts/category-bars.js';
import { drawLineChart } from '../ui/charts/line-chart.js';
import { drawMonthlySpending } from '../ui/monthly-spending.js';
import { transactionRow } from '../ui/transaction-row.js';

const RECENT_COUNT = 7;
const FLAGGED_PREVIEW_COUNT = 3;

export function overviewPage({ database, period, setPeriod }) {
  const transactions = database.transactions.filter((transaction) => isInPeriod(transaction, period));
  const totals = summarizeTransactions(database, transactions);
  const isMonth = period.mode === 'month';

  const html = `
  <div class="grid">
    ${spentHero(database, period, totals)}
    <div class="stats span-6">
      ${moneyInTile(totals)}
      <section class="card stat rise">
        <div class="stat-label">Net</div>
        <div class="stat-value num ${totals.net > 0 ? 'positive' : ''}">${formatSignedMoney(totals.net)}</div>
        <div class="stat-note">Money in minus spending</div>
      </section>
      ${spendableTile(database)}
      ${investedTile(totals)}
    </div>

    <section class="card span-7 rise">
      <div class="card-head"><div><h2 class="card-title">Where it went</h2><p class="card-sub">Spending by category${isMonth ? '' : ', all time'}</p></div><a class="card-link" href="#/activity">All activity →</a></div>
      ${categoryBars(categoryRows(database, totals), { total: totals.spent })}
    </section>

    <section class="card span-5 rise">
      ${isMonth
        ? '<div class="card-head"><div><h2 class="card-title">Spending pace</h2><p class="card-sub">Running total through the month</p></div></div><div id="pace"></div><div class="legend" id="pace-legend"></div>'
        : '<div class="card-head"><div><h2 class="card-title">Monthly spending</h2><p class="card-sub">By group, last 6 months</p></div></div><div id="months"></div><div class="legend" id="months-legend"></div>'}
    </section>

    ${recentCard(database, transactions)}
    ${needsALookCard(database, transactions, totals)}
  </div>`;

  const mount = (page) => {
    if (isMonth) drawPaceChart(page, database, period.month);
    else drawMonthlySpending(page.querySelector('#months'), page.querySelector('#months-legend'), database, (month) => setPeriod({ mode: 'month', month }));
  };

  const greeting = database.ownerName ? `Hi ${escapeHtml(database.ownerName)}, here's` : "Here's";
  const what = isMonth ? escapeHtml(formatMonthAndYear(period.month)) : 'everything so far';
  return { title: 'Overview', subtitle: `${greeting} ${what}.`, html, mount };
}

/** The big number: spent this month, how that compares with last month at the same point, and per day. */
function spentHero(database, period, totals) {
  const isMonth = period.mode === 'month';
  const amount = splitMoney(totals.spent);
  const pace = isMonth ? paceAgainstLastMonth(database, period.month) : null;

  let daysSoFar = null;
  if (isMonth) daysSoFar = todayIsoDate().startsWith(period.month) ? Number(todayIsoDate().slice(8)) : daysInMonth(period.month);

  const comparison = pace ? paceComparison(pace) : '';
  const purchases = `<span>${countOf(totals.purchaseCount, 'purchase')}</span>`;
  const perDay = daysSoFar ? `<span>${formatMoney(totals.spent / Math.max(daysSoFar, 1))}/day</span>` : '';
  const label = isMonth ? `in ${escapeHtml(formatMonthName(period.month))}` : 'all time';

  return `<section class="card hero span-6 rise" aria-label="Spending">
      <div>
        <div class="hero-label">Spent ${label}</div>
        <div class="hero-value num">${escapeHtml(amount.whole)}<span class="cents">${escapeHtml(amount.cents)}</span></div>
      </div>
      <div class="hero-meta">${comparison}${purchases}${perDay}</div>
    </section>`;
}

/** "↓ $42.10 (18%) vs September by day 16": green when you've spent less than last month had by now. */
function paceComparison(pace) {
  const difference = pace.spentSoFar - pace.lastMonthByThen;
  const spentLess = difference <= 0;
  const percent = pace.lastMonthByThen > 0 ? Math.round((Math.abs(difference) / pace.lastMonthByThen) * 100) : null;
  return `<span class="delta ${spentLess ? 'good' : 'bad'}">${spentLess ? ICONS.arrowDown : ICONS.arrowUp}${formatMoney(Math.abs(difference))}${percent != null ? ` (${percent}%)` : ''}</span>`
    + `<span>vs ${escapeHtml(formatMonthName(pace.previousMonth))} by day ${pace.day}</span>`;
}

function moneyInTile(totals) {
  const otherMoneyIn = totals.moneyIn - totals.familySupport;
  const familyPart = totals.familySupport > 0 ? `Family Support ${formatMoney(totals.familySupport)}` : 'No Family Support';
  const otherPart = otherMoneyIn > 0.004 ? ` · other ${formatMoney(otherMoneyIn)}` : '';
  return `<section class="card stat rise">
        <div class="stat-label">Money in</div>
        <div class="stat-value num">${formatMoney(totals.moneyIn)}</div>
        <div class="stat-note">${familyPart}${otherPart}</div>
      </section>`;
}

function spendableTile(database) {
  const money = spendableMoney(database);
  const note = money.creditCards.length ? `After ${formatMoney(money.owed)} owed on the card` : 'Cash across your accounts';
  return `<a class="card stat stat-link rise" href="#/spendable">
        <div class="stat-label">Spendable</div>
        <div class="stat-value num ${money.spendable > 0 ? 'positive' : ''}">${formatBalance(money.spendable)}</div>
        <div class="stat-note">${note}</div>
      </a>`;
}

function investedTile(totals) {
  const tuitionLeftOut = totals.tuitionIn || totals.tuitionOut;
  const note = tuitionLeftOut ? `Tuition ${formatMoney(totals.tuitionOut || totals.tuitionIn)} left out` : 'Not counted as spending';
  return `<section class="card stat rise">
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
      href: `#/activity?cat=${encodeURIComponent(category)}`,
    }));
}

function recentCard(database, transactions) {
  const recent = transactions.filter((transaction) => !transaction.isExcluded).slice(0, RECENT_COUNT);
  const rows = recent.length
    ? recent.map((transaction) => transactionRow(database, transaction, { showDate: true })).join('')
    : '<div class="empty"><b>Quiet period</b>No transactions here.</div>';
  return `<section class="card span-7 rise">
      <div class="card-head"><div><h2 class="card-title">Recent</h2><p class="card-sub">Spending and money in · transfers are on the Activity tab</p></div><a class="card-link" href="#/activity">See all →</a></div>
      <div class="list">${rows}</div>
    </section>`;
}

/** Flagged items (from any month), money in by source, and the tuition note when there's a tuition wire. */
function needsALookCard(database, transactions, totals) {
  const flagged = database.transactions.filter((transaction) => transaction.flag);
  const subtitle = flagged.length ? `${countOf(flagged.length, 'item')} Claude couldn't settle alone` : 'Nothing waiting on you';
  const reviewLink = flagged.length ? '<a class="card-link" href="#/review">Review →</a>' : '';
  const flaggedRows = flagged.slice(0, FLAGGED_PREVIEW_COUNT).map((transaction) => transactionRow(database, transaction, { showDate: true, showFlagReason: true })).join('');

  const moneyInSources = [...totals.moneyInByCategory.entries()].sort((a, b) => b[1] - a[1]);
  const moneyInHtml = moneyInSources.length
    ? `<div class="detail-section"><h4>Money in, by source</h4>${moneyInSources.map(([category, amount]) => `<div class="split-row"><span>${escapeHtml(category)}</span><span class="num">${formatMoney(amount)}</span></div>`).join('')}</div>`
    : '';

  // A wire that was split into tuition and Family Support carries a note explaining the split.
  const tuitionWire = transactions.find((transaction) => transaction.split?.some((part) => part.kind === 'tuition') && transaction.amount > 0);
  const tuitionHtml = tuitionWire ? `<div class="note-box" style="margin-top:14px"><b>Tuition pass-through.</b> ${escapeHtml(tuitionWire.note)}</div>` : '';

  return `<section class="card span-5 rise">
      <div class="card-head"><div><h2 class="card-title">Needs a look</h2><p class="card-sub">${subtitle}</p></div>${reviewLink}</div>
      <div class="list">${flaggedRows}</div>
      ${moneyInHtml}
      ${tuitionHtml}
    </section>`;
}

function drawPaceChart(page, database, month) {
  const previousMonth = addMonths(month, -1);
  const thisMonth = runningSpendingByDay(database, month);
  const lastMonth = database.months.includes(previousMonth) ? runningSpendingByDay(database, previousMonth) : [];

  const chartElement = page.querySelector('#pace');
  if (!thisMonth.length) {
    chartElement.innerHTML = '<div class="empty"><b>Nothing yet</b>This month hasn’t started.</div>';
    return;
  }

  const series = [];
  if (lastMonth.length) series.push({ name: formatMonthName(previousMonth), color: 'var(--palette-0)', points: lastMonth, muted: true });
  series.push({ name: formatMonthName(month), color: 'var(--palette-1)', points: thisMonth });

  drawLineChart(chartElement, {
    series,
    days: daysInMonth(month),
    height: 230,
    dayLabel: (day) => `${formatShortMonthName(month)} ${day}`,
  });

  // Legend: this month first.
  page.querySelector('#pace-legend').innerHTML = series.slice().reverse()
    .map((line) => `<span><i class="line" style="background:${line.color}"></i>${escapeHtml(line.name)}</span>`)
    .join('');
}
