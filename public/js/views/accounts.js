// Accounts: each bank account's balance and activity, the credit card in detail, and the sync status.

import { escapeHtml } from '../core/dom.js';
import { countOf, formatBalance, formatMoney, formatMonthAndYear, formatShortDate, formatTimeAgo, formatTimestamp } from '../core/format.js';
import { cardCoverage } from '../finance/card.js';
import { movesBetweenAccounts } from '../finance/moves.js';
import { amountOwed, cashIn, spendableMoney } from '../finance/spendable.js';
import { isInPeriod } from '../finance/totals.js';
import { currentAccessToken, rememberedEmail } from '../google/auth.js';
import { driveFolderLink } from '../google/drive.js';
import { ICONS } from '../icons.js';
import { sparkline } from '../ui/charts/sparkline.js';

export function accountsPage({ database, period }) {
  const money = spendableMoney(database);
  const periodName = period.mode === 'month' ? formatMonthAndYear(period.month) : 'all time';
  const flowsByAccount = moneyInAndOutByAccount(database, period);

  const html = `
  <div class="grid">
    <section class="card hero span-12 rise">
      <div><div class="hero-label">Cash across your accounts</div><div class="hero-value num">${formatMoney(money.cash)}</div></div>
      <div class="hero-meta">${money.creditCards.length ? `<span>Card owed <b class="num" style="color:var(--text)">${formatMoney(money.owed)}</b></span>` : ''}<a href="#/spendable" style="text-decoration:none">Spendable <b class="num" style="color:var(--text)">${formatBalance(money.spendable)}</b> →</a></div>
    </section>
    ${money.bankAccounts.map((account) => bankAccountCard(account, flowsByAccount.get(account.id), periodName)).join('')}
    ${money.creditCards.map((card) => creditCardCard(database, card)).join('')}
    ${dataAndSyncCard(database)}
  </div>`;

  return { title: 'Accounts', subtitle: 'Bank balances sync nightly; the card balance comes from your screenshots', html };
}

/** Money in and out of each account in the period, counting every kind of transaction (transfers too). */
function moneyInAndOutByAccount(database, period) {
  const flows = new Map();
  for (const transaction of database.transactions) {
    if (!isInPeriod(transaction, period)) continue;
    const flow = flows.get(transaction.accountId) || { moneyIn: 0, moneyOut: 0, count: 0 };
    if (transaction.amount > 0) flow.moneyIn += transaction.amount;
    else flow.moneyOut += -transaction.amount;
    flow.count++;
    flows.set(transaction.accountId, flow);
  }
  return flows;
}

function bankAccountCard(account, flow = { moneyIn: 0, moneyOut: 0, count: 0 }, periodName) {
  return `<section class="card account account-column rise">
      <div class="account-top"><div><div class="account-name">${escapeHtml(account.name)}</div><div class="account-institution">${escapeHtml(account.institution)}${account.mask ? ` ··${escapeHtml(account.mask)}` : ''} · ${escapeHtml(account.type)}</div></div></div>
      <div class="account-balance num">${formatMoney(cashIn(account))}</div>
      ${account.syncedAt ? `<div class="account-institution">Bank data as of ${escapeHtml(formatTimestamp(account.syncedAt))}</div>` : ''}
      <div class="account-row"><span>In (${escapeHtml(periodName)})</span><b class="num">${formatMoney(flow.moneyIn)}</b></div>
      <div class="account-row"><span>Out</span><b class="num">${formatMoney(flow.moneyOut)}</b></div>
      <a class="card-link" href="#/activity?acct=${encodeURIComponent(account.id)}">${countOf(flow.count, 'transaction')} →</a>
    </section>`;
}

/** A plain-words verdict on how much of the limit is in use. */
function utilizationVerdict(percentUsed) {
  if (percentUsed < 10) return 'Great';
  if (percentUsed < 30) return 'Healthy';
  if (percentUsed < 50) return 'Getting high';
  return 'High';
}

function creditCardCard(database, card) {
  const owed = amountOwed(card);
  const limit = card.limit || database.card?.limit || null;
  const percentUsed = limit ? Math.min(100, (owed / limit) * 100) : null;
  const snapshots = database.card?.snapshots || [];
  const coverage = cardCoverage(database);
  const paidFrom = movesBetweenAccounts(database, database.transactions).filter((move) => move.to === card.id);

  const trend = snapshots.length > 1 ? sparkline(snapshots.map((snapshot) => snapshot.owed), { color: 'var(--palette-1)' }) : '';
  const limitFigures = limit
    ? `<div><div class="stat-label">Available credit</div><div class="stat-value num">${formatMoney(limit - owed)}</div></div>
        <div><div class="stat-label">Limit</div><div class="stat-value num">${formatMoney(limit)}</div></div>`
    : '';
  const meter = percentUsed != null
    ? `<div class="meter" role="meter" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${percentUsed.toFixed(0)}" aria-label="Credit used"><div style="width:${percentUsed}%"></div></div>
      <div class="account-row" style="margin-top:8px"><span>${percentUsed.toFixed(1)}% of your limit used</span><b>${utilizationVerdict(percentUsed)}</b></div>`
    : '';
  const paidFromHtml = paidFrom.length
    ? `<div class="detail-section"><h4>Paid from</h4>${paidFrom.map((move) => `<div class="split-row"><span>${escapeHtml(database.accounts.get(move.from)?.name || move.from)} · ${move.count}×</span><span class="num">${formatMoney(move.total)}</span></div>`).join('')}</div>`
    : '';

  return `<section class="card span-7 rise">
      <div class="card-head"><div><h2 class="card-title">${escapeHtml(card.name)}</h2><p class="card-sub">Balance read from your card screenshot ${coverage?.latestSnapshot ? escapeHtml(formatTimeAgo(coverage.latestSnapshot.takenAt)) : ''}</p></div>${trend}</div>
      <div style="display:flex;gap:28px;flex-wrap:wrap;align-items:flex-end;margin-bottom:14px">
        <div><div class="stat-label">You owe</div><div class="account-balance num">${formatMoney(owed)}</div></div>
        ${limitFigures}
      </div>
      ${meter}
      ${notItemizedNote(database, coverage, owed)}
      ${paidFromHtml}
    </section>`;
}

/**
 * When payments plus what you owe add up to more than the screenshots have itemized, some card
 * charges haven't been seen yet. Says how much, and which dates still need screenshots.
 */
function notItemizedNote(database, coverage, owed) {
  if (!coverage || coverage.notItemizedYet <= 1) return '';

  const gaps = database.card?.gaps || [];
  const whatToDo = gaps.length
    ? ` No screenshot covers ${gaps.map((gap) => `${escapeHtml(formatShortDate(gap.from))} – ${escapeHtml(formatShortDate(gap.to))}`).join(' or ')} yet; upload screenshots of that stretch and the next sync fills it in.`
    : ' Upload screenshots of older card transactions and the next sync fills it in.';
  const credits = coverage.otherCredits > 0.004 ? ` and ${formatMoney(coverage.otherCredits)} in other credits` : '';

  return `<div class="note-box" style="margin-top:16px"><b>${formatMoney(coverage.notItemizedYet)} of card spending isn't itemized yet.</b> `
    + `Your payments to the card (${formatMoney(coverage.paid)})${credits} plus what you owe now (${formatMoney(owed)}) mean about ${formatMoney(coverage.mustHaveBeenCharged)} has gone on this card, `
    + `but screenshots only show ${formatMoney(coverage.itemized)}.${whatToDo}</div>`;
}

function dataAndSyncCard(database) {
  const isDemo = database.source === 'demo';
  let signedIn = '—';
  if (!isDemo) signedIn = escapeHtml(rememberedEmail() || (currentAccessToken() ? 'Yes' : 'Session expired; tap Sync'));
  const lastSyncTime = database.lastSyncAt ? ` <span class="small-print">(${escapeHtml(formatTimestamp(database.lastSyncAt))})</span>` : '';

  return `<section class="card span-5 rise">
    <div class="card-head"><div><h2 class="card-title">Data & sync</h2><p class="card-sub">${isDemo ? 'Demo mode' : 'Google Drive · FinTrack/Database'}</p></div></div>
    <dl class="detail-list">
      <dt>Nightly sync</dt><dd>${escapeHtml(formatTimeAgo(database.lastSyncAt))}${lastSyncTime}</dd>
      <dt>Fetched here</dt><dd>${escapeHtml(formatTimeAgo(database.fetchedAt))}</dd>
      <dt>Signed in</dt><dd>${signedIn}</dd>
      <dt>Transactions</dt><dd class="num">${database.transactions.length} across ${countOf(database.months.length, 'month')}</dd>
    </dl>
    <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:16px">
      <button class="btn small" data-action="sync">${ICONS.sync}Sync now</button>
      ${database.folderId ? `<a class="btn small" href="${driveFolderLink(database.folderId)}" target="_blank" rel="noopener">${ICONS.googleDrive}Open database${ICONS.externalLink}</a>` : ''}
      ${isDemo ? '<button class="btn small" data-action="exit-demo">Exit demo</button>' : `<button class="btn small" data-action="sign-out">${ICONS.logout}Sign out</button>`}
    </div>
  </section>`;
}
