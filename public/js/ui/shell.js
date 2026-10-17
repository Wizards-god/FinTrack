// The frame around every page: the sidebar (laptop), the top bar and tab bar (phone),
// the empty detail sheet, and the banners that sit above the page content.

import { escapeHtml } from '../core/dom.js';
import { formatTimeAgo } from '../core/format.js';
import { currentAccessToken, isGoogleConfigured } from '../google/auth.js';
import { BRAND_MARK, ICONS } from '../icons.js';
import { themeButtonIcon } from './theme-switch.js';

const HOURS_BEFORE_SYNC_COUNTS_AS_LATE = 36;

/** Everything waiting on you: flagged transactions, receipts that never matched, card stretches with no screenshot. */
function needsReviewCount(database) {
  const flagged = database.transactions.filter((transaction) => transaction.flag).length;
  const staleReceipts = database.pendingReceipts.filter((receipt) => receipt.isStale).length;
  const cardGaps = database.card?.gaps.length || 0;
  return flagged + staleReceipts + cardGaps;
}

function navigationLinks(routes, currentRouteName, reviewCount) {
  return Object.entries(routes).map(([name, route]) => {
    const current = name === currentRouteName ? 'aria-current="page"' : '';
    const badge = name === 'review' && reviewCount ? `<span class="badge" aria-label="${reviewCount} to review">${reviewCount}</span>` : '';
    return `<a href="#/${name}" ${current}>${route.icon}<span>${route.label}</span>${badge}</a>`;
  }).join('');
}

function syncStatusHtml(database) {
  if (database.source === 'demo') return '<b>Demo data</b><br>Not your real accounts';
  return `Synced by Claude <b>${escapeHtml(formatTimeAgo(database.lastSyncAt))}</b><br>Fetched ${escapeHtml(formatTimeAgo(database.fetchedAt))}`;
}

const brandLink = `<a class="brand" href="#/overview">${BRAND_MARK}<span class="brand-name">Fin<span>Track</span></span></a>`;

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
          <button class="btn small icon" data-action="theme" type="button" aria-label="Switch theme">${themeButtonIcon()}</button>
        </div>
      </div>
    </aside>
    <header class="topbar">
      ${brandLink}
      <button class="btn icon ghost" data-action="sync" type="button" aria-label="Sync">${ICONS.sync}</button>
      <button class="btn icon ghost" data-action="theme" type="button" aria-label="Switch theme">${themeButtonIcon()}</button>
    </header>
    <main class="main" id="main"><div class="page" id="page"></div></main>
    <nav class="tabbar" aria-label="Main">${navigationLinks(routes, currentRouteName, reviewCount)}</nav>
    <div class="sheet-wrap" id="sheet" aria-hidden="true">
      <div class="sheet-scrim" data-action="close-sheet"></div>
      <div class="sheet" role="dialog" aria-modal="true" aria-labelledby="sheet-title" tabindex="-1"><div class="grabber"></div><div id="sheet-content"></div></div>
    </div>
  </div>`;
}

/** Notices above the page: demo mode, problems the sync reported, a late sync, or a stale saved copy. */
export function bannersHtml(database) {
  const banners = [];

  if (database.source === 'demo') {
    const connectButton = isGoogleConfigured() ? '<button class="btn small primary" data-action="connect">Connect Google Drive</button>' : '';
    banners.push(`<div class="banner"><span><b>Demo data.</b> These aren't your accounts.</span><span style="display:flex;gap:8px">${connectButton}<button class="btn small" data-action="exit-demo">Exit demo</button></span></div>`);
  }

  if (database.source === 'drive') {
    for (const alert of database.alerts) {
      banners.push(`<div class="banner"><span><b>Heads up.</b> ${escapeHtml(alert.message)}</span></div>`);
    }

    const hoursSinceSync = (Date.now() - new Date(database.lastSyncAt).getTime()) / (60 * 60 * 1000);
    if (hoursSinceSync > HOURS_BEFORE_SYNC_COUNTS_AS_LATE) {
      banners.push(`<div class="banner"><span>The nightly sync last ran <b>${escapeHtml(formatTimeAgo(database.lastSyncAt))}</b>. Newer bank activity may be missing.</span></div>`);
    }

    if (!currentAccessToken()) {
      banners.push(`<div class="banner"><span>Showing your saved copy from ${escapeHtml(formatTimeAgo(database.fetchedAt))}.</span><button class="btn small" data-action="sync">${ICONS.sync}Refresh</button></div>`);
    }
  }

  return banners.join('');
}
