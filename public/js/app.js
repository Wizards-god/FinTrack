// FinTrack starts here. This file loads your data, decides which page to show, draws it,
// and wires up every button. The pages themselves live in views/, the money logic in finance/.

import { copyToClipboard, escapeHtml, findElement, findElements, showToast } from './core/dom.js';
import { sessionStore, STORAGE_KEYS } from './core/storage.js';
import {
  forgetSavedDatabase, lastDataSource, loadDemo, loadFromDrive, loadFromLocalFolder, loadSavedDatabase,
} from './data/database.js';
import { buildDatabase } from './data/records.js';
import {
  currentAccessToken, finishRedirectSignIn, preloadGoogleSignIn, signIn, SignInNeeded, signOut,
} from './google/auth.js';
import { rememberWhoIsSignedIn } from './google/drive.js';
import { ICONS } from './icons.js';
import { defaultPeriod, periodAfterPressing, periodPickerHtml, savedPeriod, savePeriod } from './ui/period-picker.js';
import { bannersHtml, shellHtml } from './ui/shell.js';
import { applyTheme, matchBrowserBarToTheme, themeFollowsDevice, toggleTheme } from './ui/theme-switch.js';
import { closeTransactionSheet, isSheetOpen, openTransactionSheet } from './ui/transaction-sheet.js';
import { welcomeHtml } from './ui/welcome.js';
import { accountsPage } from './views/accounts.js';
import { activityPage } from './views/activity.js';
import { flowPage } from './views/flow.js';
import { overviewPage } from './views/overview.js';
import { reviewPage } from './views/review.js';
import { spendablePage } from './views/spendable.js';

/** The pages, in navigation order. Pages with a period picker can be switched between months. */
const ROUTES = {
  overview: { label: 'Overview', icon: ICONS.overview, page: overviewPage, hasPeriodPicker: true },
  spendable: { label: 'Spendable', icon: ICONS.spendable, page: spendablePage },
  activity: { label: 'Activity', icon: ICONS.activity, page: activityPage, hasPeriodPicker: true },
  flow: { label: 'Flow', icon: ICONS.flow, page: flowPage, hasPeriodPicker: true },
  accounts: { label: 'Accounts', icon: ICONS.accounts, page: accountsPage },
  review: { label: 'Review', icon: ICONS.review, page: reviewPage },
};

const REFRESH_AFTER_AWAY_MS = 10 * 60 * 1000; // coming back to the app after 10 minutes fetches fresh data

const state = {
  database: null, // everything loaded, in readable form (data/records.js)
  period: null, // which month you're looking at (ui/period-picker.js)
  isSyncing: false,
  shellIsDrawn: false, // false forces a full redraw of the frame on the next render
  drawnRouteName: null, // the page drawn last time
};

const appRoot = findElement('#app');

/* -------------------------------------------------------------------------- */
/* Drawing                                                                    */
/* -------------------------------------------------------------------------- */

/** The page named in the address bar (#/activity?q=uber), or Overview for anything unknown. */
function readAddressBar() {
  const [path, query] = location.hash.replace(/^#\/?/, '').split('?');
  const routeName = ROUTES[path] ? path : 'overview';
  return { routeName, params: new URLSearchParams(query || '') };
}

function showWelcome(problem) {
  appRoot.className = '';
  appRoot.innerHTML = welcomeHtml(problem);
}

/** Draws the current page from the current data. Called after anything changes. */
function render() {
  if (!state.database) return showWelcome();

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
  if (!findElement('.shell') || routeChanged || !state.shellIsDrawn) {
    appRoot.className = '';
    appRoot.innerHTML = shellHtml(ROUTES, routeName, state.database);
    state.shellIsDrawn = true;
  } else {
    // Same page, new data or period: refresh the navigation and sync status but keep the frame,
    // so an open detail sheet stays open.
    const freshShell = document.createElement('div');
    freshShell.innerHTML = shellHtml(ROUTES, routeName, state.database);
    for (const part of ['.sidebar', '.tabbar', '.topbar']) findElement(part).replaceWith(findElement(part, freshShell));
  }

  const pageElement = findElement('#page');
  const subtitle = page.subtitle ? `<p class="page-sub">${page.subtitle}</p>` : '';
  const periodPicker = route.hasPeriodPicker ? periodPickerHtml(state.period, state.database) : '';
  const header = `<div class="page-head"><div><h1 class="page-title" tabindex="-1">${escapeHtml(page.title)}</h1>${subtitle}</div>${periodPicker}</div>`;
  pageElement.innerHTML = bannersHtml(state.database) + header + page.html;
  page.mount?.(pageElement); // charts and filters need the page in the document before they can attach

  if (routeChanged) window.scrollTo(0, 0);
  state.drawnRouteName = routeName;
  document.title = `${page.title} · FinTrack`;
  showSyncSpinner(state.isSyncing);
}

function setPeriod(period) {
  state.period = period;
  savePeriod(period);
  render();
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
 * Fetches the latest database from Drive. A quiet sync (at start-up, or coming back to the app)
 * never opens a sign-in window; an interactive one (you pressed Sync) asks you to sign in if needed.
 */
async function syncWithDrive({ interactive = false } = {}) {
  if (state.isSyncing) return;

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
    const raw = await loadFromDrive();
    rememberWhoIsSignedIn();
    const hadDriveDataAlready = state.database?.source === 'drive';
    state.database = buildDatabase(raw);
    if (!state.period || !hadDriveDataAlready) state.period = startingPeriod(state.database);
    if (interactive || !hadDriveDataAlready) showToast(hadDriveDataAlready ? 'Up to date' : 'Loaded from Google Drive');
  } catch (error) {
    showToast(error instanceof SignInNeeded ? 'Sign in again to refresh' : (error.message || 'Sync failed'));
  } finally {
    state.isSyncing = false;
    render();
  }
}

async function connectGoogleDrive() {
  if (lastDataSource() === 'demo') forgetSavedDatabase();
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
    state.database = buildDatabase(await loadDemo());
    state.period = defaultPeriod(state.database);
    state.shellIsDrawn = false;
    if (!location.hash) location.hash = '#/overview';
    render();
  } catch (error) {
    showWelcome(error.message);
  }
}

function leaveDemo() {
  forgetSavedDatabase();
  state.database = null;
  state.shellIsDrawn = false;
  showWelcome();
}

function signOutAndForget() {
  signOut();
  forgetSavedDatabase();
  sessionStore.write(STORAGE_KEYS.selectedPeriod, null);
  state.database = null;
  state.shellIsDrawn = false;
  showWelcome();
  showToast('Signed out');
}

/* -------------------------------------------------------------------------- */
/* Events                                                                     */
/* -------------------------------------------------------------------------- */

const ACTIONS = {
  sync: () => syncWithDrive({ interactive: true }),
  theme: () => {
    toggleTheme();
    render(); // the theme button's icon changes
  },
  'close-sheet': () => closeTransactionSheet(),
  demo: startDemo,
  'exit-demo': leaveDemo,
  'sign-out': signOutAndForget,
  connect: connectGoogleDrive,
};

// One click listener for the whole app. Buttons say what they do with data attributes.
document.addEventListener('click', (event) => {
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
    ACTIONS[actionButton.dataset.action]?.();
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

// The phone's back gesture closes the sheet (see the history entry added in openTransactionSheet).
window.addEventListener('popstate', () => {
  if (isSheetOpen()) closeTransactionSheet({ fromHistory: true });
});

window.addEventListener('hashchange', () => {
  closeTransactionSheet({ fromHistory: true });
  render();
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

/* -------------------------------------------------------------------------- */
/* Start-up                                                                   */
/* -------------------------------------------------------------------------- */

async function start() {
  matchBrowserBarToTheme();
  const signInResult = finishRedirectSignIn(); // back from Google's sign-in page?
  preloadGoogleSignIn();
  const query = new URLSearchParams(location.search);

  // ?local=folder/ loads a database served next to the app (for testing).
  if (query.has('local')) {
    try {
      state.database = buildDatabase(await loadFromLocalFolder(query.get('local')));
      state.period = startingPeriod(state.database);
      render();
    } catch (error) {
      showWelcome(error.message);
    }
    return;
  }

  if (query.has('demo') || lastDataSource() === 'demo') return startDemo();

  // Show the copy saved from last time straight away, then fetch the latest behind it.
  const saved = loadSavedDatabase();
  if (saved) {
    state.database = buildDatabase(saved);
    state.period = startingPeriod(state.database);
    render();
  }

  if (signInResult?.error && signInResult.error !== 'access_denied') showToast(`Google sign-in: ${signInResult.error}`);

  if (currentAccessToken()) await syncWithDrive();
  else if (!saved) showWelcome(signInResult?.error === 'access_denied' ? 'Sign-in was cancelled.' : undefined);
}

start();
