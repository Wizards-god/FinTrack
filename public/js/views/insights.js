// Insights: what stands out in your spending. This week in a few lines, where the month is heading,
// the bills and subscriptions that keep coming back, anything unusual, the places you spend the most,
// when you tend to spend, and spending semester by semester. Everything is worked out for "today" as referenceDate gives it, so the
// demo shows real results too.
//
// Overview and Review show the unusual items as well, so the two pieces they share are exported from
// here: unusualActivity and unusualItemHtml.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { addDays, addMonths, countOf, formatMoney, formatMonthName, formatShortDate, formatWholeDollars } from '../core/format.js';
import { sumBy } from '../core/math.js';
import { findAnomalies, UNUSUAL_WINDOW_DAYS } from '../finance/anomalies.js';
import { compareHref } from '../finance/compare.js';
import { setApartSentence, weeklyDigest } from '../finance/digest.js';
import { allowedCategoryKinds } from '../data/records.js';
import { groupColor, ONE_TIME_KIND } from '../finance/kinds.js';
import { merchantHref } from '../finance/merchants.js';
import { dailySpending, spendingByWeekday, spendingByWeekdayAndTime } from '../finance/patterns.js';
import { projectMonthEnd } from '../finance/projection.js';
import { findRecurring } from '../finance/recurring.js';
import { semesterFromKey, semesterSummaries } from '../finance/semesters.js';
import { firstTransactionDate, referenceDate, spendingByMerchant } from '../finance/spending.js';
import { summarizeTransactions } from '../finance/totals.js';
import { yearsWithData } from '../finance/year.js';
import { categoryBars } from '../ui/charts/category-bars.js';
import { comparisonsCardHtml } from '../ui/comparisons.js';
import { calendarHeatmapHtml, weekdayTimeHeatmapHtml } from '../ui/charts/heatmap.js';
import { dismissalChecker, dismissedIds } from '../ui/dismissals.js';
import { notificationsEnabled, notificationsSupported } from '../ui/notifications.js';
import { transactionRow } from '../ui/transaction-row.js';
import { streaksInsightCardHtml } from './streaks.js';

const RECENT_DAYS = 90; // Top merchants and the weekday and time-of-day patterns look at the last 90 days
const CALENDAR_WEEKS = 16; // the calendar shows about four months of days
const TOP_MERCHANT_COUNT = 10;
const MOST_TRANSACTIONS_LISTED = 4; // under an unusual item on Review; a category running high can have dozens
const ABOUT_THE_SAME_SHARE = 0.05; // a forecast within 5% of last month reads as "about the same"

const WEEKDAY_FULL_NAMES = {
  Mon: 'Monday', Tue: 'Tuesday', Wed: 'Wednesday', Thu: 'Thursday', Fri: 'Friday', Sat: 'Saturday', Sun: 'Sunday',
};

export function insightsPage({ database }) {
  const today = referenceDate(database);
  const digest = weeklyDigest(database, { today, isDismissed: dismissalChecker() });
  const projection = projectMonthEnd(database, today.slice(0, 7), { today });
  const recurring = findRecurring(database, { today });
  const unusual = unusualActivity(database, { today });
  const recent = recentSpending(database, today);

  const html = `
  <div class="grid">
    ${thisWeekCard(database, digest, { isAlone: !projection })}
    ${projectionCard(projection)}
    ${unusualCard(database, unusual)}
    ${recurringCard(recurring)}
    ${topMerchantsCard(database, recent)}
    ${whenYouSpendCard(database, today, recent)}
    ${streaksInsightCardHtml(database, today)}
    ${comparisonsCardHtml(database, today)}
    ${semesterCard(database)}
    ${compareCard(database)}
    ${reportCard()}
    ${yearCard(database, today)}
  </div>`;

  // A long calendar scrolls sideways on a phone. Start it at the newest weeks, which are the interesting ones.
  const mount = (page) => {
    const calendar = page.querySelector('.calendar-scroll');
    if (calendar) calendar.scrollLeft = calendar.scrollWidth;
  };

  const waitingCount = unusual.needsALook.length;
  const subtitle = `As of ${escapeHtml(formatShortDate(today))} · ${waitingCount ? `${countOf(waitingCount, 'thing')} to look at` : 'nothing unusual'}`;
  return { title: 'Insights', subtitle, html, mount };
}

/* -------------------------------------------------------------------------- */
/* Shared with Overview and Review                                            */
/* -------------------------------------------------------------------------- */

/**
 * Everything unusual in the last UNUSUAL_WINDOW_DAYS days (finance/anomalies.js), split into what still
 * needs a look and what you've already marked as fine: { needsALook: [...], markedFine: [...] }, both
 * newest first. needsALook is the same list activeAnomalies gives; working both out from one
 * findAnomalies call saves doing the sums twice.
 */
export function unusualActivity(database, { today = referenceDate(database) } = {}) {
  const isDismissed = dismissalChecker();
  const dismissedByYou = dismissedIds();
  const everything = findAnomalies(database, { today });
  return {
    needsALook: everything.filter((anomaly) => !isDismissed(anomaly)),
    // Only the items you marked yourself, since those are the ones Restore can bring back. An item hidden
    // because its purchases were covered by another one you marked comes back when you restore that one.
    markedFine: everything.filter((anomaly) => dismissedByYou.has(anomaly.id)),
  };
}

/**
 * One unusual item, laid out like the other items on Review: what it is, when and in which category,
 * the amount, the sentence explaining why, and buttons.
 *   showTransactions  list the transactions involved under the sentence (Review does; Insights keeps it short)
 *   markedFine        an item you've already marked as fine: it gets a Restore button instead
 *
 * The buttons are handled in app.js: data-action="dismiss-insight" / "restore-insight" with
 * data-insight-id, and data-transaction-id opens the detail sheet.
 */
export function unusualItemHtml(database, anomaly, { showTransactions = false, markedFine = false } = {}) {
  // A category running high is about the month so far, not one day.
  const when = anomaly.type === 'surge' ? `${formatMonthName(anomaly.date.slice(0, 7))} so far` : formatShortDate(anomaly.date);

  return `<div class="review-item">
      <div class="review-what">${escapeHtml(anomaly.title)} <span class="small-print">· ${escapeHtml(when)} · ${escapeHtml(anomaly.category)}</span></div>
      <div class="num" style="font-weight:500">${formatMoney(anomaly.amount)}</div>
      <div class="review-why">${escapeHtmlMarkingAmounts(anomaly.message)}</div>
      ${showTransactions && !markedFine ? involvedTransactionsHtml(database, anomaly) : ''}
      <div class="review-actions">${unusualItemButtons(database, anomaly, { showTransactions, markedFine })}</div>
    </div>`;
}

/**
 * The buttons under an unusual item:
 *   - a category running high links to that category's purchases this month in Activity (there's no
 *     one transaction to open);
 *   - any other item opens its (first) transaction, unless the transactions are listed already;
 *   - an unusually large purchase also gets "Mark as one-time" (changes the purchase's category to
 *     One-time; data/changes.js), for a trip or a big one-off buy that isn't part of your normal spending;
 *   - "Looks fine" hides it from now on, and "Restore" brings a hidden one back.
 */
function unusualItemButtons(database, anomaly, { showTransactions, markedFine }) {
  const id = escapeHtml(anomaly.id);
  // Every item has the same buttons, so each one's accessible name says which item it's for:
  // "Looks fine: Possible duplicate, Dining Out, Oct 12" rather than five buttons all called "Looks fine".
  const about = escapeHtml(`${anomaly.title}, ${anomaly.category}, ${formatShortDate(anomaly.date)}`);
  if (markedFine) {
    return `<button type="button" class="btn small" data-action="restore-insight" data-insight-id="${id}" aria-label="Restore: ${about}">Restore</button>`;
  }

  const buttons = [];
  if (anomaly.type === 'surge') {
    const searchHref = categoryMonthSearchHref(anomaly.category, anomaly.date.slice(0, 7));
    buttons.push(`<a class="btn small" href="${escapeHtml(searchHref)}" aria-label="See purchases: ${escapeHtml(anomaly.category)}">See purchases</a>`);
  } else if (!showTransactions) {
    buttons.push(`<button type="button" class="btn small" data-transaction-id="${escapeHtml(anomaly.transactionIds[0])}" aria-label="Details: ${about}">Details</button>`);
  }
  // Only when the purchase can be moved: a split has its own categories, so it has no One-time to pick.
  const transaction = database.transactionsById.get(anomaly.transactionIds[0]);
  if (anomaly.type === 'large' && transaction && allowedCategoryKinds(transaction).includes(ONE_TIME_KIND)) {
    buttons.push(`<button type="button" class="btn small" data-action="mark-one-time" data-for-transaction="${escapeHtml(anomaly.transactionIds[0])}" aria-label="Mark as one-time: ${about}">Mark as one-time</button>`);
  }
  buttons.push(`<button type="button" class="btn small" data-action="dismiss-insight" data-insight-id="${id}" aria-label="Looks fine: ${about}">Looks fine</button>`);
  return buttons.join('');
}

/** The transactions behind an unusual item, in the order the item lists them, with "and 2 more purchases" after the first few. */
function involvedTransactionsHtml(database, anomaly) {
  const transactions = anomaly.transactionIds
    .map((transactionId) => database.transactionsById.get(transactionId))
    .filter(Boolean);
  const shown = transactions.slice(0, MOST_TRANSACTIONS_LISTED);
  const hiddenCount = transactions.length - shown.length;

  const rows = shown.map((transaction) => transactionRow(database, transaction, { showDate: true })).join('');
  const more = hiddenCount > 0 ? `<div class="small-print">and ${countOf(hiddenCount, 'more purchase')}</div>` : '';
  return `<div class="list unusual-transactions">${rows}${more}</div>`;
}

/**
 * Activity, showing one category's purchases in one month:
 * categoryMonthSearchHref("Shopping", "2026-10") → "/activity?cat=Shopping&q=month%3A2026-10".
 * The category goes in Activity's Category dropdown (cat=), which matches it exactly. A cat: in the
 * search box would also match a whole group of the same name (Shopping takes in Clothing and Gifts).
 */
function categoryMonthSearchHref(category, month) {
  return `/activity?cat=${encodeURIComponent(category)}&q=${encodeURIComponent(`month:${month}`)}`;
}

/* -------------------------------------------------------------------------- */
/* This week                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * The weekly digest on screen: the headline, where the money went, the biggest purchase and what's
 * coming up. finance/digest.js also writes these as plain sentences (`lines`), for notifications;
 * here they're built from the numbers instead, so the biggest purchase can be a real row you can tap.
 * `isAlone` widens the card when there's no projection card beside it.
 */
function thisWeekCard(database, digest, { isAlone }) {
  const range = `${formatShortDate(digest.from)} – ${formatShortDate(digest.to)}`;
  const comparedWith = digest.usualWeek != null ? ' · compared with the 4 weeks before' : '';

  let usualWeekNote = '';
  if (digest.usualWeek != null && digest.purchaseCount > 0) {
    const usualWeek = `<span class="num">${formatMoney(digest.usualWeek)}</span>`;
    usualWeekNote = `<p class="small-print insight-note">A usual week, the average of the 4 before this one, comes to ${usualWeek}.</p>`;
  }

  // One-time purchases and housing aren't in the headline's number, so a sentence under it says they exist.
  const oneTimeNote = setApartSentence(digest)
    ? `<p class="small-print insight-note">${escapeHtmlMarkingAmounts(setApartSentence(digest))}</p>` : '';

  return `<section class="card ${isAlone ? 'span-12' : 'span-7'}">
      ${cardHeadHtml('This week', `${escapeHtml(range)}${comparedWith}`)}
      <p class="insight-lead">${escapeHtmlMarkingAmounts(digest.headline)}</p>
      ${oneTimeNote}
      ${usualWeekNote}
      ${topCategoriesHtml(digest.topCategories)}
      ${biggestPurchaseHtml(database, digest.biggestPurchase)}
      ${comingUpHtml(digest.upcoming)}
      ${notificationsFooter(database)}
    </section>`;
}

function topCategoriesHtml(topCategories) {
  if (!topCategories.length) return '';
  const rows = topCategories.map((top) => `<div class="split-row">
        <span class="bar-name"><span class="dot" style="background:${groupColor(top.group)}"></span><span>${escapeHtml(top.category)}</span></span>
        <span class="num">${formatMoney(top.amount)}</span>
      </div>`).join('');
  return `<div class="detail-section"><h4>Where it went</h4>${rows}</div>`;
}

function biggestPurchaseHtml(database, transaction) {
  if (!transaction) return '';
  const row = transactionRow(database, transaction, { showDate: true });
  return `<div class="detail-section"><h4>Biggest purchase</h4><div class="list">${row}</div></div>`;
}

/** Recurring charges due in the next 7 days, each linking to its merchant's page. */
function comingUpHtml(upcoming) {
  if (!upcoming.length) {
    return `<div class="detail-section"><h4>Coming up</h4>
        <p class="small-print" style="margin:0">No regular charges due in the next 7 days.</p>
      </div>`;
  }

  // The latest charge is the best guess for the next one: it already has any new price.
  const rows = upcoming.map((item) => {
    const when = `${formatShortDate(item.nextDate)}, ${daysAwayText(item.daysUntil)}`; // "Oct 18, in 2 days"
    return `<a class="split-row" href="${escapeHtml(merchantHref(item.merchant))}">
        <span>${escapeHtml(item.merchant)} <span class="small-print">· ${escapeHtml(when)}</span></span>
        <span class="num">${formatMoney(item.latestAmount)}</span>
      </a>`;
  }).join('');
  return `<div class="detail-section"><h4>Coming up in the next 7 days</h4>${rows}</div>`;
}

/** -2 → "not charged yet" (it's late), 0 → "today", 1 → "tomorrow", 5 → "in 5 days". */
function daysAwayText(daysUntil) {
  if (daysUntil < 0) return 'not charged yet';
  if (daysUntil === 0) return 'today';
  if (daysUntil === 1) return 'tomorrow';
  return `in ${daysUntil} days`;
}

/**
 * Turning notifications on or off, next to the summary they'd send. Left out where the browser can't
 * show notifications, and in the demo, which never sends any (ui/notifications.js only sends for
 * your own data). The button's data-action="notifications" is handled in app.js.
 */
function notificationsFooter(database) {
  if (!notificationsSupported() || database.source === 'demo') return '';

  const isOn = notificationsEnabled();
  const explanation = isOn
    ? 'Notifications are on: this summary every Monday, and a note when something unusual turns up.'
    : 'Get this summary every Monday, and a note when something unusual turns up.';
  return `<div class="insight-footer">
      <p class="small-print">${explanation} They arrive when FinTrack syncs, while it’s open or in a background tab.</p>
      <button type="button" class="btn small" data-action="notifications">${isOn ? 'Turn off notifications' : 'Turn on notifications'}</button>
    </div>`;
}

/* -------------------------------------------------------------------------- */
/* Month-end projection                                                       */
/* -------------------------------------------------------------------------- */

/**
 * Where this month is heading at the current pace (see finance/projection.js for how it's worked out):
 * the forecast, the likely range, what it assumes for each day left, and last month for comparison.
 */
function projectionCard(projection) {
  if (!projection) return '';
  const monthName = formatMonthName(projection.month);
  const head = cardHeadHtml('Month-end projection', `${escapeHtml(monthName)} so far, and where it’s heading at this pace`);

  // Nothing spent and nothing to carry forward (a brand-new history): a forecast of $0 says nothing.
  if (projection.projected < 0.5) {
    return `<section class="card span-5">${head}
        <div class="empty"><b>Nothing to go on yet</b>The forecast starts once there’s some spending in ${escapeHtml(monthName)}.</div>
      </section>`;
  }

  // On the last day there's nothing left to forecast.
  if (projection.daysLeft === 0) {
    return `<section class="card span-5">${head}
        <p class="insight-lead">${escapeHtml(monthName)} ends today, at <span class="num">${formatMoney(projection.spentSoFar)}</span>.</p>
        ${comparedWithLastMonthHtml(projection, projection.spentSoFar)}
      </section>`;
  }

  const projected = `<span class="num">${formatWholeDollars(projection.projected)}</span>`;
  const range = `${formatWholeDollars(projection.low)}–${formatWholeDollars(projection.high)}`;
  const dayOfMonth = `<span class="small-print">· day ${projection.day} of ${projection.daysInMonth}</span>`;

  return `<section class="card span-5">${head}
      <p class="insight-lead">At this pace you’ll finish ${escapeHtml(monthName)} at about ${projected}.</p>
      ${comparedWithLastMonthHtml(projection, projection.projected)}
      ${projectionBarHtml(projection)}
      ${figureRowHtml(`Spent so far ${dayOfMonth}`, formatMoney(projection.spentSoFar))}
      ${figureRowHtml('Likely range', range)}
      ${figureRowHtml(`Assumed for each of the ${countOf(projection.daysLeft, 'day')} left`, formatMoney(projection.dailyRate))}
      <p class="small-print insight-note">${projectionMethodHtml(projection)}</p>
    </section>`;
}

/** A label on the left and an amount on the right, with a line underneath. `labelHtml` is HTML. */
function figureRowHtml(labelHtml, amountText) {
  return `<div class="split-row"><span>${labelHtml}</span><span class="num">${escapeHtml(amountText)}</span></div>`;
}

/** "That's about $691 more than September, which came to $474.97." Empty when there's no last month. */
function comparedWithLastMonthHtml(projection, monthTotal) {
  if (projection.lastMonthTotal == null) return '';

  const lastMonthName = escapeHtml(formatMonthName(addMonths(projection.month, -1)));
  const lastMonthAmount = `<span class="num">${formatMoney(projection.lastMonthTotal)}</span>`;
  const difference = monthTotal - projection.lastMonthTotal;

  if (Math.abs(difference) <= Math.abs(projection.lastMonthTotal) * ABOUT_THE_SAME_SHARE) {
    return `<p class="small-print insight-note">About the same as ${lastMonthName}, which came to ${lastMonthAmount}.</p>`;
  }
  const moreOrLess = difference > 0 ? 'more' : 'less';
  const differenceAmount = `<span class="num">${formatWholeDollars(Math.abs(difference))}</span>`;
  return `<p class="small-print insight-note">That’s about ${differenceAmount} ${moreOrLess} than ${lastMonthName}, which came to ${lastMonthAmount}.</p>`;
}

/**
 * A bar for the month: spent so far (solid), the rest of the forecast (striped, like the dashed line
 * on Overview), and the likely range (a soft band). The bar's full width is the top of the range.
 * The numbers are written out underneath, so the bar itself is hidden from screen readers.
 */
function projectionBarHtml(projection) {
  const percentOfTop = (amount) => (projection.high > 0 ? Math.max(0, Math.min(100, (amount / projection.high) * 100)) : 0);
  const spentPercent = percentOfTop(projection.spentSoFar);
  const projectedPercent = percentOfTop(projection.projected);
  const lowPercent = percentOfTop(projection.low);

  return `<div class="projection-bar" aria-hidden="true">
      <span class="projection-range" style="left:${lowPercent}%;right:0"></span>
      <span class="projection-spent" style="width:${spentPercent}%"></span>
      <span class="projection-ahead" style="left:${spentPercent}%;width:${projectedPercent - spentPercent}%"></span>
    </div>`;
}

/** A sentence or two on what the forecast is based on, so it reads as a pace rather than a promise. */
function projectionMethodHtml(projection) {
  if (!projection.usedHistory) {
    return `There isn’t much history yet, so this carries ${escapeHtml(formatMonthName(projection.month))}’s own pace forward.`;
  }
  return `Each day left is assumed to cost about what a typical day did lately (<span class="num">${formatMoney(projection.typicalDay)}</span>), `
    + `blended with ${escapeHtml(formatMonthName(projection.month))}’s own pace, which counts for more as the month goes on. `
    + 'About 4 months in 5 should end inside the likely range.';
}

/* -------------------------------------------------------------------------- */
/* Unusual activity                                                           */
/* -------------------------------------------------------------------------- */

/** Each unusual item with its buttons. Dismissed ones are only counted here; Review lists them for restoring. */
function unusualCard(database, { needsALook, markedFine }) {
  const items = needsALook.map((anomaly) => unusualItemHtml(database, anomaly)).join('');
  const nothingUnusual = `<div class="empty"><b>Nothing unusual</b>No surprise charges, doubles or categories running high in the last ${UNUSUAL_WINDOW_DAYS} days.</div>`;

  let markedFineNote = '';
  if (markedFine.length) {
    const itOrThem = markedFine.length === 1 ? 'it' : 'them';
    markedFineNote = `<p class="small-print insight-note">${countOf(markedFine.length, 'item')} marked as fine. You can bring ${itOrThem} back on Review.</p>`;
  }

  const subtitle = `Spending from the last ${UNUSUAL_WINDOW_DAYS} days that stands out · these wait on Review too`;
  return `<section class="card span-12">
      ${cardHeadHtml('Unusual activity', subtitle, '<a class="card-link" href="/review">Review →</a>')}
      ${items || nothingUnusual}
      ${markedFineNote}
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Recurring and subscriptions                                                */
/* -------------------------------------------------------------------------- */

/** Every recurring charge, biggest monthly cost first, with what they add up to each month and year. */
function recurringCard(recurring) {
  const head = cardHeadHtml('Recurring and subscriptions', 'Charges that come back on a schedule, found across all your history', '<a class="card-link" href="/subscriptions">Subscription watch →</a>');
  if (!recurring.length) {
    return `<section class="card span-6">${head}
        <div class="empty"><b>Nothing regular yet</b>Bills and subscriptions show up here once they’ve charged on a schedule a couple of times.</div>
      </section>`;
  }

  // What you're still paying for. A charge that has probably been cancelled stays in the list, but not in the sums.
  const stillCharging = recurring.filter((item) => !item.isLapsed);
  const perMonth = `<span class="num">${formatMoney(sumBy(stillCharging, (item) => item.monthlyCost))}</span>`;
  const perYear = `<span class="num">${formatMoney(sumBy(stillCharging, (item) => item.yearlyCost))}</span>`;

  const lapsedCount = recurring.length - stillCharging.length;
  const lapsedNote = lapsedCount ? ` Not counting ${countOf(lapsedCount, 'charge')} that ${lapsedCount === 1 ? 'has' : 'have'} probably been cancelled.` : '';

  return `<section class="card span-6">${head}
      <p class="insight-lead">About ${perMonth} a month in regular charges, or ${perYear} a year.</p>
      <p class="small-print insight-note">${countOf(recurring.length, 'charge')} found.${lapsedNote} Tap one to see every payment.</p>
      <div class="list" style="margin-top:10px">${recurring.map(recurringRowHtml).join('')}</div>
    </section>`;
}

/**
 * One recurring charge: "StreamBox [Price up 15%]" over "Monthly · was $12.99, now $14.99 · next Nov 5",
 * with what it costs a month and a year on the right. Links to the merchant's page.
 */
function recurringRowHtml(item) {
  const pills = [];
  if (item.priceChange) pills.push(priceChangePill(item.priceChange));
  if (item.isNew) pills.push('<span class="pill accent">New</span>');
  if (item.isLapsed) pills.push('<span class="pill">Probably cancelled</span>');

  const price = item.priceChange
    ? `was <span class="num">${formatMoney(item.priceChange.from)}</span>, now <span class="num">${formatMoney(item.priceChange.to)}</span>`
    : `usually <span class="num">${formatMoney(item.typicalAmount)}</span>`;
  // Never print a date that has passed as "next": a late charge is "due", a lapsed one shows when it last came.
  let when = `next ${formatShortDate(item.nextDate)}`;
  if (item.isOverdue) when = `due ${formatShortDate(item.nextDate)}, not charged yet`;
  if (item.isLapsed) when = `last charged ${formatShortDate(item.lastDate)}`;

  // Both costs are shown. The one that matches the schedule is the big figure (a month for most charges,
  // a year for a yearly bill), and the other sits under it in small print.
  const isYearly = item.cadence === 'yearly';
  const mainCost = isYearly ? item.yearlyCost : item.monthlyCost;
  const mainUnit = isYearly ? 'a year' : 'a month';
  const otherCost = isYearly ? item.monthlyCost : item.yearlyCost;
  const otherUnit = isYearly ? 'a month' : 'a year';

  return `<a class="recurring-row ${item.isLapsed ? 'is-lapsed' : ''}" href="${escapeHtml(merchantHref(item.merchant))}">
      <span class="recurring-name"><span>${escapeHtml(item.merchant)}</span>${pills.join('')}</span>
      <span class="recurring-meta">${escapeHtml(sentenceCase(item.cadence))} · ${price} · ${escapeHtml(when)}</span>
      <span class="recurring-cost">
        <span class="num">${formatMoney(mainCost)}</span><small>${mainUnit}</small>
        <small><span class="num">${formatMoney(otherCost)}</span> ${otherUnit}</small>
      </span>
    </a>`;
}

/** "Price up 15%" (worth noticing) or "Price down 10%" (good news). */
function priceChangePill(priceChange) {
  if (priceChange.percent < 0) return `<span class="pill positive">Price down ${Math.abs(priceChange.percent)}%</span>`;
  return `<span class="pill warning">Price up ${priceChange.percent}%</span>`;
}

/** "every 2 weeks" → "Every 2 weeks" */
function sentenceCase(text) {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/* -------------------------------------------------------------------------- */
/* Top merchants                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The days and transactions the "recent" sections look at: the last 90 days up to today, or less when
 * the history is shorter (days before the first transaction aren't quiet days, they're days with no data).
 * Gives back { from, to, transactions }.
 */
function recentSpending(database, today) {
  const from = laterOf(addDays(today, -(RECENT_DAYS - 1)), firstTransactionDate(database) ?? today);
  const transactions = database.transactions.filter((transaction) => transaction.date >= from && transaction.date <= today);
  return { from, to: today, transactions };
}

/** The places you spent the most at lately, as bars that link to each merchant's page. */
function topMerchantsCard(database, recent) {
  const allSpending = summarizeTransactions(database, recent.transactions).spent;
  const rows = spendingByMerchant(database, recent.transactions)
    .filter((merchant) => merchant.total > 0.004) // a place where refunds cancelled out the spending isn't a "top" place
    .slice(0, TOP_MERCHANT_COUNT)
    .map((merchant) => ({
      label: merchant.merchant,
      value: merchant.total,
      color: groupColor(merchant.group),
      href: merchantHref(merchant.merchant),
    }));

  // The percentages are each place's share of all spending in those days, not just of the ten shown.
  const subtitle = `${escapeHtml(recentDaysWording(recent).label)} · share of all spending`;
  return `<section class="card span-6">
      ${cardHeadHtml('Top merchants', subtitle, '<a class="card-link" href="/compare">Compare →</a>')}
      ${categoryBars(rows, { total: allSpending })}
    </section>`;
}

/**
 * How to describe the recent days: { label: 'Last 90 days', phrase: 'over the last 90 days' }, or
 * { label: 'Since Jul 20', phrase: 'since Jul 20' } when the history doesn't reach back that far.
 */
function recentDaysWording({ from, to }) {
  const isFullWindow = from === addDays(to, -(RECENT_DAYS - 1));
  if (isFullWindow) return { label: `Last ${RECENT_DAYS} days`, phrase: `over the last ${RECENT_DAYS} days` };
  return { label: `Since ${formatShortDate(from)}`, phrase: `since ${formatShortDate(from)}` };
}

/* -------------------------------------------------------------------------- */
/* When you spend                                                             */
/* -------------------------------------------------------------------------- */

/**
 * Three views of when the money goes: a calendar of the last 16 weeks, an average day of the week,
 * and a grid of weekday × time of day (card purchases only: only they come with a time).
 */
function whenYouSpendCard(database, today, recent) {
  const calendarFrom = laterOf(addDays(today, -(CALENDAR_WEEKS * 7 - 1)), firstTransactionDate(database) ?? today);
  const days = dailySpending(database, { from: calendarFrom, to: today });
  const head = cardHeadHtml('When you spend', 'Day by day, by day of the week and by time of day · darker means more spent');

  const anySpending = days.some((day) => day.total > 0);
  if (!anySpending) {
    return `<section class="card span-12">${head}
        <div class="empty"><b>No spending yet</b>Patterns show up here once there’s some history.</div>
      </section>`;
  }

  const weekdays = spendingByWeekday(database, recent.transactions, { from: recent.from, to: recent.to });
  const weekdayAndTime = spendingByWeekdayAndTime(database, recent.transactions);
  const { phrase } = recentDaysWording(recent);

  // Two columns on a wide screen: the calendar (it's narrow) above the weekday bars, and the grid beside them.
  return `<section class="card span-12">${head}
      <div class="when-split">
        <div>
          <div class="detail-section">
            <h4>Day by day</h4>
            <p class="small-print insight-note">The last ${CALENDAR_WEEKS} weeks · tap a day to see it in Activity</p>
            ${calendarHeatmapHtml(days, { today })}
          </div>
          <div class="detail-section">
            <h4>By day of the week</h4>
            <p class="small-print insight-note">What an average Monday, Tuesday… came to ${escapeHtml(phrase)}</p>
            ${weekdayBarsHtml(weekdays)}
          </div>
        </div>
        <div>
          <div class="detail-section">
            <h4>By time of day</h4>
            <p class="small-print insight-note">Card purchases ${escapeHtml(phrase)}</p>
            ${weekdayTimeHeatmapHtml(weekdayAndTime)}
          </div>
        </div>
      </div>
    </section>`;
}

/** One bar per day of the week: what an average one of those days came to. The busiest day fills the track. */
function weekdayBarsHtml(weekdays) {
  const largest = Math.max(...weekdays.map((weekday) => weekday.averagePerDay), 0.01);

  const rows = weekdays.map((weekday) => {
    const barLengthPercent = (weekday.averagePerDay / largest) * 100;
    const name = WEEKDAY_FULL_NAMES[weekday.weekday] || weekday.weekday; // "Mon" → "Monday"
    return `<div class="bar-row" role="row">
        <span class="bar-name" role="cell"><span>${escapeHtml(name)}</span></span>
        <span class="bar-track" role="cell" aria-hidden="true"><span class="bar-fill" style="width:${barLengthPercent}%;background:var(--accent)"></span></span>
        <span class="bar-value num" role="cell">${formatMoney(weekday.averagePerDay)}</span>
      </div>`;
  }).join('');

  return `<div class="bars" role="table" aria-label="Average spending by day of the week">${rows}</div>`;
}

/* -------------------------------------------------------------------------- */
/* By semester                                                                */
/* -------------------------------------------------------------------------- */

/**
 * Regular spending semester by semester, newest first (finance/semesters.js has where each one starts
 * and ends): what it came to, per day (so far, for the one under way), and any one-time purchases and housing on
 * their own. A semester with one before it that has data links to Compare, that one against this one.
 * Nothing when there are no transactions.
 */
function semesterCard(database) {
  const semesters = semesterSummaries(database);
  if (!semesters.length) return '';

  const head = cardHeadHtml('By semester', 'Regular spending each semester and summer · one-time purchases and housing apart');
  const canCompare = semesters.some((row) => row.previousKey);
  const tapNote = canCompare ? ' Tap one to compare it with the one before it.' : '';
  return `<section class="card span-6">${head}
      <div class="list">${semesters.map(semesterRowHtml).join('')}</div>
      <p class="small-print insight-note">Spring is January to May, Summer June and July, Fall August to December.${tapNote}</p>
    </section>`;
}

/**
 * One semester: "Fall 2026 [So far]" over "$24.10 a day over 116 days · + $389.00 one-time · compare with
 * Spring 2026", with its regular spending on the right. Every amount is in .num, so Hide amounts blurs it.
 */
function semesterRowHtml(row) {
  const soFar = row.isCurrent ? '<span class="pill">So far</span>' : '';

  const details = [];
  if (row.dayCount > 0) {
    details.push(`<span class="num">${formatMoney(row.spentPerDay)}</span> a day over ${countOf(row.dayCount, 'day')}`);
  }
  if (row.totals.oneTime > 0.004) details.push(`+ <span class="num">${formatMoney(row.totals.oneTime)}</span> one-time`);
  if (row.totals.housing > 0.004) details.push(`+ <span class="num">${formatMoney(row.totals.housing)}</span> housing`);
  const previous = row.previousKey ? semesterFromKey(row.previousKey) : null;
  if (previous) details.push(`compare with ${escapeHtml(previous.label)}`);

  const inside = `<span class="recurring-name"><span>${escapeHtml(row.label)}</span>${soFar}</span>
      <span class="recurring-meta">${details.join(' · ')}</span>
      <span class="recurring-cost"><span class="num">${formatMoney(row.totals.spent)}</span><small>${row.isCurrent ? 'spent so far' : 'spent'}</small></span>`;

  // Only a semester with one before it to compare with is a link; the rest are plain rows.
  if (!previous) return `<div class="recurring-row">${inside}</div>`;
  return `<a class="recurring-row" href="${escapeHtml(compareHref(previous.key, row.key))}">${inside}</a>`;
}

/* -------------------------------------------------------------------------- */
/* Compare, and the PDF report                                                */
/* -------------------------------------------------------------------------- */

/**
 * A link to the Compare page, set to the newest month and the one before it. The page lets you pick any
 * other two months, two semesters, or any two ranges of days.
 */
function compareCard(database) {
  const head = cardHeadHtml('Compare', 'Any two months, semesters or ranges of days, side by side');
  const months = database.months;
  if (months.length < 2) {
    // With one month of data, Compare starts on its first half against its second half.
    return `<section class="card span-6">${head}
        <p class="hero-note">Pick any two stretches of days and see the totals, every category, and the places that changed the most.</p>
        <div class="insight-actions"><a class="btn small" href="/compare">Compare →</a></div>
      </section>`;
  }

  const newestName = escapeHtml(formatMonthName(months[months.length - 1]));
  const beforeName = escapeHtml(formatMonthName(months[months.length - 2]));
  const href = compareHref(months[months.length - 2], months[months.length - 1]);
  return `<section class="card span-6">${head}
      <p class="hero-note">See how ${newestName} compares with ${beforeName}: the totals, every category, and the places that changed the most.</p>
      <div class="insight-actions"><a class="btn small" href="${escapeHtml(href)}">Compare ${beforeName} and ${newestName} →</a></div>
    </section>`;
}

/** The PDF spending report (and the CSV beside it). The button's data-action="export" opens the export sheet (app.js). */
function reportCard() {
  return `<section class="card span-6">
      ${cardHeadHtml('Spending report', 'A PDF to keep or share')}
      <p class="hero-note">A summary of any month or range of dates: totals, categories and places, with the full list of transactions if you want it. The same sheet makes a CSV of every transaction, for a spreadsheet.</p>
      <div class="insight-actions"><button type="button" class="btn small" data-action="export">Make a PDF report</button></div>
    </section>`;
}

/** A link to the Year in review page, for the year it is now. Nothing when there's no spending in that year. */
function yearCard(database, today) {
  const year = today.slice(0, 4);
  if (!yearsWithData(database).includes(year)) return '';

  return `<section class="card span-6">
      ${cardHeadHtml('Year in review', 'Your year in numbers')}
      <p class="hero-note">The whole year on one page: month by month, where the money went, your top places and subscriptions, and how it compares with last year.</p>
      <div class="insight-actions"><a class="btn small" href="/year">Your ${escapeHtml(year)} so far →</a></div>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/**
 * A card's heading: the title, a one-line note on what it covers, and an optional link on the right.
 * `subtitleHtml` and `linkHtml` are HTML, so anything from the data in them must be escaped already.
 */
function cardHeadHtml(title, subtitleHtml, linkHtml = '') {
  return `<div class="card-head"><div><h2 class="card-title">${escapeHtml(title)}</h2><p class="card-sub">${subtitleHtml}</p></div>${linkHtml}</div>`;
}

/** The later of two calendar days. ISO dates sort as text, so a plain comparison works. */
function laterOf(firstDate, secondDate) {
  return firstDate > secondDate ? firstDate : secondDate;
}
