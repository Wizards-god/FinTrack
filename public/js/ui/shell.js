// The frame around every page: the sidebar (laptop), the top bar and tab bar (phone),
// the empty detail sheet, and the banners that sit above the page content.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { formatTimeAgo } from '../core/format.js';
import { failedEdits } from '../data/failed-edits.js';
import { currentAccessToken, isGoogleConfigured } from '../google/auth.js';
import { BRAND_MARK, ICONS } from '../icons.js';
import { activeAnomalies } from './dismissals.js';
import { lateSyncNoticeIsHidden } from './late-sync-notice.js';
import { isPrivacyOn } from './privacy.js';
import { themeButtonIcon, themeButtonLabel } from './theme-switch.js';

// A nightly run that is more than a day late (a day, plus a few hours of slack) is a missed run. Kept equal
// to the app's rule (core Banners.kt), so the two say the same thing.
const HOURS_BEFORE_SYNC_COUNTS_AS_LATE = 27;

/**
 * Everything waiting on you: flagged transactions, receipts that never matched, card stretches with
 * no screenshot, and unusual activity you haven't marked as fine yet.
 */
function needsReviewCount(database) {
  const flagged = database.transactions.filter((transaction) => transaction.flag).length;
  const staleReceipts = database.pendingReceipts.filter((receipt) => receipt.isStale).length;
  const cardGaps = database.card?.gaps.length || 0;
  const unusualActivity = activeAnomalies(database).length;
  const couldntApply = failedEdits(database).length;
  return flagged + staleReceipts + cardGaps + unusualActivity + couldntApply;
}

/** The badge with the number of things to review, or nothing when there's nothing to review. */
function reviewBadge(reviewCount) {
  return reviewCount ? `<span class="badge" aria-label="${reviewCount} to review">${reviewCount}</span>` : '';
}

/**
 * The navigation links. Hidden pages (a merchant, Compare months) get no link of their own; while one
 * is open, its parent (Insights) is the one marked as the current page.
 * forTabBar: the phone's tab bar, which leaves out pages marked inTabBar: false (Review, which has
 * its own button in the phone's top bar instead).
 */
function navigationLinks(routes, currentRouteName, reviewCount, { forTabBar = false } = {}) {
  const highlightedRouteName = routes[currentRouteName]?.parent || currentRouteName;

  return Object.entries(routes)
    .filter(([, route]) => !route.hidden)
    .filter(([, route]) => !(forTabBar && route.inTabBar === false))
    .map(([name, route]) => {
      const current = name === highlightedRouteName ? 'aria-current="page"' : '';
      const badge = name === 'review' ? reviewBadge(reviewCount) : '';
      return `<a href="/${name}" ${current}>${route.icon}<span>${route.label}</span>${badge}</a>`;
    })
    .join('');
}

function syncStatusHtml(database) {
  if (database.source === 'demo') return '<b>Demo data</b><br>Not your real accounts';
  return `Synced by Claude <b>${escapeHtml(formatTimeAgo(database.lastSyncAt))}</b><br>Fetched ${escapeHtml(formatTimeAgo(database.fetchedAt))}`;
}

/**
 * The "Hide amounts" switch. It works like a mute button: its name never changes, aria-pressed says
 * whether it's on (a screen reader hears "Hide amounts, toggle button, pressed"), and the icon shows
 * the current state: an open eye while amounts show, the eye struck through while they're hidden.
 */
function privacyButton(classes) {
  const amountsHidden = isPrivacyOn();
  return `<button class="${classes}" data-action="privacy" type="button" aria-pressed="${amountsHidden}" aria-label="Hide amounts" title="Hide amounts">`
    + `${amountsHidden ? ICONS.eyeOff : ICONS.eye}</button>`;
}

/**
 * Review on a phone: a flag button in the top bar, next to the theme button, carrying the same count
 * badge the sidebar shows. It's a link, so it's marked as the current page while Review is open.
 */
function topBarReviewLink(currentRouteName, reviewCount) {
  const current = currentRouteName === 'review' ? 'aria-current="page"' : '';
  const label = reviewCount ? `Review, ${reviewCount} to review` : 'Review';
  return `<a class="btn icon ghost topbar-review" href="/review" ${current} aria-label="${label}" title="Review">${ICONS.review}${reviewBadge(reviewCount)}</a>`;
}

const brandLink = `<a class="brand" href="/overview">${BRAND_MARK}<span class="brand-name">Fin<span>Track</span></span></a>`;

export function shellHtml(routes, currentRouteName, database) {
  const reviewCount = needsReviewCount(database);
  return `
  <div class="shell">
    <aside class="sidebar" aria-label="Main">
      ${brandLink}
      <nav class="nav">${navigationLinks(routes, currentRouteName, reviewCount)}</nav>
      <div class="sidebar-foot">
        <div class="sync-status">${syncStatusHtml(database)}</div>
        <div class="sidebar-actions">
          <button class="btn small" data-action="sync" type="button">${ICONS.sync}<span>Sync</span></button>
          <button class="btn small icon" data-action="export" type="button" aria-label="Export PDF" title="Export PDF">${ICONS.download}</button>
          ${privacyButton('btn small icon')}
          <button class="btn small icon" data-action="theme" type="button" aria-label="${themeButtonLabel()}" title="${themeButtonLabel()}">${themeButtonIcon()}</button>
        </div>
      </div>
    </aside>
    <header class="topbar">
      ${brandLink}
      <button class="btn icon ghost" data-action="sync" type="button" aria-label="Sync">${ICONS.sync}</button>
      ${privacyButton('btn icon ghost')}
      ${topBarReviewLink(currentRouteName, reviewCount)}
      <button class="btn icon ghost" data-action="theme" type="button" aria-label="${themeButtonLabel()}" title="${themeButtonLabel()}">${themeButtonIcon()}</button>
    </header>
    <main class="main" id="main"><div class="page" id="page"></div></main>
    <nav class="tabbar" aria-label="Main">${navigationLinks(routes, currentRouteName, reviewCount, { forTabBar: true })}</nav>
    <div class="sheet-wrap" id="sheet" aria-hidden="true">
      <div class="sheet-scrim" data-action="close-sheet"></div>
      <div class="sheet" role="dialog" aria-modal="true" aria-labelledby="sheet-title" tabindex="-1"><div class="grabber"></div><div id="sheet-content"></div></div>
    </div>
  </div>`;
}

/**
 * Notices above the page: demo mode, being offline, problems the sync reported, a late sync,
 * a download that looked incomplete, or a stale saved copy.
 * downloadLooksIncomplete: the last download failed its checks (data/download-check.js), so `database`
 * is the saved copy rather than tonight's data.
 */
export function bannersHtml(database, { downloadLooksIncomplete = false } = {}) {
  const banners = [];
  const isOffline = !navigator.onLine;

  if (database.source === 'demo') {
    const connectButton = isGoogleConfigured() ? '<button class="btn small primary" data-action="connect">Connect Google Drive</button>' : '';
    banners.push(`<div class="banner"><span><b>Demo data.</b> These aren't your accounts.</span><span style="display:flex;gap:8px">${connectButton}<button class="btn small" data-action="exit-demo">Exit demo</button></span></div>`);
  } else if (isOffline) {
    // The demo is made up, so being offline doesn't matter there. Anywhere else, say how old the numbers are.
    banners.push(`<div class="banner"><span><b>You're offline.</b> Showing the copy saved ${escapeHtml(formatTimeAgo(database.fetchedAt))}.</span></div>`);
  }

  if (database.source === 'drive') {
    for (const alert of database.alerts) {
      banners.push(`<div class="banner"><span><b>Heads up.</b> ${escapeHtmlMarkingAmounts(alert.message)}</span></div>`);
    }

    const hoursSinceSync = (Date.now() - new Date(database.lastSyncAt).getTime()) / (60 * 60 * 1000);
    if (hoursSinceSync > HOURS_BEFORE_SYNC_COUNTS_AS_LATE && !lateSyncNoticeIsHidden(database.lastSyncAt)) {
      banners.push(`<div class="banner"><span>The nightly sync last ran <b>${escapeHtml(formatTimeAgo(database.lastSyncAt))}</b>. Newer bank activity may be missing.</span><button class="btn small" data-action="hide-late-notice">Nothing new, hide for a day</button></div>`);
    }

    // The same words as the app. It says why the numbers are the saved copy's, so it stands in for the
    // plain "Showing your saved copy" notice below.
    if (downloadLooksIncomplete) {
      banners.push(`<div class="banner"><span>Tonight's data looks incomplete, so FinTrack is showing your saved copy from <b>${escapeHtml(formatTimeAgo(database.fetchedAt))}</b>.</span></div>`);
    }

    // Offline, the banner above already says this is a saved copy, and Refresh couldn't work anyway.
    if (!currentAccessToken() && !isOffline && !downloadLooksIncomplete) {
      banners.push(`<div class="banner"><span>Showing your saved copy from ${escapeHtml(formatTimeAgo(database.fetchedAt))}.</span><button class="btn small" data-action="sync">${ICONS.sync}Refresh</button></div>`);
    }
  }

  return banners.join('');
}
