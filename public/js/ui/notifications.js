// Notifications on your phone or laptop: one for each new unusual item, a weekly digest, a heads-up
// when a budget is over (or heading over), and a warning when money looks like it will run short.
//
// To be honest about what this can do: FinTrack has no server, so nothing can wake it up. These
// notifications come from the app itself: when it opens (from the copy saved on this device) and after
// each sync with Drive, while it's open or sitting in a background tab. When the app is fully closed,
// nothing arrives until you open it again.
// Real push notifications (that arrive while it's closed) would need a server to send them.
//
// Every browser API used here may be missing (iPhone Safari only has notifications for apps added to
// the home screen, for example), so everything checks first and fails quietly.
//
// Notifications are discreet unless you choose otherwise: they say only that there's something new
// ("2 new things to look at"), never a merchant or an amount, because they can show on a lock screen.
// A native Android app could mark its notifications private (VISIBILITY_PRIVATE) and show a safe
// version only on the lock screen, but web pages can't: the browser's notification API has no such
// option. So the choice is made here instead: discreet everywhere, or detailed everywhere. "Hide amounts"
// always makes them discreet. (Android can also hide notification contents on the lock screen itself,
// in its own notification settings.)

import { addDays, countOf } from '../core/format.js';
import { goTo } from '../core/navigation.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentSettings } from '../data/settings.js';
import { budgetAlerts, budgetAlertsSummary } from '../finance/budgets.js';
import { weeklyDigest } from '../finance/digest.js';
import { forecastAlert } from '../finance/forecast.js';
import { weekdayIndex } from '../finance/patterns.js';
import { referenceDate } from '../finance/spending.js';
import { activeAnomalies, dismissalChecker } from './dismissals.js';
import { isPrivacyOn } from './privacy.js';

const ICON_PATH = 'icons/icon-192.png';
const INSIGHTS_URL = '/insights'; // where tapping a notification takes you
const BUDGETS_URL = '/overview'; // budget alerts open Overview, where the budgets card is
const FORECAST_URL = '/spendable'; // the "money gets tight" warning opens Spendable, where the 30-day forecast is

const MOST_SEPARATE_NOTIFICATIONS = 3; // one each for the first 3 new items, then one summary for the rest
const NEWS_WITHIN_DAYS = 7; // older items aren't news any more; they're waiting on the Insights page
const MOST_IDS_REMEMBERED = 500; // ids already sent; old ones are dropped so the list can't grow forever

/** True when this browser can show notifications at all. */
export function notificationsSupported() {
  return typeof window !== 'undefined' && 'Notification' in window;
}

/** True when you've turned notifications on here and the browser still allows them. */
export function notificationsEnabled() {
  if (!notificationsSupported()) return false;
  try {
    // You can take the permission back in the browser's settings, so check it every time.
    return Notification.permission === 'granted' && localStore.read(STORAGE_KEYS.notificationsOn) === true;
  } catch {
    return false;
  }
}

/**
 * Turns notifications on, asking the browser for permission the first time (after that it remembers
 * your answer). Returns true when they're on, false when the browser said no or can't show them.
 * Call it from a tap or click: browsers ignore permission requests that don't come from one.
 */
export async function enableNotifications() {
  if (!notificationsSupported()) return false;
  try {
    let permission = Notification.permission;
    if (permission === 'default') permission = await askForPermission(); // 'default' = never asked yet
    const isOn = permission === 'granted';
    localStore.write(STORAGE_KEYS.notificationsOn, isOn);
    return isOn;
  } catch {
    return false;
  }
}

/**
 * Turns notifications off. The browser's permission stays as it is (a page can't take it back itself);
 * FinTrack just stops sending.
 */
export function disableNotifications() {
  localStore.write(STORAGE_KEYS.notificationsOn, false);
}

/** True when you've chosen detailed notifications (merchants and amounts) over discreet ones. Off by default. */
export function notificationDetailsChosen() {
  return localStore.read(STORAGE_KEYS.notificationDetails) === true;
}

/** Switches between detailed and discreet notifications. Returns true when details are now chosen. */
export function toggleNotificationDetails() {
  const showDetails = !notificationDetailsChosen();
  localStore.write(STORAGE_KEYS.notificationDetails, showDetails);
  return showDetails;
}

/**
 * Whether the next notification may name merchants and amounts: only if you chose that, and amounts
 * aren't hidden. "Hide amounts" is read from storage as well as from this page, because it may have been
 * turned on in another tab (or the installed app) since this one drew.
 */
function mayShowDetails() {
  const amountsHidden = isPrivacyOn() || localStore.read(STORAGE_KEYS.privacyMode) === true;
  return notificationDetailsChosen() && !amountsHidden;
}

/**
 * Sends whatever is new. app.js calls this after each successful sync with Drive. At most:
 *   - new unusual items from the last 7 days. Discreet: one notification saying how many. Detailed:
 *     one per item, up to 3, then one "2 more things" summary. An item is never sent twice, and
 *     items you've dismissed are never sent;
 *   - the weekly digest, once a week, on the first sync on or after Monday;
 *   - budgets that have just gone over, or are on course to (finance/budgets.js), once each per month;
 *   - the warning that money looks like it will run short in the next 30 days (finance/forecast.js).
 * Never for the demo or a local test folder: that data is made up.
 */
export async function notifyAboutNewInsights(database) {
  if (!database || database.source !== 'drive' || !notificationsEnabled()) return;

  try {
    const today = referenceDate(database);
    await notifyAboutNewAnomalies(database, today);
    await sendWeeklyDigestIfDue(database, today);
    await notifyAboutBudgets(database, today);
    await notifyAboutForecast(database, today);
  } catch (error) {
    console.warn('Could not send notifications', error); // never worth interrupting you over
  }
}

/* -------------------------------------------------------------------------- */
/* What to send                                                               */
/* -------------------------------------------------------------------------- */

async function notifyAboutNewAnomalies(database, today) {
  const alreadySent = new Set(readIdList(STORAGE_KEYS.notifiedInsights));
  const oldestWorthSending = addDays(today, -(NEWS_WITHIN_DAYS - 1));
  const newItems = activeAnomalies(database, { today })
    .filter((anomaly) => !alreadySent.has(anomaly.id) && anomaly.date >= oldestWorthSending);
  if (!newItems.length) return;

  // Only items whose notification the browser really showed are remembered. If it refused (no service
  // worker running yet, say), the rest stay new and the next sync tries them again instead of losing them.
  const idsShown = [];

  if (mayShowDetails()) {
    const shownSeparately = newItems.slice(0, MOST_SEPARATE_NOTIFICATIONS);
    const summarized = newItems.slice(MOST_SEPARATE_NOTIFICATIONS);

    for (const anomaly of shownSeparately) {
      // The tag is the item's id: if the same item were ever shown again, it replaces the old notification.
      const wasShown = await showNotification(anomaly.title, anomaly.message, { tag: anomaly.id, url: INSIGHTS_URL });
      if (wasShown) idsShown.push(anomaly.id);
    }

    if (summarized.length) {
      const wasShown = await showNotification(`${countOf(summarized.length, 'more thing')} to look at`, 'Open FinTrack to see everything that looks unusual.', {
        tag: 'insights-summary',
        url: INSIGHTS_URL,
      });
      if (wasShown) idsShown.push(...summarized.map((anomaly) => anomaly.id)); // the summary covers all of them
    }
  } else {
    // Discreet: just how many, safe to show on a lock screen.
    const wasShown = await showNotification(`${countOf(newItems.length, 'new thing')} to look at`, 'Open FinTrack to see what looks unusual.', {
      tag: 'insights-summary',
      url: INSIGHTS_URL,
    });
    if (wasShown) idsShown.push(...newItems.map((anomaly) => anomaly.id));
  }

  if (!idsShown.length) return;
  localStore.write(STORAGE_KEYS.notifiedInsights, [...alreadySent, ...idsShown].slice(-MOST_IDS_REMEMBERED));
}

/**
 * The digest goes out on the first sync of each week. Weeks start on Monday.
 * A week with nothing in it (no purchases, one-time and housing ones included, nothing coming up, nothing unusual) isn't worth a
 * notification; it's checked again on the next sync, in case the data was just running late.
 */
async function sendWeeklyDigestIfDue(database, today) {
  const thisWeek = mondayOf(today);
  if (localStore.read(STORAGE_KEYS.lastDigestWeek) === thisWeek) return;

  const digest = weeklyDigest(database, { today, isDismissed: dismissalChecker() });
  const hasNothingToSay = digest.purchaseCount === 0 && !(digest.oneTime > 0.004) && !(digest.housing > 0.004) && !digest.upcoming.length && !digest.anomalies.length;
  if (hasNothingToSay) return;

  const wasShown = mayShowDetails()
    ? await showNotification(digest.headline, digest.lines.join(' '), { tag: 'weekly-digest', url: INSIGHTS_URL })
    : await showNotification('Your weekly summary is ready', 'Open FinTrack to see how your week went.', { tag: 'weekly-digest', url: INSIGHTS_URL });
  if (wasShown) localStore.write(STORAGE_KEYS.lastDigestWeek, thisWeek); // refused: the next sync tries again
}

/**
 * Budgets that are over, or heading over, this month. Each one is sent once (its id includes the month,
 * the category and which of the two it is). Like the unusual items: detailed notifications name the
 * category, up to 3 of them and then one summary; discreet ones are a single notification that says
 * only that a budget needs a look, with no category and no amount.
 */
async function notifyAboutBudgets(database, today) {
  const alreadySent = new Set(readIdList(STORAGE_KEYS.notifiedBudgets));
  const newAlerts = budgetAlerts(database, currentSettings()?.budgets, { today })
    .filter((alert) => !alreadySent.has(alert.id));
  if (!newAlerts.length) return;

  // As with the unusual items, only alerts the browser really showed are remembered.
  const idsShown = [];

  if (mayShowDetails()) {
    const shownSeparately = newAlerts.slice(0, MOST_SEPARATE_NOTIFICATIONS);
    const summarized = newAlerts.slice(MOST_SEPARATE_NOTIFICATIONS);

    for (const alert of shownSeparately) {
      const wasShown = await showNotification(alert.title, alert.message, { tag: alert.id, url: BUDGETS_URL });
      if (wasShown) idsShown.push(alert.id);
    }

    if (summarized.length) {
      const wasShown = await showNotification(`${countOf(summarized.length, 'more budget')} to look at`, 'Open FinTrack to see where you stand.', {
        tag: 'budget-summary',
        url: BUDGETS_URL,
      });
      if (wasShown) idsShown.push(...summarized.map((alert) => alert.id)); // the summary covers all of them
    }
  } else {
    const wasShown = await showNotification(budgetAlertsSummary(newAlerts.length), newAlerts[0].discreetMessage, {
      tag: 'budget-summary',
      url: BUDGETS_URL,
    });
    if (wasShown) idsShown.push(...newAlerts.map((alert) => alert.id));
  }

  if (!idsShown.length) return;
  localStore.write(STORAGE_KEYS.notifiedBudgets, [...alreadySent, ...idsShown].slice(-MOST_IDS_REMEMBERED));
}

/**
 * "At your usual pace, money gets tight around Nov 28." The forecast (finance/forecast.js) says when
 * there's something to warn about; its id includes the date and how bad it is, so the same warning is
 * only sent once. Detailed notifications give the date; discreet ones just say there's something to look at.
 */
async function notifyAboutForecast(database, today) {
  const alert = forecastAlert(database, { today });
  if (!alert) return;

  const alreadySent = new Set(readIdList(STORAGE_KEYS.notifiedForecast));
  if (alreadySent.has(alert.id)) return;

  const wasShown = mayShowDetails()
    ? await showNotification(alert.title, alert.message, { tag: 'forecast', url: FORECAST_URL })
    : await showNotification(alert.discreetTitle, alert.discreetMessage, { tag: 'forecast', url: FORECAST_URL });
  if (wasShown) localStore.write(STORAGE_KEYS.notifiedForecast, [...alreadySent, alert.id].slice(-MOST_IDS_REMEMBERED)); // refused: the next sync tries again
}

/* -------------------------------------------------------------------------- */
/* Showing one                                                                */
/* -------------------------------------------------------------------------- */

/**
 * Shows one notification. Through the service worker when one is running: that's the only way that
 * works on Android, and the service worker can open the app when you tap it (it reads `data.url`).
 * Otherwise straight from the page. Returns true if it was shown.
 */
async function showNotification(title, body, { tag, url }) {
  try {
    const options = { body, tag, icon: new URL(ICON_PATH, document.baseURI).href, data: { url } };
    const registration = await runningServiceWorker();
    if (registration) {
      await registration.showNotification(title, options);
      return true;
    }

    const notification = new Notification(title, options);
    notification.onclick = () => {
      window.focus();
      goTo(url); // switch to that page without reloading the app
      notification.close();
    };
    return true;
  } catch {
    return false; // e.g. Android Chrome refuses new Notification() without a service worker
  }
}

/**
 * The service worker's registration when one is active, else null. (navigator.serviceWorker.ready would
 * wait forever when no service worker is registered, so ask getRegistration() instead.)
 */
async function runningServiceWorker() {
  if (!('serviceWorker' in navigator)) return null;
  const registration = await navigator.serviceWorker.getRegistration();
  return registration?.active ? registration : null;
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/**
 * Shows the browser's "Allow notifications?" question and resolves with the answer ('granted',
 * 'denied' or 'default'). Older Safari versions take a callback instead of returning a promise,
 * so this listens for both; whichever answers first wins.
 */
function askForPermission() {
  return new Promise((resolve) => {
    const answer = Notification.requestPermission(resolve);
    if (answer && typeof answer.then === 'function') answer.then(resolve);
  });
}

/** A stored list of ids, or an empty list when there's nothing (or something odd) stored. */
function readIdList(key) {
  const stored = localStore.read(key, []);
  return Array.isArray(stored) ? stored : [];
}

/** The Monday that starts the week a day is in: mondayOf("2026-10-16"), a Friday, → "2026-10-12". */
function mondayOf(isoDate) {
  return addDays(isoDate, -weekdayIndex(isoDate)); // weekdayIndex counts from Monday = 0
}
