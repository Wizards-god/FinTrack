// Spendable: how much you can spend right now without carrying a balance on your card,
// how that number is worked out, and how long it lasts at your recent pace.

import { escapeHtml } from '../core/dom.js';
import {
  countOf, formatBalance, formatMoney, formatShortDate, formatTimeAgo, formatTimestamp, pluralWord, splitMoney,
} from '../core/format.js';
import { forecastSpendable } from '../finance/forecast.js';
import { describeHousingPayments } from '../finance/rent.js';
import { setApartPhrase } from '../finance/set-apart.js';
import { amountOwed, cashIn, recentBurnRate, spendableMoney, spendableRunway } from '../finance/spendable.js';
import { drawForecastChart } from '../ui/charts/forecast-chart.js';

const ONE_HOUR_MS = 60 * 60 * 1000;
const ONE_DAY_MS = 24 * ONE_HOUR_MS;
const DAYS_IN_A_YEAR = 365;
const BANK_DATA_IS_OLD_AFTER_MS = 36 * ONE_HOUR_MS; // Cashflow refreshes daily, so 36h means a missed refresh
const CARD_DATA_IS_OLD_AFTER_MS = 3 * ONE_DAY_MS; // the card balance is only as fresh as your last screenshot

export function spendablePage({ database }) {
  const money = spendableMoney(database);
  const burnRate = recentBurnRate(database, 30);
  const forecast = forecastSpendable(database);

  const html = `
  <div class="grid">
    ${spendableHero(database, money)}

    ${forecastCard(forecast)}

    <section class="card span-7">
      <div class="card-head"><div><h2 class="card-title">How it adds up</h2><p class="card-sub">Available balances, so pending debits are already taken out</p></div></div>
      ${equation(database, money)}
      ${splitBar(money)}
      <p class="card-sub" style="margin-top:12px">Money you've moved into investments isn't counted.</p>
    </section>

    ${howLongItLasts(database, money, burnRate)}

    ${money.creditCards.map((card) => cardSummary(database, card)).join('')}
  </div>`;

  // The chart needs the page to be in the document before it can measure itself and draw.
  const mount = (page) => drawForecastChart(page.querySelector('#forecast-chart'), forecast);

  return { title: 'Spendable', subtitle: 'What you can spend without carrying a balance on your card', html, mount };
}

/* -------------------------------------------------------------------------- */
/* Next 30 days                                                               */
/* -------------------------------------------------------------------------- */

/** "Will I make it?": the chart of spendable over the next 30 days, the warning if there is one, and what it assumed. */
function forecastCard(forecast) {
  const lowestIsToday = forecast.lowest.date === forecast.today;
  const lowestDay = lowestIsToday ? 'today' : formatShortDate(forecast.lowest.date);

  return `<section class="card span-12 forecast-card">
      <div class="card-head"><div><h2 class="card-title">Next ${forecast.days} days</h2><p class="card-sub">Where spendable is heading if you spend like you usually do</p></div></div>
      ${forecastWarning(forecast.warning)}
      <div id="forecast-chart"></div>
      <div class="legend">
        <span><i class="line dashed" style="background:var(--accent)"></i><span>Spendable, expected</span></span>
        <span><i style="background:color-mix(in srgb, var(--accent) 22%, transparent)"></i><span>Likely range</span></span>
        <span><i class="dot" style="background:var(--warning)"></i><span>Bill</span></span>
        <span><i class="dot" style="background:var(--positive)"></i><span>Money in</span></span>
      </div>
      <div class="forecast-figures">
        <div><div class="stat-label">Lowest point</div><div class="stat-value num ${forecast.lowest.value < 0 ? 'negative' : ''}">${formatBalance(forecast.lowest.value)}</div><div class="stat-note">${escapeHtml(lowestDay)}</div></div>
        <div><div class="stat-label">In ${countOf(forecast.days, 'day')}</div><div class="stat-value num ${forecast.endValue < 0 ? 'negative' : ''}">${formatBalance(forecast.endValue)}</div><div class="stat-note">${escapeHtml(formatShortDate(forecast.path[forecast.path.length - 1].date))}</div></div>
        <div><div class="stat-label">Everyday spending</div><div class="stat-value num">${formatMoney(forecast.dailySpend)}<span class="unit"> / day</span></div><div class="stat-note">Not counting bills</div></div>
      </div>
      <div class="forecast-lists">
        ${forecastList('Bills coming up', forecast.bills.map((bill) => ({ date: bill.date, name: bill.merchant, amount: -bill.amount })), 'No recurring bills found in this stretch.')}
        ${forecastList('Money coming in', forecast.income.map((deposit) => ({ date: deposit.date, name: deposit.label, amount: deposit.amount })), 'No regular income found, so none is assumed.')}
      </div>
      <p class="small-print forecast-assumptions">${forecastAssumptions(forecast)}</p>
    </section>`;
}

/** The banner above the chart: amber for "getting tight", red for "you'd run out". Nothing when all is well. */
function forecastWarning(warning) {
  if (!warning) return '';
  const isBelowZero = warning.level === 'below-zero';
  return `<p class="forecast-warning ${isBelowZero ? 'below-zero' : 'tight'}" role="status"><b>${isBelowZero ? 'Heads up.' : 'Keep an eye on it.'}</b> ${escapeHtml(warning.message)}</p>`;
}

/** A short list of what the forecast assumed: "Netflix · Nov 12 · $15.49". `amount` is signed (bills are negative). */
function forecastList(heading, items, emptyMessage) {
  const rows = items.map((item) => `
        <div class="split-row"><span>${escapeHtml(item.name)} <span class="forecast-date">· ${escapeHtml(formatShortDate(item.date))}</span></span><span class="num ${item.amount > 0 ? 'positive' : ''}">${formatMoney(Math.abs(item.amount))}</span></div>`).join('');
  return `<div class="detail-section"><h4>${escapeHtml(heading)}</h4>${rows || `<p class="small-print">${escapeHtml(emptyMessage)}</p>`}</div>`;
}

/** One small-print line saying how the numbers are made, so nobody mistakes a guess for a promise. */
function forecastAssumptions(forecast) {
  const basis = forecast.historyDays
    ? `Based on your spending over the last ${countOf(forecast.historyDays, 'day')}`
    : 'There isn’t enough history yet to know your usual spending';
  return `${basis}, plus the recurring bills and regular income found in your history. One-off purchases and bills aren’t known ahead of time, so treat this as a guide, not a promise.`;
}

/** When the newest card-balance reading was taken: the latest screenshot, else the account's as-of. */
function cardBalanceTakenAt(database, money) {
  const latestSnapshot = database.card?.snapshots[database.card.snapshots.length - 1];
  return latestSnapshot?.takenAt || money.creditCards[0]?.asOf;
}

function spendableHero(database, money) {
  const amount = splitMoney(money.spendable);
  const isNegative = money.spendable < 0;

  // Freshness: the oldest bank refresh, and the newest card screenshot.
  const bankTimes = money.bankAccounts.map((account) => account.syncedAt || account.asOf).filter(Boolean).sort();
  const oldestBankData = bankTimes[0];
  const cardDataTakenAt = cardBalanceTakenAt(database, money);
  // A bare day ("2026-10-16") counts as the end of that day.
  const bankDataTime = oldestBankData && new Date(oldestBankData.length <= 10 ? `${oldestBankData}T23:59:00` : oldestBankData).getTime();
  const bankDataIsOld = oldestBankData && Date.now() - bankDataTime > BANK_DATA_IS_OLD_AFTER_MS;
  const cardDataIsOld = cardDataTakenAt && Date.now() - new Date(cardDataTakenAt).getTime() > CARD_DATA_IS_OLD_AFTER_MS;

  const explanation = isNegative
    ? `You owe <b class="num">${formatMoney(-money.spendable)}</b> more on your card than you have in your bank accounts.`
    : 'Everything in your bank accounts minus what you owe on your card. Spend up to this and you can still pay the card off in full.';

  let freshnessWarning = '';
  if (bankDataIsOld || cardDataIsOld) {
    const bankPart = bankDataIsOld ? `Bank balances are from ${escapeHtml(formatTimestamp(oldestBankData))}. ` : '';
    const cardPart = cardDataIsOld ? `The card balance is from a screenshot taken ${escapeHtml(formatTimeAgo(cardDataTakenAt))}; take a new one for an exact number.` : '';
    freshnessWarning = `<p class="hero-note warn-line">${bankPart}${cardPart}</p>`;
  }

  return `<section class="card hero span-12" aria-label="Spendable">
      <div>
        <div class="hero-label">Spendable now</div>
        <div class="hero-value num">${escapeHtml(amount.whole)}<span class="cents">${escapeHtml(amount.cents)}</span></div>
      </div>
      <p class="hero-note">${explanation}</p>
      ${freshnessWarning}
    </section>`;
}

/** The working: each bank account, their total, minus each card, equals spendable. */
function equation(database, money) {
  const bankRows = money.bankAccounts.map((account) => {
    const mask = account.mask ? `··${escapeHtml(account.mask)} · ` : '';
    const asOfTime = account.syncedAt || account.asOf;
    const asOf = asOfTime ? `as of ${escapeHtml(formatTimestamp(asOfTime))}` : '';
    return `
      <div class="equation-row">
        <span class="equation-name"><span>${escapeHtml(account.name)}</span><small>${mask}${asOf}</small></span>
        <span class="equation-amount num">${formatMoney(cashIn(account))}</span>
      </div>`;
  }).join('');

  const cardDataTakenAt = cardBalanceTakenAt(database, money);
  const cardRows = money.creditCards.map((card) => `
      <div class="equation-row minus">
        <span class="equation-name"><span>${escapeHtml(card.name)} owed</span><small>${cardDataTakenAt ? `from your card screenshot, ${escapeHtml(formatTimestamp(cardDataTakenAt))}` : ''}</small></span>
        <span class="equation-amount num">−${formatMoney(amountOwed(card))}</span>
      </div>`).join('');

  return `<div class="equation">
        ${bankRows}
        <div class="equation-row total"><span class="equation-name"><span>Cash in your accounts</span></span><span class="equation-amount num">${formatMoney(money.cash)}</span></div>
        ${cardRows}
        <div class="equation-row result"><span class="equation-name"><span>Spendable</span></span><span class="equation-amount num ${money.spendable < 0 ? '' : 'positive'}">${formatBalance(money.spendable)}</span></div>
      </div>`;
}

/** A bar split into "spendable" (green) and "set aside for the card" (hatched). */
function splitBar(money) {
  const spendablePercent = money.cash > 0 ? Math.max(0, Math.min(100, (money.spendable / money.cash) * 100)) : 0;
  const setAside = Math.min(money.owed, Math.max(money.cash, 0));
  return `<div class="split-bar" role="img" aria-label="${formatMoney(money.spendable)} spendable and ${formatMoney(money.owed)} set aside for the card, out of ${formatMoney(money.cash)} cash">
        <div class="split-spendable" style="width:${spendablePercent}%"></div>
        <div class="split-owed" style="width:${100 - spendablePercent}%"></div>
      </div>
      <div class="legend">
        <span><i style="background:var(--positive)"></i><span>Spendable <span class="num">${formatMoney(Math.max(money.spendable, 0))}</span></span></span>
        <span><i class="hatch"></i><span>Set aside for the card <span class="num">${formatMoney(setAside)}</span></span></span>
      </div>`;
}

/** An amount in its own .num element, so "Hide amounts" blurs it. */
const amountHtml = (amount) => `<span class="num">${formatMoney(amount)}</span>`;

/**
 * Spending pace over the last 30 days, and how many days spendable lasts at that pace. One-time purchases and
 * housing aren't in the pace, so it says how much was left out; the rent comes back in as a dip on each due day.
 */
function howLongItLasts(database, money, burnRate) {
  const runway = spendableRunway(database, money.spendable, burnRate);
  const setApart = setApartPhrase(burnRate.oneTime, burnRate.housing, amountHtml);

  let body;
  if (burnRate.total > 0) {
    let runwayHtml = '';
    if (runway) runwayHtml = runwayHtmlFor(runway);
    else if (money.spendable < 0) runwayHtml = '<p class="card-sub">Nothing to run down: spendable is below zero.</p>';
    const leftOut = setApart ? `, not counting ${setApart}` : '';
    body = `<div class="stat-value num">${formatMoney(burnRate.perDay)}<span class="unit"> / day</span></div>
           <p class="card-sub" style="margin:4px 0 16px">${amountHtml(burnRate.total)} left your accounts for purchases and card bills since ${escapeHtml(formatShortDate(burnRate.start))}${leftOut}.</p>
           ${runwayHtml}`;
  } else if (setApart) {
    // Only one-time purchases or housing in the window: say so, rather than claim nothing left the accounts.
    body = `<div class="empty"><b>No regular spending in the last 30 days</b>${setApart} left your accounts, not counted.</div>`;
  } else {
    body = '<div class="empty"><b>No spending in the last 30 days</b>Nothing left your accounts for purchases or card bills.</div>';
  }

  return `<section class="card span-5">
      <div class="card-head"><div><h2 class="card-title">How long it lasts</h2><p class="card-sub">At your pace over the last 30 days</p></div></div>
      ${body}
      <p class="card-sub" style="margin-top:14px">Transfers between your own accounts, tuition and investing aren't counted. Card charges are counted when you pay the card.</p>
    </section>`;
}

/** The big number of days and the sentence under it, with the rent it counted (see spendableRunway). */
function runwayHtmlFor(runway) {
  const rentClause = runway.payments.length ? `, counting ${describeHousingPayments(runway.payments, amountHtml)}` : '';
  if (runway.moreThanDays != null) {
    const years = runway.moreThanDays / DAYS_IN_A_YEAR;
    return `<div class="runway">More than ${years} ${pluralWord(years, 'year')}</div><p class="card-sub" style="margin-top:2px">Spendable lasts more than ${years} ${pluralWord(years, 'year')} at this pace if nothing new comes in${rentClause}.</p>`;
  }
  return `<div class="runway"><span class="num">${runway.days}</span> ${pluralWord(runway.days, 'day')}</div><p class="card-sub" style="margin-top:2px">Spendable runs out around <b style="color:var(--text)">${escapeHtml(formatShortDate(runway.runsOutOn))}</b> if nothing new comes in${rentClause}.</p>`;
}

/** What it takes to clear the card, how much of the limit is used, and any stretch no screenshot covers. */
function cardSummary(database, card) {
  const owed = amountOwed(card);
  const limit = card.limit || database.card?.limit;
  const percentUsed = limit ? Math.min(100, (owed / limit) * 100) : null;
  const gaps = database.card?.gaps || [];

  const availability = limit ? ` · <span class="num">${formatMoney(limit - owed)}</span> of <span class="num">${formatMoney(limit)}</span> available` : '';
  const meter = percentUsed != null
    ? `<div class="meter" role="meter" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${percentUsed.toFixed(0)}" aria-label="Credit used"><div style="width:${percentUsed}%"></div></div>
        <div class="account-row" style="margin-top:8px"><span>${percentUsed.toFixed(1)}% of the limit used</span><b class="num">${formatMoney(owed)}</b></div>`
    : '';
  const gapNote = gaps.length
    ? `<p class="card-sub" style="margin-top:12px">The balance is exact (it's read from your screenshot), but some charges aren't itemized yet: no screenshot covers ${gaps.map((gap) => `${escapeHtml(formatShortDate(gap.from))} – ${escapeHtml(formatShortDate(gap.to))}`).join(', ')}.</p>`
    : '';

  return `<section class="card span-12">
        <div class="card-head"><div><h2 class="card-title">${escapeHtml(card.name)}</h2><p class="card-sub">Pay <span class="num">${formatMoney(owed)}</span> to clear it${availability}</p></div><a class="card-link" href="/accounts">Card details →</a></div>
        ${meter}
        ${gapNote}
      </section>`;
}
