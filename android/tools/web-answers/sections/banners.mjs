// Answers for the notices at the top of every page (ui/shell.js bannersHtml) and for marking the
// dollar amounts in a sentence (core/dom.js). Checked by BannersAnswersTest.kt.
//
// bannersHtml reads the browser (online or not, the sign-in token, what was hidden) and the clock, and the
// module pulls in the page's own wiring, so a pretend browser is set up before importing it.

import { FROZEN_TODAY, importWebModule, save } from '../lib.mjs';
import { installPretendBrowser, removePretendBrowser, storage } from '../pretend-browser.mjs';

/** Takes the tags and escapes off a banner's html, leaving what a reader sees, and says which parts were bold or amounts. */
function readBanners(html) {
  const banners = [];
  for (const [, inner] of html.matchAll(/<div class="banner">(.*?)<\/div>(?=<div class="banner">|$)/g)) {
    const hasRefresh = inner.includes('data-action="sync"');
    const hasHideButton = inner.includes('data-action="hide-late-notice"');
    const sentence = inner.match(/^<span>(.*)<\/span>(?:<button.*)?$/)[1];
    const parts = [];
    for (const [, bold, amount, plain] of sentence.matchAll(/<b>(.*?)<\/b>|<span class="num">(.*?)<\/span>|([^<]+)/g)) {
      if (bold !== undefined) parts.push({ text: unescape(bold), isBold: true, isAmount: false });
      else if (amount !== undefined) parts.push({ text: unescape(amount), isBold: false, isAmount: true });
      else parts.push({ text: unescape(plain), isBold: false, isAmount: false });
    }
    banners.push({ parts, hasRefresh, hasHideButton });
  }
  return banners;
}

function unescape(text) {
  return text.replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, '&');
}

export default async function exportBanners() {
  installPretendBrowser();
  try {
    await exportBannerAnswers();
  } finally {
    removePretendBrowser();
  }
}

async function exportBannerAnswers() {
  const dom = await importWebModule('core/dom.js');
  const shell = await importWebModule('ui/shell.js');
  const auth = await importWebModule('google/auth.js');
  const lateNotice = await importWebModule('ui/late-sync-notice.js');
  void auth;

  // Sentences with amounts written the ways the nightly sync writes them.
  const sentences = [
    'Two $18.40 charges at Uber',
    'Rent $1,200, then $750, paid',
    'A refund of −$12.00 and +$5 and -$3',
    'No amounts here at all',
    '$5',
    'Costs $1,23 or $12,34,567.89',
    'Plan "A" & <B> costs $9',
    '',
  ];

  // The clock is frozen at noon on FROZEN_TODAY, local time. Moments are written as hours before that.
  const nowMs = new Date().getTime();
  const hoursAgo = (hours) => new Date(nowMs - hours * 3600 * 1000).toISOString();

  // hiddenPressedHoursAgo: "Nothing new, hide for a day" was pressed that long ago, for this sync
  // (hiddenForOlderSync: for an earlier one). incomplete: the last download failed its checks.
  const scenarios = [
    { name: 'quiet', alerts: [], syncHours: 5, fetchedHours: 1, online: true, signedIn: true },
    { name: 'saved copy', alerts: [], syncHours: 5, fetchedHours: 3, online: true, signedIn: false },
    { name: 'offline', alerts: [], syncHours: 5, fetchedHours: 30, online: false, signedIn: false },
    { name: 'alerts', alerts: ['Your bank needs you to sign in again.', 'Two $18.40 charges looked doubled.'], syncHours: 5, fetchedHours: 1, online: true, signedIn: true },
    { name: 'late sync', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true },
    { name: 'just under late', alerts: [], syncHours: 26.9, fetchedHours: 2, online: true, signedIn: true },
    { name: 'just over late', alerts: [], syncHours: 27.1, fetchedHours: 2, online: true, signedIn: true },
    { name: 'a day and a bit', alerts: [], syncHours: 30, fetchedHours: 2, online: true, signedIn: true },
    { name: 'everything', alerts: ['Rent of $1,200 is missing.'], syncHours: 100, fetchedHours: 60, online: false, signedIn: false },
    { name: 'late and saved', alerts: ['Heads up about $5'], syncHours: 72, fetchedHours: 20, online: true, signedIn: false },
    { name: 'late and hidden', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true, hiddenPressedHoursAgo: 2 },
    { name: 'hidden just under a day ago', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true, hiddenPressedHoursAgo: 23.9 },
    { name: 'hidden over a day ago', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true, hiddenPressedHoursAgo: 24.1 },
    { name: 'hidden for an older sync', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true, hiddenPressedHoursAgo: 2, hiddenForOlderSync: true },
    { name: 'hidden and saved', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: false, hiddenPressedHoursAgo: 1 },
    { name: 'incomplete download', alerts: [], syncHours: 5, fetchedHours: 3, online: true, signedIn: false, incomplete: true },
    { name: 'incomplete and late', alerts: [], syncHours: 40, fetchedHours: 20, online: true, signedIn: false, incomplete: true },
    { name: 'incomplete and offline', alerts: ['An alert'], syncHours: 5, fetchedHours: 90, online: false, signedIn: false, incomplete: true },
    { name: 'demo', alerts: ['An alert'], syncHours: 100, fetchedHours: 100, online: false, signedIn: false, source: 'demo' },
  ];

  const banners = scenarios.map((scenario) => {
    navigator.onLine = scenario.online;
    if (scenario.signedIn) storage.set('ft.token', JSON.stringify({ token: 'x', expiresAt: nowMs + 3600 * 1000, scope: '' }));
    else storage.delete('ft.token');

    const database = {
      source: scenario.source ?? 'drive',
      alerts: scenario.alerts.map((message) => ({ message })),
      lastSyncAt: hoursAgo(scenario.syncHours),
      fetchedAt: hoursAgo(scenario.fetchedHours),
    };

    // "Nothing new, hide for a day", pressed earlier (the real module remembers it in localStorage).
    storage.delete('ft.lateNoticeHidden');
    if (scenario.hiddenPressedHoursAgo !== undefined) {
      const hiddenForSync = scenario.hiddenForOlderSync ? hoursAgo(scenario.syncHours + 30) : database.lastSyncAt;
      lateNotice.hideLateSyncNotice(hiddenForSync, nowMs - scenario.hiddenPressedHoursAgo * 3600 * 1000);
    }

    return {
      name: scenario.name,
      alerts: scenario.alerts,
      syncHoursAgo: scenario.syncHours,
      fetchedHoursAgo: scenario.fetchedHours,
      isOnline: scenario.online,
      hasSyncedThisSession: scenario.signedIn,
      isDemo: database.source === 'demo',
      hiddenPressedHoursAgo: scenario.hiddenPressedHoursAgo ?? null,
      hiddenForOlderSync: Boolean(scenario.hiddenForOlderSync),
      downloadLooksIncomplete: Boolean(scenario.incomplete),
      banners: readBanners(shell.bannersHtml(database, { downloadLooksIncomplete: Boolean(scenario.incomplete) })),
    };
  });

  save('banners.json', {
    frozenNow: new Date(nowMs).toISOString(),
    frozenToday: FROZEN_TODAY,
    amountSentences: sentences.map((sentence) => ({ sentence, marked: dom.escapeHtmlMarkingAmounts(sentence) })),
    scenarios: banners,
  });
}
