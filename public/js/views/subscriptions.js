// Subscription watch: the page (/subscriptions) that keeps an eye on everything that renews.
// It shows what changed (a price rise, a trial that turned into a subscription, something new, a charge
// from something you planned to cancel), asks "Still using it?" because a bank can't know, tracks what
// you plan to cancel, and lists everything that renews. The numbers come from finance/subscriptions.js.
//
// This file also exports:
//   subscriptionActions(app)    the buttons on the page, spread into app.js's actions
//   subscriptionAlertRowHtml    one row for Overview's "Needs a look" list
//   subscriptionAlertCountFor   how many alerts that row stands for
//
// Your decisions (keep, plan to cancel, "got it") are app settings (data/settings.js), so they reach
// Google Drive like budgets do. Each button's aria-label names the merchant, so a screen reader hears
// "Keep: StreamBox" rather than five buttons all called "Keep".

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { countOf, formatMoney, formatShortDate } from '../core/format.js';
import { changeSettings, currentSettings } from '../data/settings.js';
import { merchantHref } from '../finance/merchants.js';
import { referenceDate } from '../finance/spending.js';
import { subscriptionWatch } from '../finance/subscriptions.js';

// "Still using it?" asks about this many at a time, biggest cost first, so the page stays short.
const MOST_TO_REVIEW_AT_ONCE = 5;

// How each kind of alert is named in the one-line summary on Overview: [one, several].
const ALERT_TYPE_NAMES = {
  'price-up': ['price rise', 'price rises'],
  'trial-ended': ['trial ended', 'trials ended'],
  new: ['new subscription', 'new subscriptions'],
  'still-charging': ['charge after cancelling', 'charges after cancelling'],
};

/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

export function subscriptionsPage({ database }) {
  const today = referenceDate(database);
  const marks = currentSettings().subscriptionMarks || {};
  const watch = watchFor(database, today);

  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <div class="grid">
    ${hasAnythingToShow(watch) ? bodyHtml(watch, today, marks) : emptyHtml()}
  </div>`;

  const alertCount = watch.alerts.length;
  const subtitle = alertCount ? `${countOf(alertCount, 'thing')} to look at` : 'Nothing new';
  return { title: 'Subscription watch', subtitle, html };
}

/** The watch for this database with the decisions saved in the settings. */
function watchFor(database, today) {
  const settings = currentSettings();
  return subscriptionWatch(database, {
    today,
    marks: settings.subscriptionMarks || {},
    dismissed: settings.dismissed || [],
  });
}

/**
 * True when the page has something to say. Not only when charges recur: a trial that just turned into a
 * subscription, or a plan to cancel, matters even before anything has charged on a schedule twice.
 */
function hasAnythingToShow(watch) {
  return [watch.items, watch.alerts, watch.cancelling, watch.cancelled].some((list) => list.length > 0);
}

function emptyHtml() {
  return `<section class="card span-12">
      <div class="empty"><b>Nothing regular yet</b>Subscriptions show up here once they’ve charged on a schedule a couple of times.</div>
    </section>`;
}

function bodyHtml(watch, today, marks) {
  // The Cancelled and Probably cancelled cards share a row when both are shown; one alone fills it.
  const sideBySide = watch.cancelled.length > 0 && watch.lapsed.length > 0;
  const stoppedCardSpan = sideBySide ? 'span-6' : 'span-12';

  return [
    heroHtml(watch),
    alertsCardHtml(watch.alerts, marks),
    reviewCardHtml(watch.toReview),
    cancellingCardHtml(watch.cancelling, today),
    cancelledCardHtml(watch.cancelled, stoppedCardSpan),
    lapsedCardHtml(watch.lapsed, stoppedCardSpan),
    everythingCardHtml(watch.items),
  ].join('');
}

/* -------------------------------------------------------------------------- */
/* The top card                                                               */
/* -------------------------------------------------------------------------- */

/** "About $120.00 a month" with the yearly cost, how many charges that is, and any saving from cancelling. */
function heroHtml({ totals, savedPerYear }) {
  const saved = savedPerYear > 0
    ? `<span class="subscription-saved">Cancelling saved you about <b class="num">${formatMoney(savedPerYear)}</b> a year</span>`
    : '';
  return `<section class="card hero span-12">
      <div>
        <div class="hero-label">Regular charges</div>
        <div class="hero-value"><span class="num">${formatMoney(totals.monthly)}</span> <span class="subscription-unit">a month</span></div>
      </div>
      <div class="hero-meta">
        <span>About <b class="num" style="color:var(--text)">${formatMoney(totals.yearly)}</b> a year</span>
        <span>across <span class="num">${countOf(totals.count, 'regular charge')}</span></span>
        ${saved}
      </div>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Worth a look                                                               */
/* -------------------------------------------------------------------------- */

function alertsCardHtml(alerts, marks) {
  const head = cardHeadHtml('Worth a look', 'Price rises, trials that ended, new subscriptions and charges you meant to stop');
  if (!alerts.length) {
    return `<section class="card span-12">${head}
        <p class="small-print">Nothing new. We’ll point out price rises, new subscriptions and trials that turn into charges.</p>
      </section>`;
  }
  return `<section class="card span-12">${head}${alerts.map((alert) => alertRowHtml(alert, marks)).join('')}</section>`;
}

/** One alert: the headline, the sentence, and its buttons. A still-charging alert can only be answered by a decision. */
function alertRowHtml(alert, marks) {
  const merchant = escapeHtml(alert.merchant);
  const detailsLink = `<a class="btn small" href="${escapeHtml(merchantHref(alert.merchant))}" aria-label="Details: ${merchant}">Details</a>`;

  // The yearly cost and price saved with the original decision, kept when the decision is renewed.
  const yearlyCost = marks[alert.key]?.yearlyCost ?? 0;
  const price = marks[alert.key]?.price ?? 0;

  let buttons;
  if (alert.type === 'still-charging') {
    buttons = [
      decisionButton({ label: 'Plan to cancel still stands', status: 'cancelling', alert, yearlyCost, price }),
      decisionButton({ label: 'Keep it after all', status: 'keep', alert, yearlyCost, price }),
    ].join('');
  } else {
    buttons = `<button type="button" class="btn small" data-action="subscription-got-it" data-alert-id="${escapeHtml(alert.id)}" aria-label="Got it: ${merchant}">Got it</button>`;
  }

  return `<div class="review-item">
      <div class="review-what">${merchant} <span class="small-print">· ${escapeHtml(formatShortDate(alert.date))}</span></div>
      <div class="num" style="font-weight:500">${formatMoney(alert.amount)}</div>
      <div class="review-why">${escapeHtmlMarkingAmounts(alert.message)}</div>
      <div class="review-actions">${detailsLink}${buttons}</div>
    </div>`;
}

/** A button that records a decision about the alert's merchant. The yearly cost and price are remembered with it. */
function decisionButton({ label, status, alert, yearlyCost, price }) {
  return decisionButtonHtml({ label, status, key: alert.key, merchant: alert.merchant, yearlyCost, price });
}

/**
 * The markup shared by every Keep / Plan to cancel button; the click is handled by 'subscription-mark'.
 * `price` is one charge of the subscription: a later purchase only counts as "it charged again" when it
 * costs about that much.
 */
function decisionButtonHtml({ label, status, key, merchant, yearlyCost, price, isPrimary = false }) {
  return `<button type="button" class="btn small${isPrimary ? ' primary' : ''}" data-action="subscription-mark"`
    + ` data-key="${escapeHtml(key)}" data-status="${status}" data-merchant="${escapeHtml(merchant)}"`
    + ` data-yearly-cost="${Number(yearlyCost) || 0}" data-price="${Number(price) || 0}" aria-label="${escapeHtml(`${label}: ${merchant}`)}">${escapeHtml(label)}</button>`;
}

/* -------------------------------------------------------------------------- */
/* Still using it?                                                            */
/* -------------------------------------------------------------------------- */

function reviewCardHtml(toReview) {
  if (!toReview.length) return '';

  const shown = toReview.slice(0, MOST_TO_REVIEW_AT_ONCE);
  const rows = shown.map((item) => {
    const paid = `You’ve paid <span class="num">${formatMoney(item.paidSoFar)}</span> since ${escapeHtml(formatShortDate(item.firstDate))}`;
    const cost = costText(item);
    return `<div class="review-item">
        <div class="review-what">${escapeHtml(item.merchant)} <span class="small-print">· ${cost}</span></div>
        <div class="review-why" style="grid-column:1 / -1">${paid}.</div>
        <div class="review-actions">
          ${decisionButtonHtml({ label: 'Keep', status: 'keep', key: item.key, merchant: item.merchant, yearlyCost: item.yearlyCost, price: item.latestAmount })}
          ${decisionButtonHtml({ label: 'Plan to cancel', status: 'cancelling', key: item.key, merchant: item.merchant, yearlyCost: item.yearlyCost, price: item.latestAmount })}
        </div>
      </div>`;
  }).join('');

  const moreCount = toReview.length - shown.length;
  const moreNote = moreCount > 0 ? `<p class="small-print">${countOf(moreCount, 'more subscription')} to ask about once you’ve answered these.</p>` : '';

  return `<section class="card span-12">
      ${cardHeadHtml('Still using it?', 'Keep what you use, and plan to cancel what you don’t')}
      <p class="small-print subscription-note">Your bank can’t show whether you still use something, so FinTrack asks.</p>
      ${rows}${moreNote}
    </section>`;
}

/** "$14.99 a month" or "$120.00 a year": what one item costs on its own schedule. */
function costText(item) {
  const isYearly = item.cadence === 'yearly';
  const unit = isYearly ? 'a year' : 'a month';
  return `<span class="num">${formatMoney(isYearly ? item.yearlyCost : item.monthlyCost)}</span> ${unit}`;
}

/* -------------------------------------------------------------------------- */
/* Planning to cancel, cancelled, probably cancelled                          */
/* -------------------------------------------------------------------------- */

function cancellingCardHtml(cancelling, today) {
  if (!cancelling.length) return '';

  const rows = cancelling.map((entry) => {
    const yearly = `<span class="num">${formatMoney(entry.yearlyCost)}</span>`;
    // The data may simply stop before the charge was due, so a quiet month can't be called a cancellation yet.
    const dataNote = entry.dataThrough ? ` Your data runs through ${escapeHtml(formatShortDate(entry.dataThrough))}, so this can’t be confirmed yet.` : '';
    let sentence;
    if (entry.nextDate && entry.nextDate >= today) {
      sentence = `Next charge expected ${escapeHtml(formatShortDate(entry.nextDate))}. Cancel before then to save about ${yearly} a year.`;
    } else if (entry.nextDate) {
      sentence = `A charge was expected ${escapeHtml(formatShortDate(entry.nextDate))} and hasn’t come.${dataNote} If it stays quiet you’ll save about ${yearly} a year.`;
    } else {
      sentence = `No charge since you decided on ${escapeHtml(formatShortDate(entry.mark.at))}.${dataNote} If it stays quiet you’ll save about ${yearly} a year.`;
    }
    return `<div class="review-item">
        <div class="review-what">${escapeHtml(entry.merchant)}</div>
        <div class="review-why" style="grid-column:1 / -1">${sentence}</div>
        <div class="review-actions">
          <a class="btn small" href="${escapeHtml(merchantHref(entry.merchant))}" aria-label="Details: ${escapeHtml(entry.merchant)}">Details</a>
          <button type="button" class="btn small" data-action="subscription-unmark" data-key="${escapeHtml(entry.key)}" aria-label="Changed my mind: ${escapeHtml(entry.merchant)}">Changed my mind</button>
        </div>
      </div>`;
  }).join('');

  return `<section class="card span-12">${cardHeadHtml('Planning to cancel', 'Subscriptions you decided to stop')}${rows}</section>`;
}

function cancelledCardHtml(cancelled, span) {
  if (!cancelled.length) return '';

  const rows = cancelled.map((entry) => `<div class="split-row">
      <span>${escapeHtml(entry.merchant)} <span class="small-print">· planned ${escapeHtml(formatShortDate(entry.mark.at))}, no charge since</span></span>
      <span class="num">${formatMoney(entry.yearlyCost)} a year</span>
    </div>`).join('');

  return `<section class="card ${span}">
      ${cardHeadHtml('Cancelled', 'Planned cancellations that have stopped charging')}
      ${rows}
    </section>`;
}

function lapsedCardHtml(lapsed, span) {
  if (!lapsed.length) return '';

  const rows = lapsed.map((item) => `<a class="split-row" href="${escapeHtml(merchantHref(item.merchant))}">
      <span>${escapeHtml(item.merchant)} <span class="small-print">· last charged ${escapeHtml(formatShortDate(item.lastDate))}</span></span>
      <span class="num">${costText(item)}</span>
    </a>`).join('');

  return `<section class="card ${span}">
      ${cardHeadHtml('Probably cancelled', 'These stopped charging, but you didn’t tell us you cancelled them')}
      ${rows}
      <p class="small-print subscription-note">They aren’t counted in the totals or as savings.</p>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Everything that renews                                                     */
/* -------------------------------------------------------------------------- */

function everythingCardHtml(items) {
  const renewing = items.filter((item) => !item.isLapsed);
  if (!renewing.length) return '';

  return `<section class="card span-12">
      ${cardHeadHtml('Everything that renews', 'Biggest monthly cost first · tap one to see every payment')}
      <div class="list subscription-list">${renewing.map(renewalRowHtml).join('')}</div>
      <p class="small-print subscription-note">This list comes from charges that repeat on a steady schedule, so a subscription that has only charged once won’t be here yet.</p>
    </section>`;
}

/** One renewing charge, laid out like the rows on Insights: name and pills, details underneath, cost on the right. */
function renewalRowHtml(item) {
  const pills = [];
  if (item.mark?.status === 'keep') pills.push('<span class="pill positive">Keep</span>');
  if (item.mark?.status === 'cancelling') pills.push('<span class="pill warning">Plan to cancel</span>');
  if (item.priceChange) pills.push(item.priceChange.percent < 0
    ? `<span class="pill positive">Price down ${Math.abs(item.priceChange.percent)}%</span>`
    : `<span class="pill warning">Price up ${item.priceChange.percent}%</span>`);
  if (item.isNew) pills.push('<span class="pill accent">New</span>');

  // A date that has passed is never called "next": a late charge is "due".
  const when = item.isOverdue
    ? `due ${formatShortDate(item.nextDate)}, not charged yet`
    : `next ${formatShortDate(item.nextDate)}`;

  const isYearly = item.cadence === 'yearly';
  const otherCost = isYearly ? item.monthlyCost : item.yearlyCost;
  const otherUnit = isYearly ? 'a month' : 'a year';

  return `<a class="recurring-row" href="${escapeHtml(merchantHref(item.merchant))}">
      <span class="recurring-name"><span>${escapeHtml(item.merchant)}</span>${pills.join('')}</span>
      <span class="recurring-meta">${escapeHtml(sentenceCase(item.cadence))} · <span class="num">${formatMoney(item.latestAmount)}</span> a charge · ${escapeHtml(when)}</span>
      <span class="recurring-cost">
        <span class="num">${formatMoney(isYearly ? item.yearlyCost : item.monthlyCost)}</span><small>${isYearly ? 'a year' : 'a month'}</small>
        <small><span class="num">${formatMoney(otherCost)}</span> ${otherUnit}</small>
      </span>
    </a>`;
}

/* -------------------------------------------------------------------------- */
/* Overview's row                                                             */
/* -------------------------------------------------------------------------- */

/**
 * How many subscription alerts there are for `today`, so Overview's "Needs a look" subtitle can say
 * "1 subscription alert" in step with the row below.
 */
export function subscriptionAlertCountFor(database, today) {
  return watchFor(database, today).alerts.length;
}

/**
 * One row for Overview's "Needs a look" list, styled like a transaction row and linking here: the number
 * of alerts in the icon, "2 subscription alerts", and "1 price rise and 1 trial ended" under it.
 * Nothing ('') when there are no alerts.
 */
export function subscriptionAlertRowHtml(database, today) {
  const { alerts } = watchFor(database, today);
  if (!alerts.length) return '';

  return `<a class="transaction" href="/subscriptions">
      <span class="transaction-icon" style="--dot-color:var(--warning)" aria-hidden="true">${alerts.length}</span>
      <span class="transaction-main">
        <span class="transaction-title"><span>${countOf(alerts.length, 'subscription alert')}</span></span>
        <span class="transaction-meta" style="display:block">${escapeHtml(alertSummaryText(alerts))}</span>
      </span>
      <span class="transaction-amount" aria-hidden="true">→</span>
    </a>`;
}

/** "1 price rise and 1 trial ended", "2 new subscriptions", "1 price rise, 1 trial ended and 1 new subscription". */
function alertSummaryText(alerts) {
  const parts = [];
  for (const [type, [oneName, severalName]] of Object.entries(ALERT_TYPE_NAMES)) {
    const count = alerts.filter((alert) => alert.type === type).length;
    if (count) parts.push(`${count} ${count === 1 ? oneName : severalName}`);
  }
  if (parts.length < 2) return parts.join('');
  return `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`;
}

/* -------------------------------------------------------------------------- */
/* Buttons                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * The page's buttons, for app.js's actions table:
 *   subscription-mark     data-key, data-status ('keep' or 'cancelling'), data-merchant, data-yearly-cost, data-price
 *   subscription-unmark   data-key
 *   subscription-got-it   data-alert-id
 */
export function subscriptionActions(app) {
  return {
    'subscription-mark': (button) => {
      const { key, status, merchant } = button.dataset;
      if (!key || !['keep', 'cancelling'].includes(status)) return;

      const yearlyCost = Number(button.dataset.yearlyCost) || 0;
      const price = Number(button.dataset.price) || 0;
      const at = referenceDate(app.database);
      changeSettings({ type: 'mark-subscription', key, mark: { status, at, merchant: merchant || key, yearlyCost, price } });
      app.rebuild();
      app.showToast(status === 'keep' ? `Keeping ${merchant || 'it'}` : `Planning to cancel ${merchant || 'it'}`);
    },

    'subscription-unmark': (button) => {
      const { key } = button.dataset;
      if (!key) return;

      changeSettings({ type: 'mark-subscription', key, mark: null });
      app.rebuild();
      app.showToast('Plan removed');
    },

    'subscription-got-it': (button) => {
      const id = button.dataset.alertId;
      if (!id) return;

      changeSettings({ type: 'dismiss', entries: [id] });
      app.rebuild();
    },
  };
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** "every 2 weeks" → "Every 2 weeks" */
function sentenceCase(text) {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** A card's heading: the title and a one-line note. */
function cardHeadHtml(title, subtitle) {
  return `<div class="card-head"><div><h2 class="card-title">${escapeHtml(title)}</h2><p class="card-sub">${escapeHtml(subtitle)}</p></div></div>`;
}
