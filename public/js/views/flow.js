// Flow: where money came from and where it went, month by month, and between your own accounts.

import { escapeHtml } from '../core/dom.js';
import { countOf, formatMoney, formatMonthAndYear, formatShortDate, formatShortMonthName } from '../core/format.js';
import { accountName } from '../data/records.js';
import { moneyFlow } from '../finance/flow.js';
import { movesBetweenAccounts } from '../finance/moves.js';
import { isInPeriod } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { drawPairedColumns } from '../ui/charts/paired-columns.js';
import { drawSankey } from '../ui/charts/sankey.js';
import { drawMonthlySpending } from '../ui/monthly-spending.js';

const MOVE_KIND_NAMES = { transfer: 'Transfer', card_payment: 'Card payment', invest: 'Investing' };

export function flowPage({ database, period, setPeriod }) {
  const transactions = database.transactions.filter((transaction) => isInPeriod(transaction, period));
  const flow = moneyFlow(database, transactions);
  const periodName = period.mode === 'month' ? formatMonthAndYear(period.month) : 'All time';
  const kept = flow.uses.find((use) => use.kept);
  const drawnFromBalances = flow.sources.find((source) => source.muted);
  const hasFlow = flow.total > 0.004;

  const html = `
  <div class="grid">
    <section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Where money came from, and where it went</h2>
      <p class="card-sub">${escapeHtml(periodName)} · money in on the left, spending by group, one-time purchases and housing, investing${kept ? ' and what you kept' : ''} on the right. Transfers, card payments and tuition pass-through are left out.</p></div></div>
      ${hasFlow ? '<div id="sankey"></div>' : '<div class="empty"><b>Nothing moved</b>No money in or spending in this period.</div>'}
      ${setApartNote(flow)}
      ${kept ? `<p class="card-sub" style="margin-top:10px">You kept <b class="num" style="color:var(--text)">${formatMoney(kept.value)}</b> of what came in.</p>` : ''}
      ${drawnFromBalances ? `<p class="card-sub" style="margin-top:10px">Spending and investing ran <b class="num" style="color:var(--text)">${formatMoney(drawnFromBalances.value)}</b> ahead of money in, covered from your balances.</p>` : ''}
    </section>
    <section class="card span-7">
      <div class="card-head"><div><h2 class="card-title">Monthly spending</h2><p class="card-sub">By group · double-click a month to open it</p></div></div>
      <div id="months"></div><div class="legend" id="months-legend"></div>
    </section>
    <section class="card span-5">
      <div class="card-head"><div><h2 class="card-title">Between your accounts</h2><p class="card-sub">${escapeHtml(periodName)} · each transfer counted once</p></div></div>
      ${movesList(database, transactions)}
    </section>
    <section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Money in vs spending</h2><p class="card-sub">Per month</p></div></div>
      <div id="money-in-vs-spending"></div>
      <div class="legend"><span><i style="background:var(--palette-3)"></i>Money in</span><span><i style="background:var(--palette-2)"></i>Spending</span></div>
    </section>
  </div>`;

  const mount = (page) => {
    if (hasFlow) drawSankey(page.querySelector('#sankey'), flow);
    const months = drawMonthlySpending(page.querySelector('#months'), page.querySelector('#months-legend'), database, (month) => setPeriod({ mode: 'month', month }));
    drawPairedColumns(page.querySelector('#money-in-vs-spending'), {
      height: 220,
      left: { name: 'Money in', color: 'var(--palette-3)' },
      right: { name: 'Spending', color: 'var(--palette-2)' },
      columns: months.map((month) => ({
        label: formatShortMonthName(month.month),
        title: formatMonthAndYear(month.month),
        left: month.moneyIn,
        // The spending bar is everything that went out, so its Net agrees with the Net tile.
        right: Math.max(month.spent + month.oneTime + month.housing, 0),
        rightOneTime: month.oneTime,
        rightHousing: month.housing,
      })),
    });
  };

  return { title: 'Flow', subtitle: 'How money moves through your accounts', html, mount };
}

/** "Spending $851.18 + $389.00 one-time + $1,200.00 housing.", or nothing when none is set apart. */
function setApartNote(flow) {
  if (!(flow.oneTime > 0.004 || flow.housing > 0.004)) return '';
  const amountHtml = (amount) => `<b class="num" style="color:var(--text)">${formatMoney(amount)}</b>`;
  const parts = [`Spending ${amountHtml(flow.spent)}`];
  if (flow.oneTime > 0.004) parts.push(`${amountHtml(flow.oneTime)} one-time`);
  if (flow.housing > 0.004) parts.push(`${amountHtml(flow.housing)} housing`);
  return `<p class="card-sub" style="margin-top:10px">${parts.join(' + ')}.</p>`;
}

/** "Demo Checking → Demo Card · Card payment · 3 times · last Oct 13 · $461.00" */
function movesList(database, transactions) {
  const moves = movesBetweenAccounts(database, transactions);
  if (!moves.length) return '<div class="empty"><b>No moves</b>No transfers between accounts in this period.</div>';

  const rows = moves.map((move) => `
      <div class="move">
        <div class="move-path"><span>${escapeHtml(accountName(database, move.from))}</span>${ICONS.arrowRight}<span>${escapeHtml(accountName(database, move.to))}</span></div>
        <div class="move-meta">${escapeHtml(MOVE_KIND_NAMES[move.kind] || move.kind)} · ${countOf(move.count, 'time')} · last ${escapeHtml(formatShortDate(move.lastDate))}</div>
        <div class="move-amount num">${formatMoney(move.total)}</div>
      </div>`);
  return `<div class="moves">${rows.join('')}</div>`;
}
