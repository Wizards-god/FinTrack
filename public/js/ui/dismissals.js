// Unusual-activity items you've looked at and marked as fine. Their ids are remembered in this browser,
// so a dismissed item stays hidden after reloads and syncs (the ids never change; see finance/anomalies.js).
//
// The purchases an item was about are remembered with it. The same purchase can come back as a
// different item: "Entertainment running high" in October covers the $85 at Ticket Hub, and once
// October is over that same purchase shows up as "Unusually large" on its own. Having looked at the
// first, you've looked at the second, so it stays hidden too.
//
// Stored as one list of strings: an item's id ("surge:2026-10:Entertainment"), and for each purchase it
// covered, that id and the purchase's id joined by COVERS ("surge:2026-10:Entertainment|demo-0112").

import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { findAnomalies } from '../finance/anomalies.js';

const COVERS = '|'; // never appears in an item id or a transaction id

// Old entries pile up as the months go by. The newest 2,000 is far more than the unusual-activity window
// (UNUSUAL_WINDOW_DAYS) ever shows, even with a category running high that covered dozens of purchases.
const MOST_ENTRIES_REMEMBERED = 2000;

function storedEntries() {
  const stored = localStore.read(STORAGE_KEYS.dismissedInsights, []);
  return Array.isArray(stored) ? stored : [];
}

/** The ids of every item you've dismissed, as a Set. */
export function dismissedIds() {
  return new Set(storedEntries().filter((entry) => !entry.includes(COVERS)));
}

/**
 * A test for whether an item counts as dismissed: (anomaly) → true or false. Either you dismissed this
 * very item, or every purchase it's about was covered by an item you dismissed (see the top of the file).
 */
export function dismissalChecker() {
  const entries = storedEntries();
  const ids = new Set(entries.filter((entry) => !entry.includes(COVERS)));
  const coveredPurchases = new Set(entries.filter((entry) => entry.includes(COVERS)).map((entry) => entry.split(COVERS)[1]));

  return (anomaly) => ids.has(anomaly.id)
    || (anomaly.transactionIds.length > 0 && anomaly.transactionIds.every((transactionId) => coveredPurchases.has(transactionId)));
}

/** Hides one item from now on, along with any later item about the same purchases. */
export function dismissInsight(id, database) {
  const anomaly = findAnomalies(database).find((item) => item.id === id);
  const covered = (anomaly?.transactionIds || []).map((transactionId) => `${id}${COVERS}${transactionId}`);

  // Newest last, so trimming the list drops the oldest.
  const entries = withoutItem(storedEntries(), id);
  entries.push(id, ...covered);
  localStore.write(STORAGE_KEYS.dismissedInsights, entries.slice(-MOST_ENTRIES_REMEMBERED));
}

/** Shows a dismissed item again, and lets the purchases it covered show up in other items again too. */
export function restoreInsight(id) {
  localStore.write(STORAGE_KEYS.dismissedInsights, withoutItem(storedEntries(), id));
}

/** The stored entries minus one item: its id and the purchases remembered with it. */
function withoutItem(entries, id) {
  return entries.filter((entry) => entry !== id && !entry.startsWith(`${id}${COVERS}`));
}

/** findAnomalies without the items you've dismissed. Takes the same options ({ today, lookbackDays }). */
export function activeAnomalies(database, options = {}) {
  const isDismissed = dismissalChecker();
  return findAnomalies(database, options).filter((anomaly) => !isDismissed(anomaly));
}
