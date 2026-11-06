// FinTrack's service worker. It lets the installed app open without a connection, and it opens the
// right page when you tap one of FinTrack's notifications. js/core/service-worker.js registers it.
//
// How the offline part works:
//   - It only handles GET requests for FinTrack's own files. Everything from other sites (Google
//     sign-in, the Drive API, Google Fonts) goes straight to the network, as if this file didn't exist.
//   - Network first: every request still goes to the network, so you always get the newest version
//     of the app. Each good answer is also saved in a cache, and when the network fails (offline)
//     or is too slow to answer (a dead spot on the bus, where the phone shows signal but nothing
//     moves), the saved copy is used instead. See NETWORK_PATIENCE_MS.
//   - Opening the app offline gets the saved index.html. The app then shows the copy of your database
//     it keeps in IndexedDB (js/data/offline-store.js). Your Drive data never lands in this cache:
//     it comes from Google Drive, which this worker leaves alone.
//
// vercel.json serves this file with "Cache-Control: no-cache", so the browser checks for a new
// version of it every time the app opens.
//
// This is a plain script, not a module, and it runs apart from the page, so it can't use anything
// from js/. Everything it needs is in this one file.

// The cache's name carries a version number. Bump it when a change here means old saved copies
// shouldn't be used any more: when the new version takes over, the old cache is deleted.
const CACHE_PREFIX = 'fintrack-';
// v2: pages moved from "/#/activity" to "/activity", so v1's copies of the app's files are out of date.
const CACHE_NAME = `${CACHE_PREFIX}v2`;

// The minimum needed to open the app offline, saved as soon as this worker is installed. Everything
// else (the other scripts, the demo data, the other icons) is saved the first time the app loads it.
// Paths are relative to this file, which sits at the top of the site.
const APP_SHELL = [
  './',
  'index.html',
  'css/app.css',
  'js/app.js',
  'manifest.webmanifest',
  'icons/icon.svg',
  'icons/icon-192.png',
];

// Every address inside the app (/, /overview, /activity?q=uber, /index.html…) is the same single page.
// So a page load with no network, and no saved copy of that exact address, falls back to this one.
const OFFLINE_PAGE = 'index.html';

// A phone with a bar of signal but no working connection never fails a request, it just waits. So the
// network only gets this long to answer before the saved copy is used instead.
const NETWORK_PATIENCE_MS = 4000;

// Opening the app takes a few rounds of requests (the page, app.js, then the files each one imports).
// Once the network has run out of patience, saved copies are used straight away for this long, so the
// later rounds don't each wait out their own 4 seconds, and one page load gets one consistent set of
// files rather than a mix of old and new.
const TRUST_SAVED_COPIES_FOR_MS = 30 * 1000;
let networkLastGaveUpAt = -Infinity;

const TOO_SLOW = Symbol('the network was too slow');

/* -------------------------------------------------------------------------- */
/* Installing and taking over                                                 */
/* -------------------------------------------------------------------------- */

self.addEventListener('install', (event) => {
  // Take over straight away instead of waiting until every open FinTrack tab is closed. That's safe
  // here: while the network answers in time this worker never answers with an old file, so switching
  // from an older worker can't mix old and new files in one page.
  self.skipWaiting();
  event.waitUntil(saveAppShell());
});

/**
 * Downloads the app shell into the cache. A file that fails to download is skipped rather than
 * failing the whole install; it gets saved later, the first time the app uses it.
 */
async function saveAppShell() {
  const cache = await caches.open(CACHE_NAME);
  for (const path of APP_SHELL) {
    try {
      const response = await fetch(path);
      if (isWorthSaving(response)) await cache.put(path, response);
    } catch {
      // Offline, or the file is missing. Nothing to save this time.
    }
  }
}

self.addEventListener('activate', (event) => {
  event.waitUntil(finishTakingOver());
});

/** Deletes the caches older versions of this worker left behind, then starts looking after the pages already open. */
async function finishTakingOver() {
  const cacheNames = await caches.keys();
  for (const name of cacheNames) {
    const isOlderFinTrackCache = name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME;
    if (isOlderFinTrackCache) await caches.delete(name);
  }

  // Without this, the tab that installed the worker would only start using it after a reload.
  await self.clients.claim();
}

/* -------------------------------------------------------------------------- */
/* Answering requests                                                         */
/* -------------------------------------------------------------------------- */

self.addEventListener('fetch', (event) => {
  // Not answering means the browser fetches it itself, exactly as if there were no worker.
  if (!isForOurOwnFile(event.request)) return;
  event.respondWith(networkFirst(event));
});

/** Only plain downloads (GET) from FinTrack's own site. Sign-in, Drive and fonts live on other sites. */
function isForOurOwnFile(request) {
  return request.method === 'GET' && new URL(request.url).origin === self.location.origin;
}

/**
 * Asks the network, and saves a copy of a good answer for later. If the network fails, or hasn't
 * answered within NETWORK_PATIENCE_MS, answers with the saved copy instead.
 */
async function networkFirst(event) {
  const request = event.request;

  // The network gave up a moment ago (see TRUST_SAVED_COPIES_FOR_MS): don't make this file wait for it again.
  if (Date.now() - networkLastGaveUpAt < TRUST_SAVED_COPIES_FOR_MS) {
    const recentCopy = await findSavedCopy(request);
    if (recentCopy) return recentCopy;
  }

  // Save the network's answer whenever it arrives, even when the page has been given the saved copy
  // by then. waitUntil keeps the worker alive until it's stored.
  const fromNetwork = fetch(request);
  event.waitUntil(saveWhenItArrives(request, fromNetwork));
  const patience = new Promise((resolve) => setTimeout(() => resolve(TOO_SLOW), NETWORK_PATIENCE_MS));

  try {
    const answer = await Promise.race([fromNetwork, patience]);
    if (answer !== TOO_SLOW) return answer;

    // Too slow: use the saved copy if there is one.
    const savedCopy = await findSavedCopy(request);
    if (!savedCopy) return fromNetwork; // nothing saved yet (a first visit), so the network is all there is
    networkLastGaveUpAt = Date.now();
    return savedCopy;
  } catch {
    // No network (or the server is down). Fall back to what was saved last time.
    const savedCopy = await findSavedCopy(request);
    // Nothing saved either: fail the same way the page would have without this worker.
    return savedCopy || Response.error();
  }
}

/**
 * Saves a copy of the network's answer once it arrives. Never throws.
 * A response can only be read once, so the cache gets a clone and the page the original. This runs
 * before the page is handed the original (it started waiting first), so the clone is always taken in time.
 */
async function saveWhenItArrives(request, fromNetwork) {
  try {
    const response = await fromNetwork;
    if (isWorthSaving(response)) await saveCopy(request, response.clone());
  } catch {
    // Offline: nothing to save.
  }
}

/**
 * Only complete, successful answers from our own site are worth keeping: status 200 and type
 * "basic" (same site, readable). Not error pages, not partial downloads (206), and not answers
 * that arrived through a redirect: browsers refuse to use those for a page load, and a redirect
 * can mean a login page (Vercel's optional deployment protection) rather than the real file.
 */
function isWorthSaving(response) {
  return response.status === 200 && response.type === 'basic' && !response.redirected;
}

async function saveCopy(request, response) {
  try {
    const cache = await caches.open(CACHE_NAME);
    await cache.put(request, response);
  } catch {
    // The device is out of storage, or the browser blocks caching. The page already has its answer.
  }
}

/** The saved copy for this request; for a page load, the saved index.html as a last resort. Undefined if there's none. */
async function findSavedCopy(request) {
  const cache = await caches.open(CACHE_NAME);

  const exactCopy = await cache.match(request);
  if (exactCopy) return exactCopy;

  if (request.mode === 'navigate') return cache.match(OFFLINE_PAGE);
  return undefined;
}

// The page sends { type: 'save-for-offline', addresses } once it has loaded (js/core/service-worker.js):
// every FinTrack file it used. Saving them all here means the app can open offline even when most of its
// scripts were loaded before this worker took over (a first visit, or just after a new version arrived).
self.addEventListener('message', (event) => {
  if (event.data?.type !== 'save-for-offline' || !Array.isArray(event.data.addresses)) return;
  event.waitUntil(saveFiles(event.data.addresses));
});

/** Downloads each of FinTrack's own files in the list and saves a copy. Other sites' files are skipped. */
async function saveFiles(addresses) {
  const cache = await caches.open(CACHE_NAME);
  for (const address of addresses) {
    if (new URL(address).origin !== self.location.origin) continue;
    try {
      const response = await fetch(address);
      if (isWorthSaving(response)) await cache.put(address, response);
    } catch {
      // Offline, or the file has gone. It gets saved the next time the app loads it.
    }
  }
}

/* -------------------------------------------------------------------------- */
/* Notifications                                                              */
/* -------------------------------------------------------------------------- */

// ui/notifications.js shows notifications through this worker, with the page to open in their
// data, like { url: '/insights' }. Tapping one lands here.
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(showFinTrackAt(event.notification.data?.url));
});

/**
 * Brings FinTrack to the front on the page a notification points to: in the FinTrack window used
 * most recently if one is open, otherwise in a new one.
 */
async function showFinTrackAt(pageAddress) {
  const appAddress = self.registration.scope; // where the app lives, e.g. "https://fintrack.parjanya.me/"
  let target = new URL(pageAddress || './', appAddress).href;
  if (!target.startsWith(appAddress)) target = appAddress; // only ever open FinTrack's own pages

  // The FinTrack windows this worker looks after, the most recently focused first.
  const openWindows = await self.clients.matchAll({ type: 'window' });
  if (openWindows.length === 0) {
    await self.clients.openWindow(target);
    return;
  }

  const finTrackWindow = openWindows[0];
  try {
    await finTrackWindow.focus();
    // This loads the app again at that page. It starts from the copy of your data on this device, so it's quick.
    await finTrackWindow.navigate(target);
  } catch {
    // Some browsers refuse to steer a window from here. FinTrack is in front at least, on the page it was showing.
  }
}
