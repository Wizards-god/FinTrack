// Starts FinTrack's service worker (sw.js, at the top of the site). It keeps copies of the app's
// files so the home-screen app opens without a connection, and it handles taps on notifications.

// A worker only looks after pages in its own folder and below, so it has to sit at the top of the
// site, next to index.html, where it looks after every page (/overview, /activity…).
const WORKER_SCRIPT = '/sw.js';

/**
 * Registers the service worker once the page has finished loading. Does nothing where service
 * workers aren't available, and never throws: without one the app works exactly the same, it just
 * can't open offline.
 */
export function registerServiceWorker() {
  if (!canUseServiceWorkers()) return;

  // When a worker was already in charge as this page loaded, every file came through it and was saved
  // as it arrived, so there's nothing more to do. Only a page that loaded without one (a first visit)
  // needs to hand over its list of files.
  const loadedThroughAWorker = Boolean(navigator.serviceWorker.controller);

  // A new version of the worker taking over mid-visit starts with a fresh, nearly empty cache (the old
  // one is deleted), so it gets the list too. On a first visit this event also fires when the very first
  // worker takes charge; registerNow covers that case, so it's skipped here.
  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (loadedThroughAWorker) saveTheseFilesForOffline();
  });

  // Wait until the page has loaded, so saving files for offline use never slows down the first visit.
  const registerWhenReady = () => registerNow({ saveFiles: !loadedThroughAWorker });
  if (document.readyState === 'complete') registerWhenReady();
  else window.addEventListener('load', registerWhenReady, { once: true });
}

/**
 * Browsers only allow service workers on secure pages: https://, or http://localhost while testing.
 * Some also switch them off in private windows, and just reading navigator.serviceWorker can throw
 * when the browser blocks site storage (Firefox does this).
 */
function canUseServiceWorkers() {
  try {
    return window.isSecureContext && Boolean(navigator.serviceWorker);
  } catch {
    return false;
  }
}

async function registerNow({ saveFiles }) {
  try {
    await navigator.serviceWorker.register(WORKER_SCRIPT);
    if (saveFiles) await saveTheseFilesForOffline();
  } catch (error) {
    // Blocked by the browser's settings, or sw.js couldn't be downloaded (say, offline on the very
    // first visit). The app carries on without it, and tries again the next time it starts.
    console.warn('Offline support is not available:', error);
  }
}

/**
 * Hands the worker the list of every FinTrack file this page has loaded, so it saves them all now.
 * Without this, on a first visit or right after a new version of the worker replaced the old one (and
 * its saved files), most of the app's scripts would have been loaded without being saved, and going
 * offline then would leave the app stuck on its spinner. registerServiceWorker decides when it's needed.
 */
async function saveTheseFilesForOffline() {
  const registration = await navigator.serviceWorker.ready;
  const ownFiles = performance.getEntriesByType('resource')
    .map((entry) => entry.name)
    .filter((address) => new URL(address).origin === location.origin);
  registration.active?.postMessage({ type: 'save-for-offline', addresses: [location.href, ...ownFiles] });
}
