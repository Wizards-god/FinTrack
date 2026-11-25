// Answers for the notices at the top of every page (ui/shell.js bannersHtml) and for marking the
// dollar amounts in a sentence (core/dom.js). Checked by BannersAnswersTest.kt.
//
// bannersHtml reads the browser (online or not, the sign-in token) and the clock, and the module
// pulls in the page's own wiring, so a pretend browser is set up here before importing it.

import { FROZEN_TODAY, importWebModule, save } from '../lib.mjs';

// A pretend browser: just enough for the website's modules to load and for the banners to ask
// "am I online?" and "am I signed in?".
const storage = new Map();
const fakeRoot = { dataset: {}, classList: { add() {}, remove() {}, toggle() {} }, style: {} };
globalThis.document = { documentElement: fakeRoot, querySelector: () => null, querySelectorAll: () => [], addEventListener() {}, createElement: () => ({ style: {}, classList: { add() {} } }) };
globalThis.window = globalThis;
globalThis.localStorage = {
  getItem: (key) => (storage.has(key) ? storage.get(key) : null),
  setItem: (key, value) => storage.set(key, String(value)),
  removeItem: (key) => storage.delete(key),
};
globalThis.sessionStorage = globalThis.localStorage;
globalThis.matchMedia = () => ({ matches: false, addEventListener() {}, addListener() {} });
Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true, writable: true });

/** Takes the tags and escapes off a banner's html, leaving what a reader sees, and says which parts were bold or amounts. */
function readBanners(html) {
  const banners = [];
  for (const [, inner] of html.matchAll(/<div class="banner">(.*?)<\/div>(?=<div class="banner">|$)/g)) {
    const hasRefresh = inner.includes('data-action="sync"');
    const sentence = inner.match(/^<span>(.*)<\/span>(?:<button.*)?$/)[1];
    const parts = [];
    for (const [, bold, amount, plain] of sentence.matchAll(/<b>(.*?)<\/b>|<span class="num">(.*?)<\/span>|([^<]+)/g)) {
      if (bold !== undefined) parts.push({ text: unescape(bold), isBold: true, isAmount: false });
      else if (amount !== undefined) parts.push({ text: unescape(amount), isBold: false, isAmount: true });
      else parts.push({ text: unescape(plain), isBold: false, isAmount: false });
    }
    banners.push({ parts, hasRefresh });
  }
  return banners;
}

function unescape(text) {
  return text.replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, '&');
}

/** Takes the pretend browser away again, so the sections that run after this one see the same plain Node they always did. */
function removePretendBrowser() {
  for (const name of ['document', 'window', 'localStorage', 'sessionStorage', 'matchMedia', 'navigator']) delete globalThis[name];
}

export default async function exportBanners() {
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

  const scenarios = [
    { name: 'quiet', alerts: [], syncHours: 5, fetchedHours: 1, online: true, signedIn: true },
    { name: 'saved copy', alerts: [], syncHours: 5, fetchedHours: 3, online: true, signedIn: false },
    { name: 'offline', alerts: [], syncHours: 5, fetchedHours: 30, online: false, signedIn: false },
    { name: 'alerts', alerts: ['Your bank needs you to sign in again.', 'Two $18.40 charges looked doubled.'], syncHours: 5, fetchedHours: 1, online: true, signedIn: true },
    { name: 'late sync', alerts: [], syncHours: 40, fetchedHours: 2, online: true, signedIn: true },
    { name: 'just under late', alerts: [], syncHours: 35.9, fetchedHours: 2, online: true, signedIn: true },
    { name: 'everything', alerts: ['Rent of $1,200 is missing.'], syncHours: 100, fetchedHours: 60, online: false, signedIn: false },
    { name: 'late and saved', alerts: ['Heads up about $5'], syncHours: 72, fetchedHours: 20, online: true, signedIn: false },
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
    return {
      name: scenario.name,
      alerts: scenario.alerts,
      syncHoursAgo: scenario.syncHours,
      fetchedHoursAgo: scenario.fetchedHours,
      isOnline: scenario.online,
      hasSyncedThisSession: scenario.signedIn,
      isDemo: database.source === 'demo',
      banners: readBanners(shell.bannersHtml(database)),
    };
  });

  save('banners.json', {
    frozenNow: new Date(nowMs).toISOString(),
    frozenToday: FROZEN_TODAY,
    amountSentences: sentences.map((sentence) => ({ sentence, marked: dom.escapeHtmlMarkingAmounts(sentence) })),
    scenarios: banners,
  });
}
