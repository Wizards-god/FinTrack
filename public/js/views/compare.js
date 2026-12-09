// Compare two periods (/compare?a=2026-09&b=2026-10): two months, two semesters
// (/compare?a=spring-2026&b=fall-2026), or any two ranges of days
// (/compare?a=2026-09-01..2026-09-15&b=2026-10-01..2026-10-15). The totals side by side, which categories
// and places went up or down, and where you spent in one period but not the other.
// The periods live in the address bar, so a comparison can be bookmarked and Back steps through them.

import { escapeHtml } from '../core/dom.js';
import { roundToCents } from '../core/math.js';
import { goTo } from '../core/navigation.js';
import { addDays, formatMoney, formatSignedMoney, lastDayOfMonth, MINUS_SIGN } from '../core/format.js';
import { compareHref, comparePeriods, percentChange, periodFromText, rangeText } from '../finance/compare.js';
import { groupColor, HOUSING_CATEGORY, ONE_TIME_CATEGORY } from '../finance/kinds.js';
import { merchantHref } from '../finance/merchants.js';
import { semesterFromKey, semesterSummaries } from '../finance/semesters.js';
import { netNote } from '../finance/totals.js';
import { ICONS } from '../icons.js';
import { monthChoiceGroups } from '../ui/period-picker.js';
import { attachSelectMenu, selectMenuHtml } from '../ui/select-menu.js';

const ONLY_IN_ONE_PERIOD_SHOWN = 8; // each "Only in …" list shows this many places, then "and N more"

// The period dropdowns' last choice. Every other choice is a month, like "2026-10", or a semester, like "fall-2026".
const CUSTOM_DATES = 'range';

export function comparePage({ database, period, params }) {
  if (!database.transactions.length) return nothingToComparePage();

  const { periodA, periodB } = chosenPeriods(database, period, params);
  const comparison = comparePeriods(database, periodA, periodB);

  const samePeriodNote = periodA.text === periodB.text
    ? '<div class="note-box" style="margin-bottom:16px">That\'s the same period twice. Pick two different ones to see what changed.</div>'
    : '';

  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  ${periodPicker(database, periodA, periodB)}
  ${samePeriodNote}
  <div class="grid">
    <div class="stats compare-totals span-12">
      ${spentTile(comparison)}
      ${moneyInTile(comparison)}
      ${netTile(comparison)}
      ${purchasesTile(comparison)}
    </div>
    ${categoriesCard(comparison)}
    ${merchantChangesCard(comparison)}
    ${onlyInOnePeriodCard(comparison)}
  </div>`;

  // Picking a period just changes the address; app.js redraws the page when the address changes.
  const mount = (page) => {
    const sides = { a: periodA, b: periodB };
    const show = (side, newPeriodText) => {
      const texts = { a: periodA.text, b: periodB.text, [side]: newPeriodText };
      goTo(compareHref(texts.a, texts.b));
    };
    for (const side of ['a', 'b']) attachSide(page, side, sides[side], show);
  };

  const subtitle = `How ${escapeHtml(comparison.b.label)} compares with ${escapeHtml(comparison.a.label)}`;
  return { title: 'Compare', subtitle, html, mount };
}

function nothingToComparePage() {
  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <section class="card">
    <div class="empty"><b>Nothing to compare yet</b>Comparing needs some spending history. Check back once the nightly sync has added some.</div>
  </section>`;
  return { title: 'Compare', html };
}

/**
 * Which two periods to compare. Periods named in the address bar win (a month, a semester or a range of days).
 * Otherwise B is the month you're looking at elsewhere in the app (or the newest month with data), and A
 * is the month with data just before it (or after it, when B is the oldest). With only one month of
 * data there's nothing before it, so its first half is compared with its second half.
 */
function chosenPeriods(database, period, params) {
  const months = database.months;
  const hasData = (month) => months.includes(month);
  let periodA = periodFromText(params.get('a'));
  let periodB = periodFromText(params.get('b'));
  if (periodA && periodB) return { periodA, periodB };

  if (months.length < 2) {
    const onlyMonth = months[0];
    const middle = `${onlyMonth}-15`;
    return {
      periodA: periodA || periodFromText(rangeText(`${onlyMonth}-01`, middle)),
      periodB: periodB || periodFromText(rangeText(addDays(middle, 1), lastDayOfMonth(onlyMonth))),
    };
  }

  if (!periodB) {
    const monthB = hasData(period?.month) ? period.month : months[months.length - 1];
    periodB = periodFromText(monthB);
  }
  if (!periodA) {
    const positionOfB = months.indexOf(periodB.month);
    let monthA = months[months.length - 2]; // B is a range of days or a semester: compare with the month before the newest
    if (positionOfB > 0) monthA = months[positionOfB - 1];
    else if (positionOfB === 0) monthA = months[1];
    periodA = periodFromText(monthA);
  }
  return { periodA, periodB };
}

/* -------------------------------------------------------------------------- */
/* Choosing the periods                                                       */
/* -------------------------------------------------------------------------- */

/**
 * The two period pickers: [September 2026] → [October 2026]. Each is a dropdown of the months with data,
 * then the semesters with data, plus "Custom dates…", which shows a From and a To date underneath for
 * any range of days.
 */
function periodPicker(database, periodA, periodB) {
  // Worked out once for both sides: the semesters that have any transaction, newest first.
  const semesters = semesterSummaries(database);
  return `<div class="compare-picker">
    ${sideHtml(database, semesters, 'a', 'First period', periodA)}
    <span class="compare-arrow" aria-hidden="true">${ICONS.arrowRight}</span>
    ${sideHtml(database, semesters, 'b', 'Second period', periodB)}
  </div>`;
}

/**
 * The dropdown's Semesters group: the semesters with data, newest first, named "Fall 2026". A semester
 * typed into the address bar that has no data is listed too, in its place by date, so the dropdown can
 * show it as chosen (a semester is never shown as custom dates). Null when there are none to list.
 */
function semesterChoiceGroup(semesters, period) {
  const listed = semesters.map((row) => ({ key: row.key, label: row.label, from: row.from }));
  const chosen = period.semester ? semesterFromKey(period.semester) : null;
  if (chosen && !listed.some((row) => row.key === chosen.key)) {
    listed.push({ key: chosen.key, label: chosen.label, from: chosen.from });
    listed.sort((first, second) => (first.from < second.from ? 1 : -1));
  }
  if (!listed.length) return null;
  return { heading: 'Semesters', options: listed.map((row) => ({ value: row.key, label: row.label })) };
}

/** One side of the picker: its label, the dropdown, and the From and To dates (shown for custom dates only). */
function sideHtml(database, semesters, side, title, period) {
  // A month the dropdown doesn't list (one with no data, typed into the address bar) shows as its dates.
  // A semester never does: it always has its own choice (see semesterChoiceGroup).
  const isCustom = !period.semester && (!period.month || !database.months.includes(period.month));
  const semesterGroup = semesterChoiceGroup(semesters, period);
  const choices = [
    ...monthChoiceGroups(database),
    ...(semesterGroup ? [semesterGroup] : []),
    // While a range is chosen, the button shows the range itself rather than "Custom dates…".
    { options: [{ value: CUSTOM_DATES, label: 'Custom dates…', buttonLabel: isCustom ? period.label : 'Custom dates…' }] },
  ];
  let selectedValue = period.month;
  if (period.semester) selectedValue = period.semester;
  else if (isCustom) selectedValue = CUSTOM_DATES;

  return `<div class="compare-side">
      <span class="form-label" id="compare-${side}-label">${escapeHtml(title)}</span>
      ${selectMenuHtml({ id: `compare-${side}`, labelId: `compare-${side}-label`, groups: choices, selectedValue, icon: ICONS.calendar })}
      <div class="compare-dates" id="compare-${side}-dates" ${isCustom ? '' : 'hidden'}>
        <label class="form-field"><span class="form-label">From</span><input class="form-input" type="date" id="compare-${side}-from" value="${escapeHtml(period.from)}"></label>
        <label class="form-field"><span class="form-label">To</span><input class="form-input" type="date" id="compare-${side}-to" value="${escapeHtml(period.to)}"></label>
      </div>
    </div>`;
}

/**
 * Makes one side of the picker work. Choosing a month or a semester shows it straight away. Choosing "Custom dates…"
 * shows the From and To dates (starting from the period on screen); changing either date shows that range.
 */
function attachSide(page, side, period, show) {
  const find = (selector) => page.querySelector(selector);
  const dates = find(`#compare-${side}-dates`);
  const fromInput = find(`#compare-${side}-from`);
  const toInput = find(`#compare-${side}-to`);

  attachSelectMenu(find(`#compare-${side}`), {
    onChange: (choice) => {
      if (choice !== CUSTOM_DATES) {
        show(side, choice);
        return;
      }
      dates.hidden = false;
      fromInput.focus();
    },
  });

  // A date input reports a change once a whole date is picked or typed. Both are needed for a range.
  const showRange = () => {
    if (fromInput.value && toInput.value) show(side, rangeText(fromInput.value, toInput.value));
  };
  fromInput.addEventListener('change', showRange);
  toInput.addEventListener('change', showRange);
}

/* -------------------------------------------------------------------------- */
/* Totals                                                                     */
/* -------------------------------------------------------------------------- */

/** An amount of money, ready for the page (privacy mode blurs anything in .num). */
const moneyHtml = (amount) => `<span class="num">${formatMoney(amount)}</span>`;

/**
 * "↓ $42.10 (6%)": how far a total moved from period A to period B.
 *   goodDirection  'down' when less is better (spending), 'up' when more is better (money in, net),
 *                  or null when neither (a count of purchases is just a count). Good turns green, like on Overview.
 *   formatChange   turns the size of the change into HTML
 *   percent        the change as a percent of A, or null to leave it out
 */
function changeHtml(change, { goodDirection, formatChange = moneyHtml, percent = null }) {
  if (Math.abs(change) < 0.005) return '<span class="delta">No change</span>';

  const wentDown = change < 0;
  let tone = '';
  if (goodDirection === 'down') tone = wentDown ? 'good' : 'bad';
  if (goodDirection === 'up') tone = wentDown ? 'bad' : 'good';

  const arrow = wentDown ? ICONS.arrowDown : ICONS.arrowUp;
  const percentText = percent != null ? ` (${Math.abs(percent)}%)` : '';
  return `<span class="delta ${tone}">${arrow}${formatChange(Math.abs(change))}${percentText}</span>`;
}

/**
 * One total for both periods: period B's figure big, then the change and period A's figure underneath.
 * `extraNotes` is a list of optional extra lines of small print (HTML), one line each.
 */
function totalTile(label, valueB, change, valueA, periodA, extraNotes = []) {
  return `<section class="card stat">
        <div class="stat-label">${label}</div>
        <div class="stat-value">${valueB}</div>
        <div class="stat-note">${change} vs ${valueA} in ${escapeHtml(periodA.shortLabel)}</div>
        ${extraNotes.map((note) => `<div class="stat-note">${note}</div>`).join('')}
      </section>`;
}

/**
 * Spent, with the change. When the two periods aren't the same length (a range of 10 days against a
 * whole month, or this month so far), the totals alone mislead, so spending per day is shown for both too.
 * One-time purchases and housing are not in "Spent", so when either period has any, each period's total is shown under it.
 */
function spentTile({ a, b }) {
  const change = b.totals.spent - a.totals.spent;
  const changeText = changeHtml(change, { goodDirection: 'down', percent: percentChange(a.totals.spent, change) });

  const notes = [];
  if (a.dayCount !== b.dayCount && a.dayCount > 0 && b.dayCount > 0) {
    notes.push(`${moneyHtml(b.spentPerDay)} a day over ${b.dayCount} days, vs ${moneyHtml(a.spentPerDay)} over ${a.dayCount}`);
  }
  if (a.totals.oneTime > 0.004 || b.totals.oneTime > 0.004) {
    notes.push(`+ ${moneyHtml(b.totals.oneTime)} one-time, vs + ${moneyHtml(a.totals.oneTime)} in ${escapeHtml(a.shortLabel)}`);
  }
  if (a.totals.housing > 0.004 || b.totals.housing > 0.004) {
    notes.push(`+ ${moneyHtml(b.totals.housing)} housing, vs + ${moneyHtml(a.totals.housing)} in ${escapeHtml(a.shortLabel)}`);
  }
  return totalTile('Spent', moneyHtml(b.totals.spent), changeText, moneyHtml(a.totals.spent), a, notes);
}

function moneyInTile({ a, b }) {
  const change = b.totals.moneyIn - a.totals.moneyIn;
  const changeText = changeHtml(change, { goodDirection: 'up', percent: percentChange(a.totals.moneyIn, change) });
  return totalTile('Money in', moneyHtml(b.totals.moneyIn), changeText, moneyHtml(a.totals.moneyIn), a);
}

/** Net can be below zero, so it shows its sign, and its change has no percent: a percent of a negative number misleads. */
function netTile({ a, b }) {
  const signedMoneyHtml = (amount) => `<span class="num">${formatSignedMoney(amount)}</span>`;
  const changeText = changeHtml(b.totals.net - a.totals.net, { goodDirection: 'up' });
  // One-time purchases and housing are in net but not in "Spent", so say so when either period has any (as Overview does).
  const largerOneTime = Math.max(a.totals.oneTime, b.totals.oneTime);
  const largerHousing = Math.max(a.totals.housing, b.totals.housing);
  const notes = largerOneTime > 0.004 || largerHousing > 0.004 ? [netNote(largerOneTime, largerHousing)] : [];
  return totalTile('Net', signedMoneyHtml(b.totals.net), changeText, signedMoneyHtml(a.totals.net), a, notes);
}

function purchasesTile({ a, b }) {
  const changeText = changeHtml(b.totals.purchaseCount - a.totals.purchaseCount, { goodDirection: null, formatChange: String });
  return totalTile('Purchases', String(b.totals.purchaseCount), changeText, String(a.totals.purchaseCount), a);
}

/* -------------------------------------------------------------------------- */
/* Categories                                                                 */
/* -------------------------------------------------------------------------- */

/** One row per category: two thin bars (A grey, B in the group's color) and the change, biggest change first. */
function categoriesCard({ a, b, categories }) {
  const head = `<div class="card-head"><div><h2 class="card-title">By category</h2>`
    + `<p class="card-sub">Grey bar ${escapeHtml(a.shortLabel)}, colored bar ${escapeHtml(b.shortLabel)} · biggest change first</p></div></div>`;

  // One-time purchases and housing each get a row of their own under the categories, when either period has any.
  const apart = [
    { label: ONE_TIME_CATEGORY, a: a.totals.oneTime, b: b.totals.oneTime },
    { label: HOUSING_CATEGORY, a: a.totals.housing, b: b.totals.housing },
  ].filter((row) => row.a > 0.004 || row.b > 0.004);
  if (!categories.length && !apart.length) {
    return `<section class="card span-12">${head}<div class="empty"><b>No spending in either period</b>Nothing to compare yet.</div></section>`;
  }

  // Every bar is measured against the biggest amount in either period, so the rows can be compared with each other.
  const largestAmount = Math.max(...categories.flatMap((row) => [row.a, row.b]), 0.01);
  const rows = categories.map((row) => categoryRow(row, largestAmount, a, b)).join('');

  // With no categories there is nothing above the apart rows, so they get no empty list and no separator line.
  const categoryRows = categories.length ? `<div class="compare-rows">${rows}</div>` : '';
  return `<section class="card span-12">${head}${categoryRows}${apart.length ? apartRows(apart, a, b, categories.length > 0) : ''}</section>`;
}

/** The One-time and Housing rows under the categories: no bars (they aren't regular spending), just both amounts and the change. */
function apartRows(rows, periodA, periodB, belowCategories) {
  const rowsHtml = rows.map((apartRow) => {
    const change = roundToCents(apartRow.b - apartRow.a);
    const row = { change, percentChange: percentChange(apartRow.a, change), b: apartRow.b };
    const label = `${apartRow.label}: ${formatMoney(apartRow.a)} in ${periodA.shortLabel}, ${formatMoney(apartRow.b)} in ${periodB.shortLabel}`;
    return `<div class="compare-row is-apart" role="group" aria-label="${escapeHtml(label)}">
      <span class="bar-name"><span class="dot hatched"></span><span>${escapeHtml(apartRow.label)}</span></span>
      <span class="compare-figures">
        <span class="num">${formatMoney(apartRow.a)} → ${formatMoney(apartRow.b)}</span>
        ${categoryChange(row)}
      </span>
    </div>`;
  });
  return `<div${belowCategories ? ' class="bars-apart"' : ''}>${rowsHtml.join('')}<p class="bar-note">Not in the totals above</p></div>`;
}

function categoryRow(row, largestAmount, periodA, periodB) {
  const color = groupColor(row.group);
  const label = `${row.category}: ${formatMoney(row.a)} in ${periodA.shortLabel}, ${formatMoney(row.b)} in ${periodB.shortLabel}`;

  return `<div class="compare-row" role="group" aria-label="${escapeHtml(label)}">
      <span class="bar-name"><span class="dot" style="background:${color}"></span><span>${escapeHtml(row.category)}</span></span>
      <span class="compare-bars" aria-hidden="true">
        ${thinBar(row.a, largestAmount, 'var(--palette-0)')}
        ${thinBar(row.b, largestAmount, color)}
      </span>
      <span class="compare-figures">
        <span class="num">${formatMoney(row.a)} → ${formatMoney(row.b)}</span>
        ${categoryChange(row)}
      </span>
    </div>`;
}

/** A bar as long as `amount` is compared with the largest amount. Nothing (or a net refund) draws no bar at all. */
function thinBar(amount, largestAmount, color) {
  const lengthPercent = Math.max(0, (amount / largestAmount) * 100);
  const isEmpty = amount <= 0.004;
  return `<span class="compare-bar ${isEmpty ? 'is-empty' : ''}" style="width:${lengthPercent}%;background:${color}"></span>`;
}

/** "+$22.20 · +41%", green when spending went down. A category new in period B says "new" instead of a percent. */
function categoryChange(row) {
  if (Math.abs(row.change) < 0.005) return '<small class="compare-change">No change</small>';

  // With no spending in period A there's no percent to show: the category is "new" if period B has
  // spending, and a refund on its own gets no label at all.
  let percentText = '';
  if (row.percentChange != null) percentText = ` · ${formatSignedPercent(row.percentChange)}`;
  else if (row.b > 0.004) percentText = ' · new';

  const spentLess = row.change < 0;
  return `<small class="compare-change num ${spentLess ? 'good' : ''}">${formatSignedMoney(row.change)}${percentText}</small>`;
}

/** 41 → "+41%", −12 → "−12%" (with a real minus sign). */
function formatSignedPercent(percent) {
  if (percent > 0) return `+${percent}%`;
  if (percent < 0) return `${MINUS_SIGN}${Math.abs(percent)}%`;
  return '0%';
}

/* -------------------------------------------------------------------------- */
/* Merchants                                                                  */
/* -------------------------------------------------------------------------- */

/** The places whose spending moved the most, each linking to its merchant page. */
function merchantChangesCard({ a, b, merchants }) {
  const rows = merchants.map((merchant) => {
    const spentLess = merchant.change < 0;
    return `<a class="change-row" href="${escapeHtml(merchantHref(merchant.merchant))}">
        <span class="change-name">${escapeHtml(merchant.merchant)}</span>
        <span class="change-figures num">${formatMoney(merchant.a)} → ${formatMoney(merchant.b)}</span>
        <span class="change-amount num ${spentLess ? 'positive' : ''}">${formatSignedMoney(merchant.change)}</span>
      </a>`;
  }).join('');

  const body = rows || '<div class="empty"><b>No changes</b>You spent the same at every place in both periods.</div>';
  return `<section class="card span-7">
      <div class="card-head"><div><h2 class="card-title">Biggest changes by merchant</h2><p class="card-sub">${escapeHtml(a.shortLabel)} → ${escapeHtml(b.shortLabel)} · green means you spent less</p></div></div>
      <div class="list">${body}</div>
    </section>`;
}

/** Places you spent at in one period but not the other. */
function onlyInOnePeriodCard({ a, b, newMerchants, goneMerchants }) {
  return `<section class="card span-5">
      <div class="card-head"><div><h2 class="card-title">New and gone</h2><p class="card-sub">Places you spent at in one period but not the other</p></div></div>
      ${merchantListSection(`Only in ${b.shortLabel}`, newMerchants)}
      ${merchantListSection(`Only in ${a.shortLabel}`, goneMerchants)}
    </section>`;
}

/** A short list of merchants with what you spent at each, linking to their pages. Long lists end with "and N more". */
function merchantListSection(title, merchants) {
  if (!merchants.length) {
    return `<div class="detail-section"><h4>${escapeHtml(title)}</h4><div class="small-print">None</div></div>`;
  }

  const shown = merchants.slice(0, ONLY_IN_ONE_PERIOD_SHOWN);
  const hiddenCount = merchants.length - shown.length;
  const rows = shown
    .map((merchant) => `<a class="split-row" href="${escapeHtml(merchantHref(merchant.merchant))}"><span>${escapeHtml(merchant.merchant)}</span><span class="num">${formatMoney(merchant.total)}</span></a>`)
    .join('');
  const more = hiddenCount > 0 ? `<div class="small-print" style="margin-top:6px">and ${hiddenCount} more</div>` : '';

  return `<div class="detail-section"><h4>${escapeHtml(title)}</h4>${rows}${more}</div>`;
}
