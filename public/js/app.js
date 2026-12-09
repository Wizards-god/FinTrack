// FinTrack starts here. This file loads your data, decides which page to show, draws it,
// and wires up every button. The pages themselves live in views/, the money logic in finance/.

import { copyToClipboard, escapeHtml, findElement, findElements, showToast } from './core/dom.js';
import { ADDRESS_CHANGED, addressFromOldStyle, goTo, inAppAddressOf } from './core/navigation.js';
import { registerServiceWorker } from './core/service-worker.js';
import { localStore, sessionStore, STORAGE_KEYS } from './core/storage.js';
import {
  forgetDemoMode, forgetSavedDatabase, IncompleteDownload, lastDataSource, loadDemo, loadFromDrive, loadFromLocalFolder, loadSavedDatabase,
  updateSavedCopy,
} from './data/database.js';
import { editActions, pendingChangesFor, sendUnsentChanges, useChangesFor, withPendingChanges } from './data/changes.js';
import { failedEditActions, forgetSentItems, rememberWhatWasSent } from './data/failed-edits.js';
import { forgetDemoNotes, forgetDriveNotes, noteActions, sendUnsentNotes } from './data/notes.js';
import { screenshotActions } from './data/screenshots.js';
import { buildDatabase } from './data/records.js';
import { currentSettings, sendUnsentSettings, settingsActions, useSettingsFor } from './data/settings.js';
import {
  currentAccessToken, finishRedirectSignIn, preloadGoogleSignIn, signIn, SignInNeeded, signOut,
} from './google/auth.js';
import { rememberWhoIsSignedIn } from './google/drive.js';
import { ICONS } from './icons.js';
import { budgetActions } from './ui/budgets.js';
import { comparisonActions } from './ui/comparisons.js';
import { dismissInsight, restoreInsight } from './ui/dismissals.js';
import { openExportSheet } from './ui/export-sheet.js';
import { hideLateSyncNotice } from './ui/late-sync-notice.js';
import {
  disableNotifications, enableNotifications, notificationsEnabled, notificationsSupported, notifyAboutNewInsights,
  toggleNotificationDetails,
} from './ui/notifications.js';
import { defaultPeriod, periodAfterPressing, periodPickerHtml, savedPeriod, savePeriod } from './ui/period-picker.js';
import { removeAmountTooltips, togglePrivacy } from './ui/privacy.js';
import { bannersHtml, shellHtml } from './ui/shell.js';
import { applyTheme, goToNextTheme, matchBrowserBarToTheme, themeFollowsDevice } from './ui/theme-switch.js';
import { closeTransactionSheet, isSheetOpen, openTransactionSheet } from './ui/transaction-sheet.js';
import { siteFooterHtml } from './ui/site-footer.js';
import { verseActions, verseFooterHtml } from './ui/verse.js';
import { welcomeHtml } from './ui/welcome.js';
import { accountsPage } from './views/accounts.js';
import { activityPage } from './views/activity.js';
import { askPage } from './views/ask.js';
import { comparePage } from './views/compare.js';
import { flowPage } from './views/flow.js';
import { insightsPage } from './views/insights.js';
import { merchantPage } from './views/merchant.js';
import { overviewPage } from './views/overview.js';
import { reviewPage } from './views/review.js';
import { spendablePage } from './views/spendable.js';
import { streaksPage } from './views/streaks.js';
import { subscriptionActions, subscriptionsPage } from './views/subscriptions.js';
import { yearActions, yearPage } from './views/year.js';

/**
 * The pages, in navigation order. Pages with a period picker can be switched between months.
 * Hidden pages aren't in the navigation: you reach them from a link (a merchant's name, "Compare
 * months"), and while one is open the navigation highlights its parent instead.
 * Review sits in the laptop sidebar like any page, but on a phone it's the flag button in the top
 * bar (inTabBar: false), so the tab bar keeps six tabs. Ask is in the sidebar too; on a phone you reach it
 * from the box on Overview.
 * Each page's address is its name (/insights). Adding a page? Add its name to "rewrites" in vercel.json
 * too, so that address serves the app (tools/serve.py reads the same list).
 */
const ROUTES = {
  overview: { label: 'Overview', icon: ICONS.overview, page: overviewPage, hasPeriodPicker: true },
  spendable: { label: 'Spendable', icon: ICONS.spendable, page: spendablePage },
  activity: { label: 'Activity', icon: ICONS.activity, page: activityPage, hasPeriodPicker: true },
  insights: { label: 'Insights', icon: ICONS.insights, page: insightsPage },
  flow: { label: 'Flow', icon: ICONS.flow, page: flowPage, hasPeriodPicker: true },
  accounts: { label: 'Accounts', icon: ICONS.accounts, page: accountsPage },
  ask: { label: 'Ask', icon: ICONS.ask, page: askPage, inTabBar: false }, // /ask?q=how%20much%20on%20coffee%20this%20year
  review: { label: 'Review', icon: ICONS.review, page: reviewPage, inTabBar: false },
  merchant: { label: 'Merchant', page: merchantPage, hidden: true, parent: 'insights' }, // /merchant?m=campus%20burrito
  compare: { label: 'Compare', page: comparePage, hidden: true, parent: 'insights' }, // /compare?a=2026-09&b=2026-10-01..2026-10-15
  year: { label: 'Year in review', page: yearPage, hidden: true, parent: 'insights' }, // /year?y=2026
  streaks: { label: 'No-spend streaks', page: streaksPage, hidden: true, parent: 'insights' }, // /streaks?cat=Dining%20Out
  subscriptions: { label: 'Subscription watch', page: subscriptionsPage, hidden: true, parent: 'insights' },
};

const REFRESH_AFTER_AWAY_MS = 10 * 60 * 1000; // coming back to the app after 10 minutes fetches fresh data
// Long enough for the 180 ms fade (app.css) to finish: skipping it after that changes nothing you can see.
const MOST_TO_WAIT_FOR_A_FADE_MS = 400;
// The nightly sync runs once a day, so data written in the last 26 hours (a day, plus slack for a late
// run) includes last night's. Used to decide whether the saved copy is fresh enough to notify from.
const LAST_NIGHT_WITHIN_MS = 26 * 60 * 60 * 1000;

/** True when the database was written by the nightly sync within the last day or so (see LAST_NIGHT_WITHIN_MS). */
function holdsLastNightsData(database) {
  const writtenAt = new Date(database.lastSyncAt).getTime();
  return Number.isFinite(writtenAt) && Date.now() - writtenAt < LAST_NIGHT_WITHIN_MS;
}

const state = {
  raw: null, // the database as loaded (from Drive, the saved copy or the demo), before your pending changes are added
  database: null, // everything loaded, in readable form (data/records.js), with your pending changes applied
  period: null, // which month you're looking at (ui/period-picker.js)
  isSyncing: false,
  // True after a download that failed its checks (data/download-check.js): the saved copy is what's on screen,
  // and a notice says so. The next good download clears it.
  downloadLooksIncomplete: false,
  shellIsDrawn: false, // false forces a full redraw of the frame on the next render
  drawnRouteName: null, // the page drawn last time
  // True from a link, Back or Forward until the next draw. A link can stay on the same page with a new address
  // (/streaks to /streaks?cat=Dining%20Out), and that still counts as arriving somewhere new.
  movedToNewAddress: false,
};

const appRoot = findElement('#app');

/**
 * Makes `raw` the data on screen. The changes you've made in the app that the nightly sync hasn't
 * applied yet (data/changes.js) are laid on top, so a new category shows straight away, and your
 * settings (budgets, items marked as fine, saved searches: data/settings.js) are loaded with it.
 */
function showDatabase(raw) {
  state.raw = raw;
  useSettingsFor(raw);
  useChangesFor(raw);
  rememberWhatWasSent(raw); // so a refusal from the nightly sync can say what it was (data/failed-edits.js)
  // The housing switch decides how Housing is counted, so it goes in with the data (see buildDatabase).
  state.database = buildDatabase(withPendingChanges(raw, pendingChangesFor(raw)), { housingIsRegular: currentSettings().housingIsRegular });
}

/** Rebuilds the page after you changed something (a category, a budget…), keeping the same raw data. */
function rebuildAndRender() {
  if (!state.raw) return;
  showDatabase(state.raw);
  render();
}

/**
 * Sends the changes and settings saved on this device but not in Drive yet: after a sync, or right after
 * you allow FinTrack to save. Neither ever throws. Redraws only if something was sent.
 */
async function sendWhatsWaiting() {
  if (!state.raw || state.raw.source !== 'drive') return;
  const changesSent = await sendUnsentChanges(state.raw);
  const settingsSent = await sendUnsentSettings(state.raw);
  const notesChanged = await sendUnsentNotes(state.raw);
  if (changesSent || settingsSent || notesChanged) rebuildAndRender();
}

/**
 * What the feature modules (data/changes.js, data/settings.js, ui/budgets.js, views/year.js and others) get to work
 * with, so they don't need to reach into this file.
 */
const app = {
  get database() { return state.database; },
  get raw() { return state.raw; },
  render: () => render(),
  rebuild: () => rebuildAndRender(),
  showToast: (message) => showToast(message),
  syncWithDrive: (options) => syncWithDrive(options),
  sendWhatsWaiting: () => sendWhatsWaiting(),
};

/* -------------------------------------------------------------------------- */
/* Drawing                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * The page named in the address bar (/activity?q=uber), or Overview for anything unknown.
 * Hidden pages count too: they're only missing from the navigation, not from ROUTES.
 */
function readAddressBar() {
  const path = location.pathname.replace(/^\//, ''); // "/activity" → "activity"
  // hasOwn rather than ROUTES[path], so "/constructor" and friends aren't mistaken for pages.
  const routeName = Object.hasOwn(ROUTES, path) ? path : 'overview';
  return { routeName, params: new URLSearchParams(location.search) };
}

/**
 * Tidies the address bar at start-up, without adding a history entry:
 *   - an old-style address from a bookmark or an older home-screen icon (/#/activity) becomes /activity;
 *   - the bare site (/, or /index.html) gets the page it shows, /overview, like every other page.
 * Anything after the "?" is kept, so "/?demo" becomes "/overview?demo".
 */
function tidyAddressBar() {
  const oldStyleAddress = addressFromOldStyle(location.hash);
  if (oldStyleAddress) {
    history.replaceState(null, '', oldStyleAddress);
    return;
  }
  if (location.pathname === '/' || location.pathname === '/index.html') {
    history.replaceState(null, '', `/overview${location.search}`);
  }
}

function showWelcome(problem) {
  appRoot.className = '';
  appRoot.innerHTML = welcomeHtml(problem);
}

/**
 * The button that has keyboard focus, as a selector that finds the same button again after a redraw
 * (which replaces every element), or null when focus isn't on one of the app's buttons.
 */
function focusedButtonSelector() {
  const focused = document.activeElement;
  if (!focused || focused === document.body) return null;

  let region = '#page';
  if (focused.closest('.sidebar')) region = '.sidebar';
  else if (focused.closest('.topbar')) region = '.topbar';

  // The kinds of button a redraw replaces: the app's action buttons, the period picker's buttons
  // ("‹", "October 2026", "›", "All") and the app's own dropdowns (Compare's periods).
  if (focused.dataset.action) return `${region} [data-action="${focused.dataset.action}"]`;
  if (focused.dataset.period) return `${region} [data-period="${focused.dataset.period}"]`;
  const dropdown = focused.closest('.select-menu[id]');
  if (dropdown) return `#${dropdown.id} .select-menu-button`;
  return null;
}

/** Where the focused button is among the buttons like it (0 = the first), so a redraw can go back to the same place. */
function positionAmong(selector) {
  return selector ? findElements(selector).indexOf(document.activeElement) : -1;
}

/**
 * After a redraw, puts keyboard focus back where it was: on the same button, or when that one's gone
 * (an unusual item you marked as fine) on the one that took its place, which is the next one like it.
 * When there are none left, focus goes to the page title.
 */
function restoreFocus(selector, position) {
  if (!selector || document.activeElement !== document.body) return;
  const matches = findElements(selector);
  const samePlace = matches[Math.min(Math.max(position, 0), matches.length - 1)];
  const focusTarget = samePlace || findElement('.page-title');
  focusTarget?.focus({ preventScroll: true });
}

/**
 * Runs `draw` (which redraws the page) so the old page fades into the new one, with the browser's View
 * Transitions: it takes a picture of the screen, lets `draw` run, then fades from the picture to the real
 * thing (the timing is in the "motion" section of app.css). The sidebar and tab bar look the same in both,
 * so they stay perfectly still. The page simply changes at once in a browser without it, or with "reduce motion" on.
 */
function drawWithCrossFade(draw) {
  const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (!document.startViewTransition || reduceMotion) {
    draw();
    return;
  }
  // `draw` always runs. Only the fade can be skipped (a hidden tab, or a newer page change), and that's no problem.
  const crossFade = document.startViewTransition(draw);
  crossFade.ready.catch(() => {});

  // The browser waits for its next painted frame before calling `draw`. A window that isn't painting never
  // gets one, so the new page would not appear. Skipping the fade makes it call `draw` right away.
  setTimeout(() => crossFade.skipTransition(), MOST_TO_WAIT_FOR_A_FADE_MS);
}

/** Draws the current page from the current data. Called after anything changes. */
function render() {
  if (!state.database) return showWelcome();

  const focusSelector = focusedButtonSelector();
  const focusPosition = positionAmong(focusSelector);
  const { routeName, params } = readAddressBar();
  const route = ROUTES[routeName];
  const context = { database: state.database, period: state.period, params, setPeriod };

  let page;
  try {
    page = route.page(context);
  } catch (error) {
    console.error(error);
    page = { title: route.label, html: `<div class="card"><div class="empty"><b>Something went wrong drawing this page</b>${escapeHtml(error.message)}</div></div>` };
  }

  const routeChanged = state.drawnRouteName !== routeName;
  const arrivedSomewhereNew = routeChanged || state.movedToNewAddress;
  state.movedToNewAddress = false;
  if (!findElement('.shell') || !state.shellIsDrawn) {
    appRoot.className = '';
    appRoot.innerHTML = shellHtml(ROUTES, routeName, state.database);
    state.shellIsDrawn = true;
  } else {
    // The frame stays, so nothing around the page flickers and an open detail sheet stays open.
    // Only the navigation and the sync status are refreshed.
    const freshShell = document.createElement('div');
    freshShell.innerHTML = shellHtml(ROUTES, routeName, state.database);
    for (const part of ['.sidebar', '.tabbar', '.topbar']) findElement(part).replaceWith(findElement(part, freshShell));
  }

  const pageElement = findElement('#page');
  const subtitle = page.subtitle ? `<p class="page-sub">${page.subtitle}</p>` : '';
  const periodPicker = route.hasPeriodPicker ? periodPickerHtml(state.period, state.database) : '';
  const header = `<div class="page-head"><div><h1 class="page-title" tabindex="-1">${escapeHtml(page.title)}</h1>${subtitle}</div>${periodPicker}</div>`;
  // The notices sit in their own box, so they can be redrawn without touching the page below (refreshBanners).
  // Arriving somewhere gets a new verse at the foot. A redraw of the same page (a sync, a new month) keeps the one you were reading.
  const verse = verseFooterHtml({ pickNew: arrivedSomewhereNew });
  pageElement.innerHTML = `<div id="banners">${bannersHtml(state.database, { downloadLooksIncomplete: state.downloadLooksIncomplete })}</div>` + header + page.html + verse + siteFooterHtml();
  // Bars draw themselves in when you arrive on a page, not every time the same page redraws (see "motion" in app.css).
  pageElement.classList.toggle('just-arrived', arrivedSomewhereNew);
  page.mount?.(pageElement); // charts and filters need the page in the document before they can attach
  removeAmountTooltips(pageElement); // only while "Hide amounts" is on: CSS can blur amounts, not hover tooltips

  if (arrivedSomewhereNew) window.scrollTo(0, 0);
  state.drawnRouteName = routeName;
  document.title = `${page.title} · FinTrack`;
  showSyncSpinner(state.isSyncing);
  if (!routeChanged) restoreFocus(focusSelector, focusPosition); // a new page starts at its top, as before
}

/**
 * Redraws only the notices above the page ("You're offline", "Showing your saved copy"…). A full
 * render() would replace the whole page, which closes the phone's keyboard and loses your place in
 * a search you're typing; going offline and back online can happen many times on a bus ride.
 */
function refreshBanners() {
  const banners = findElement('#banners');
  if (banners && state.database) banners.innerHTML = bannersHtml(state.database, { downloadLooksIncomplete: state.downloadLooksIncomplete });
}

function setPeriod(period) {
  state.period = period;
  savePeriod(period);
  drawWithCrossFade(render);
}

/** Picks the period for freshly loaded data: the one you had in this tab, else the default. */
function startingPeriod(database) {
  return savedPeriod() || defaultPeriod(database);
}

function showSyncSpinner(isSpinning) {
  findElements('[data-action="sync"]').forEach((button) => button.classList.toggle('spinning', isSpinning));
}

/* -------------------------------------------------------------------------- */
/* Data                                                                       */
/* -------------------------------------------------------------------------- */

/**
 * Fetches the latest database from Drive. A quiet sync (at start-up, coming back to the app, or
 * getting the connection back) never opens a sign-in window; an interactive one (you pressed Sync)
 * asks you to sign in if needed. After every successful sync, notifications go out for anything new.
 */
async function syncWithDrive({ interactive = false } = {}) {
  if (state.isSyncing) return;

  // Offline, a sync can only fail. A quiet one just waits for the connection to come back (see the
  // 'online' listener under Events); pressing Sync says why nothing happened.
  if (!navigator.onLine) {
    if (interactive) showToast('You’re offline. Sync again once you’re connected.');
    return;
  }

  if (!currentAccessToken()) {
    if (!interactive) return;
    try {
      await signIn();
    } catch (error) {
      showToast(error.message);
      return;
    }
  }

  state.isSyncing = true;
  showSyncSpinner(true);
  try {
    const downloadStartedAt = new Date().toISOString();
    const raw = await loadFromDrive();
    // Null: you signed out while this was downloading. Show nothing; the finally below draws the welcome screen.
    if (!raw) return;
    rememberWhoIsSignedIn();
    const hadDriveDataAlready = state.database?.source === 'drive';
    // Changes and settings can be uploading while this download runs. Two things keep them from getting lost:
    //   - anything that finished uploading before now is taken over from the data on screen (no await
    //     between this and showDatabase, so nothing can finish in between);
    //   - anything that finishes later goes to whatever data is on screen when it does (data/changes.js and
    //     data/settings.js both write to it), which is why showDatabase comes before the save below.
    const tookSomethingOver = hadDriveDataAlready && keepWhatWasSentMeanwhile(raw, state.raw, downloadStartedAt);
    state.downloadLooksIncomplete = false;
    showDatabase(raw);
    if (tookSomethingOver) await updateSavedCopy(raw); // the copy loadFromDrive saved doesn't have it
    if (!state.period || !hadDriveDataAlready) state.period = startingPeriod(state.database);
    if (interactive || !hadDriveDataAlready) showToast(hadDriveDataAlready ? 'Up to date' : 'Loaded from Google Drive');
    // Only if you turned notifications on. Never throws, and never sends the same thing twice.
    notifyAboutNewInsights(state.database);
    // Anything saved on this device while offline, or before you allowed saving, goes to Drive now.
    sendWhatsWaiting();
  } catch (error) {
    if (error instanceof IncompleteDownload) keepSavedCopyAfterIncompleteDownload(error.savedCopy);
    else showToast(error instanceof SignInNeeded ? 'Sign in again to refresh' : (error.message || 'Sync failed'));
  } finally {
    state.isSyncing = false;
    render();
  }
}

/**
 * A download that failed its checks is not used. The saved copy stays on screen (or comes on screen, when
 * the demo or nothing was showing), and the notice explains. With no saved copy there is nothing to
 * fall back on, so the problem is said plainly instead.
 */
function keepSavedCopyAfterIncompleteDownload(savedCopy) {
  if (!savedCopy) {
    showToast('Tonight’s data looks incomplete, and there is no saved copy to show. Try again later.');
    return;
  }
  state.downloadLooksIncomplete = true;
  if (state.database?.source !== 'drive') {
    showDatabase(savedCopy);
    state.period = startingPeriod(state.database);
    state.shellIsDrawn = false;
  }
}

/**
 * A download takes a few seconds, and you can save a change or a budget in the meantime. If that went
 * up to Drive after the download had already read the folder, the fresh copy doesn't have it, and the
 * queue on this device has already let it go. So it's taken over from the copy on screen:
 *   - change files sent after the download started (they're in Drive; this listing just missed them);
 *   - the settings, when this device uploaded them after the download started and the downloaded copy
 *     is older. Only then: otherwise Drive's copy is the truth, even when it's older or missing.
 * Answers true when anything was taken over.
 */
function keepWhatWasSentMeanwhile(downloaded, onScreen, downloadStartedAt) {
  if (!onScreen || onScreen.source !== 'drive') return false;
  let tookSomethingOver = false;

  const downloadedFileIds = new Set((downloaded.pendingChanges || []).map((pending) => pending.fileId));
  const sentMeanwhile = (onScreen.pendingChanges || [])
    .filter((pending) => pending.sentAt && pending.sentAt >= downloadStartedAt && !downloadedFileIds.has(pending.fileId));
  if (sentMeanwhile.length) {
    downloaded.pendingChanges = [...(downloaded.pendingChanges || []), ...sentMeanwhile];
    tookSomethingOver = true;
  }

  const updatedOnScreen = String(onScreen.appSettings?.updated || '');
  const updatedDownloaded = String(downloaded.appSettings?.updated || '');
  const uploadedDuringDownload = updatedOnScreen >= downloadStartedAt;
  if (uploadedDuringDownload && updatedOnScreen > updatedDownloaded) {
    downloaded.appSettings = onScreen.appSettings;
    downloaded.appSettingsFileId = onScreen.appSettingsFileId;
    tookSomethingOver = true;
  }
  return tookSomethingOver;
}

async function connectGoogleDrive() {
  forgetDemoMode(); // only the "demo" marker: a real saved copy must survive a cancelled or failed sign-in
  try {
    await signIn();
    await syncWithDrive();
    if (!state.database) showWelcome('Connected, but no data came back.');
  } catch (error) {
    showToast(error.message);
  }
}

async function startDemo() {
  try {
    showDatabase(await loadDemo());
    state.period = defaultPeriod(state.database);
    state.shellIsDrawn = false;
    render();
  } catch (error) {
    showWelcome(error.message);
  }
}

/**
 * Leaves the demo. It forgets only the "demo" marker, never your real saved copy, then starts the app
 * again without ?demo: start() shows the saved copy if there is one, and the welcome screen if not.
 */
function leaveDemo() {
  forgetDemoMode();
  // Changes and budgets made in the demo only ever lived on this device, and only for the demo.
  localStore.remove(STORAGE_KEYS.demoChanges);
  localStore.remove(STORAGE_KEYS.demoSettings);
  forgetDemoNotes();
  location.assign(location.pathname);
}

async function signOutAndForget() {
  signOut();
  // Changes and settings saved on this device but not sent to Drive yet belong to the account you're leaving.
  localStore.remove(STORAGE_KEYS.unsentChanges);
  localStore.remove(STORAGE_KEYS.unsentSettings);
  forgetDriveNotes(); // notes not sent yet belong to the account you're leaving
  forgetSentItems(); // and so does the memory of what was sent (data/failed-edits.js)
  localStore.remove(STORAGE_KEYS.changeFilesToTrash);
  state.raw = null;
  state.downloadLooksIncomplete = false;
  sessionStore.write(STORAGE_KEYS.selectedPeriod, null);
  state.database = null;
  state.shellIsDrawn = false;
  showWelcome();
  // Say what really happened: if IndexedDB couldn't be reached, the copy is deleted on the next start
  // instead (data/database.js leaves itself a note), and nothing is shown before then.
  const copyIsGone = await forgetSavedDatabase();
  showToast(copyIsGone ? 'Signed out' : 'Signed out. The copy on this device will be deleted the next time FinTrack opens.');
}

/* -------------------------------------------------------------------------- */
/* Events                                                                     */
/* -------------------------------------------------------------------------- */

/**
 * The Notifications button (on Accounts and Insights): turns them on (the browser asks you the first time) or off.
 * It always says what happened, because a browser that blocks notifications gives no sign of it.
 */
async function toggleNotifications() {
  if (state.database?.source === 'demo') {
    showToast('Notifications are for your real data. Connect Google Drive to use them.');
    return;
  }
  if (!notificationsSupported()) {
    showToast('This browser can’t show notifications');
    return;
  }

  if (notificationsEnabled()) {
    disableNotifications();
    showToast('Notifications off');
  } else if (await enableNotifications()) {
    showToast('Notifications on. They arrive when FinTrack syncs.');
  } else if (Notification.permission === 'denied') {
    showToast('Notifications are blocked. Allow them in your browser’s settings for this site.');
  } else {
    showToast('Notifications stay off'); // you closed the browser's question without answering
  }
  render(); // the status on Accounts changes
}

/** Each action gets the element that was pressed, for the ones that read its data attributes. */
const ACTIONS = {
  sync: () => syncWithDrive({ interactive: true }),
  theme: () => {
    showToast(`Theme: ${goToNextTheme()}`);
    render(); // the theme button's icon changes
  },
  privacy: () => {
    const amountsHidden = togglePrivacy();
    render(); // the privacy buttons change icon and pressed state
    showToast(amountsHidden ? 'Amounts hidden' : 'Amounts showing');
  },
  export: () => openExportSheet(state.database, state.period),
  notifications: toggleNotifications,
  'notification-details': () => {
    const showDetails = toggleNotificationDetails();
    render(); // the setting on Accounts changes
    showToast(showDetails ? 'Notifications will show merchants and amounts' : 'Notifications will be discreet');
  },
  // Unusual activity on Insights: "marked as fine" hides an item for good, until you bring it back.
  'dismiss-insight': (button) => {
    if (!button.dataset.insightId) return;
    dismissInsight(button.dataset.insightId, state.database);
    render(); // the item leaves the list, and the Review badge counts one fewer
    showToast('Marked as fine');
  },
  'restore-insight': (button) => {
    if (!button.dataset.insightId) return;
    restoreInsight(button.dataset.insightId);
    render();
    showToast('Showing it again');
  },
  // The late-sync notice: nothing new is coming, so hide it for a day (until the next sync, if that comes first).
  'hide-late-notice': () => {
    hideLateSyncNotice(state.database.lastSyncAt);
    refreshBanners();
    showToast('Hidden until tomorrow');
  },
  'close-sheet': () => closeTransactionSheet(),
  // Editing transactions, the permission to save, budgets and the year in review live in their own modules.
  ...editActions(app),
  ...settingsActions(app),
  ...noteActions(app),
  ...screenshotActions(app),
  ...failedEditActions(app),
  ...budgetActions(app),
  ...yearActions(app),
  ...subscriptionActions(app),
  ...comparisonActions(app),
  ...verseActions(),
  demo: startDemo,
  'exit-demo': leaveDemo,
  'sign-out': signOutAndForget,
  connect: connectGoogleDrive,
};

// One click listener for the whole app. Buttons say what they do with data attributes.
document.addEventListener('click', (event) => {
  // A link to another page of the app ("/activity?cat=Food"): switch page without reloading.
  const inAppAddress = inAppAddressOf(event);
  if (inAppAddress) {
    event.preventDefault();
    // A link inside the open sheet, like "All purchases at…", takes the place of the sheet's own history
    // entry (see openSheet). Otherwise Back from the new page would land on that leftover entry and
    // seem to do nothing.
    const isLinkInOpenSheet = Boolean(event.target.closest('#sheet')) && history.state?.sheet;
    if (isLinkInOpenSheet) closeTransactionSheet({ fromHistory: true });
    goTo(inAppAddress, { replace: isLinkInOpenSheet });
    return;
  }

  const transactionLink = event.target.closest('[data-transaction-id]');
  if (transactionLink) {
    event.preventDefault();
    openTransactionSheet(state.database, transactionLink.dataset.transactionId);
    return;
  }

  const copyButton = event.target.closest('[data-copy-text]');
  if (copyButton) {
    copyToClipboard(copyButton.dataset.copyText);
    return;
  }

  const actionButton = event.target.closest('[data-action]');
  if (actionButton) {
    ACTIONS[actionButton.dataset.action]?.(actionButton);
    return;
  }

  const periodButton = event.target.closest('[data-period]');
  if (periodButton && !periodButton.disabled) {
    setPeriod(periodAfterPressing(periodButton.dataset.period, state.period, state.database));
  }
});

document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape') closeTransactionSheet();
});

/** Draws the page in the address bar, after a link, Back or Forward changed it. */
function showPageInAddressBar() {
  closeTransactionSheet({ fromHistory: true });
  state.movedToNewAddress = true;
  drawWithCrossFade(render);
}

// A link, or code like Compare's period dropdowns, moved to another page (core/navigation.js).
window.addEventListener(ADDRESS_CHANGED, showPageInAddressBar);

// Back and Forward. With the sheet open, Back (or the phone's back gesture) only closes the sheet: the
// sheet added a history entry with the same address when it opened (see openSheet), so the page
// underneath is still the right one. Otherwise, draw whichever page the address now names.
window.addEventListener('popstate', () => {
  if (isSheetOpen()) closeTransactionSheet({ fromHistory: true });
  else showPageInAddressBar();
});

// Someone typed or pasted an old-style address (/#/activity) into an open app: show that page.
window.addEventListener('hashchange', () => {
  const oldStyleAddress = addressFromOldStyle(location.hash);
  if (oldStyleAddress) goTo(oldStyleAddress, { replace: true });
});

// The phone's top bar gets a hairline border once the page scrolls under it.
window.addEventListener('scroll', () => findElement('.topbar')?.classList.toggle('scrolled', window.scrollY > 8), { passive: true });

// Follow the device's light/dark setting, unless you've picked a theme yourself.
matchMedia('(prefers-color-scheme: light)').addEventListener?.('change', (event) => {
  if (!themeFollowsDevice()) return;
  applyTheme(event.matches ? 'light' : 'dark');
  render();
});

// Back in the app after a while: quietly fetch fresh data if we're still signed in.
document.addEventListener('visibilitychange', () => {
  const database = state.database;
  const awayLongEnough = database && Date.now() - new Date(database.fetchedAt).getTime() > REFRESH_AFTER_AWAY_MS;
  if (document.visibilityState === 'visible' && database?.source === 'drive' && currentAccessToken() && awayLongEnough) {
    syncWithDrive();
  }
});

// Losing the connection: show the "You're offline" banner, without redrawing the page.
window.addEventListener('offline', refreshBanners);

// Getting it back: the banner goes, and if you're signed in, quietly fetch whatever changed meanwhile
// (also when nothing could be shown yet because the app started offline with no saved copy).
window.addEventListener('online', () => {
  if (state.database) refreshBanners();
  else showWelcome(); // its "You're offline" message no longer applies
  const showsDriveData = !state.database || state.database.source === 'drive';
  if (showsDriveData && currentAccessToken()) syncWithDrive();
});

/* -------------------------------------------------------------------------- */
/* Start-up                                                                   */
/* -------------------------------------------------------------------------- */

async function start() {
  matchBrowserBarToTheme();
  registerServiceWorker(); // lets the home-screen app open offline; it waits for the page to finish loading
  const signInResult = finishRedirectSignIn(); // back from Google's sign-in page?
  tidyAddressBar(); // after the sign-in has read its answer out of the address bar
  preloadGoogleSignIn();
  const query = new URLSearchParams(location.search);

  // ?local=folder/ loads a database served next to the app (for testing).
  if (query.has('local')) {
    try {
      showDatabase(await loadFromLocalFolder(query.get('local')));
      state.period = startingPeriod(state.database);
      render();
    } catch (error) {
      showWelcome(error.message);
    }
    return;
  }

  if (query.has('demo') || lastDataSource() === 'demo') return startDemo();

  // Show the copy saved from last time straight away, then fetch the latest behind it.
  const saved = await loadSavedDatabase();
  if (saved) {
    showDatabase(saved);
    state.period = startingPeriod(state.database);
    render();
    // When this copy already holds last night's data, send any notifications for it now rather than
    // after a Drive sync, which needs a fresh sign-in most mornings. An older copy (the app wasn't
    // opened yesterday) waits for the sync instead, so the weekly summary isn't worked out from stale
    // numbers. Safe to repeat: whatever was already sent is remembered and never sent twice.
    if (holdsLastNightsData(state.database)) notifyAboutNewInsights(state.database);
  }

  if (signInResult?.error && signInResult.error !== 'access_denied') showToast(`Google sign-in: ${signInResult.error}`);

  if (currentAccessToken()) await syncWithDrive();
  if (state.database) return;

  // Nothing to show: no saved copy, and no fresh one (signed out, offline, or the sync failed).
  if (signInResult?.error === 'access_denied') showWelcome('Sign-in was cancelled.');
  else if (!navigator.onLine) showWelcome('You’re offline, and there’s no saved copy on this device yet.');
  else showWelcome();
}

start();
