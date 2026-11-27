// Moving between FinTrack's pages without reloading.
//
// Every page has its own address: fintrack.parjanya.me/overview, /activity?q=uber, /merchant?m=…
// They're all the same index.html (vercel.json and tools/serve.py send it for each page's address),
// and app.js reads the address to decide which page to draw.
//
// Clicking a link to one of those addresses would normally reload the whole app. Instead, app.js catches
// the click and calls goTo(), which changes the address bar the way a reload would (Back and Forward
// still work) and asks app.js to draw the new page.

/** The event goTo() sends; app.js redraws the page when it hears it. */
export const ADDRESS_CHANGED = 'fintrack:address-changed';

/**
 * Switches to the page at `address`, like "/activity?q=uber". With replace: true, the new address
 * takes the place of the current one in the history, so Back skips over it.
 */
export function goTo(address, { replace = false } = {}) {
  if (replace) history.replaceState(null, '', address);
  else history.pushState(null, '', address);
  window.dispatchEvent(new Event(ADDRESS_CHANGED));
}

/**
 * The address a link points to, when clicking it should switch page inside the app; otherwise null,
 * and the browser handles the click as usual.
 * Left alone: links to other sites, links that open a new tab or download a file, and clicks with
 * Ctrl, ⌘, Shift or Alt held or with the middle button (those open a new tab or window on purpose).
 */
/** Plain pages that sit beside the app rather than inside it: a link to one loads it normally. */
const PAGES_OUTSIDE_THE_APP = new Set(['/about', '/privacy', '/terms']);

export function inAppAddressOf(clickEvent) {
  const link = clickEvent.target.closest('a[href]');
  if (!link) return null;

  const isPlainClick = clickEvent.button === 0
    && !clickEvent.ctrlKey && !clickEvent.metaKey && !clickEvent.shiftKey && !clickEvent.altKey;
  if (!isPlainClick || link.target || link.hasAttribute('download')) return null;

  const href = link.getAttribute('href');
  if (!href.startsWith('/') || href.startsWith('//')) return null; // only the app's own pages start with one "/"
  if (PAGES_OUTSIDE_THE_APP.has(href.split(/[?#]/)[0])) return null; // About, Privacy and Terms load as pages of their own
  return href;
}

/**
 * Turns an address from the old style, where the page came after a "#" (/#/activity?q=uber), into
 * the current one (/activity?q=uber). Old bookmarks and home-screen icons still use the old style.
 * Returns null when the address isn't an old-style one.
 */
export function addressFromOldStyle(hash) {
  return hash.startsWith('#/') ? hash.slice(1) : null;
}
