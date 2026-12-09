// Your settings: budgets, the unusual-activity items you marked as fine, your saved searches, what you
// decided about each subscription, your own "what could that have been?" comparisons, and whether housing
// counts as regular spending.
// This is the one place they are read and changed.
//
// Where they live: in Drive, in FinTrack/Database/app-settings.json, a file only the app writes
// (the nightly sync never touches it). That way a budget set on your laptop shows on your phone.
//
//   { "schema": 1, "updated": "<when>",
//     "budgets": { "total": 900, "categories": { "Dining Out": 150 } },
//     "dismissed": ["surge:2026-10:Entertainment"],
//     "savedSearches": [{ "name": "Rides", "query": "q=uber" }],
//     "subscriptionMarks": { "streambox": { "status": "keep", "at": "2026-10-16", "merchant": "StreamBox", "yearlyCost": 179.88 } },
//     "comparisons": [{ "name": "flights home", "price": 1100 }],
//     "housingIsRegular": false }      (missing or false: housing is set apart from regular spending)
//
// How a change travels: every change is a small record ({ type: 'set-budgets', … }). It is first
// queued on this device and shown at once. When FinTrack is allowed to save (and online), the queue is
// replayed onto a fresh copy of the file in Drive and uploaded. Because changes are records and not
// whole copies of the settings, two devices changing different things never undo each other.
//
// The demo has its own queue, which is never sent anywhere.

import { showToast } from '../core/dom.js';
import { roundToCents } from '../core/math.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { hasWriteAccess, requestWriteAccess } from '../google/auth.js';
import { createTextFile, downloadText, listAppFiles, trashFile, updateFileText } from '../google/drive.js';
import { ICONS } from '../icons.js';
import { openSheet, closeTransactionSheet } from '../ui/transaction-sheet.js';
import { sendUnsentChanges } from './changes.js';
import { updateSavedCopy } from './database.js';

const SETTINGS_FILE_NAME = 'app-settings.json';
const SETTINGS_FILE_KIND = 'settings'; // the value of the file's { fintrack: … } property in Drive
const SCHEMA_VERSION = 1;

// Dismissed items pile up as months go by. The newest 2,000 is far more than the
// unusual-activity window ever shows (see ui/dismissals.js).
const MOST_DISMISSED_REMEMBERED = 2000;
const MOST_SAVED_SEARCHES = 50;
const MOST_COMPARISONS = 40;
const SUBSCRIPTION_STATUSES = ['keep', 'cancelling'];

/* -------------------------------------------------------------------------- */
/* The shape of the settings                                                  */
/* -------------------------------------------------------------------------- */

/**
 * Settings with nothing set: no budgets, nothing dismissed, no saved searches, no decisions about
 * subscriptions, housing set apart from regular spending. `comparisons` null means you haven't changed the
 * built-in list (finance/comparisons.js).
 */
function emptySettings() {
  return { budgets: { total: null, categories: {} }, dismissed: [], savedSearches: [], subscriptionMarks: {}, comparisons: null, housingIsRegular: false };
}

/** A budget amount as a positive number of dollars and cents, or null when it isn't one. */
function cleanBudgetAmount(value) {
  const amount = Number(value);
  return Number.isFinite(amount) && amount > 0 ? roundToCents(amount) : null;
}

function cleanBudgets(budgets) {
  const categories = {};
  for (const [name, limit] of Object.entries(budgets?.categories || {})) {
    const amount = cleanBudgetAmount(limit);
    if (amount !== null) categories[name] = amount;
  }
  return { total: cleanBudgetAmount(budgets?.total), categories };
}

/** Anything malformed in a saved search list (an older app, a hand-edited file) is dropped. */
function cleanSavedSearches(savedSearches) {
  if (!Array.isArray(savedSearches)) return [];
  return savedSearches
    .filter((saved) => saved && typeof saved.name === 'string' && typeof saved.query === 'string' && saved.query)
    .map((saved) => ({ name: saved.name, query: saved.query }));
}

/**
 * What you decided about each subscription, by merchant key (finance/spending.js): "keep" or "cancelling",
 * the day you decided, and the name, yearly cost and price of one charge then, so a cancelled one can still be named and counted
 * once it has stopped charging. Anything malformed is dropped.
 */
function cleanSubscriptionMarks(marks) {
  const cleaned = {};
  for (const [key, mark] of Object.entries(marks && typeof marks === 'object' ? marks : {})) {
    if (!SUBSCRIPTION_STATUSES.includes(mark?.status) || typeof mark.at !== 'string') continue;
    cleaned[key] = {
      status: mark.status,
      at: mark.at,
      merchant: typeof mark.merchant === 'string' ? mark.merchant : key,
      yearlyCost: Number.isFinite(mark.yearlyCost) ? mark.yearlyCost : 0,
      price: Number.isFinite(mark.price) ? mark.price : 0, // one charge when decided; 0 = unknown (an older mark)
    };
  }
  return cleaned;
}

/** Your list of comparisons, or null for the built-in one. Each needs a name and a price above zero. */
function cleanComparisons(comparisons) {
  if (!Array.isArray(comparisons)) return null;
  return comparisons
    .filter((item) => item && typeof item.name === 'string' && item.name.trim() && Number(item.price) > 0)
    .map((item) => ({ name: item.name.trim(), price: roundToCents(Number(item.price)) }))
    .slice(0, MOST_COMPARISONS);
}

/** Whatever was found in a file (or null) as settings that are safe to use. (Exported for the tests.) */
export function cleanSettings(found) {
  if (!found || typeof found !== 'object') return emptySettings();
  return {
    budgets: cleanBudgets(found.budgets),
    dismissed: Array.isArray(found.dismissed) ? found.dismissed.filter((entry) => typeof entry === 'string') : [],
    savedSearches: cleanSavedSearches(found.savedSearches),
    subscriptionMarks: cleanSubscriptionMarks(found.subscriptionMarks),
    comparisons: cleanComparisons(found.comparisons),
    // Anything but a plain true means "set apart". Left undefined when the file has no such key, so a merge can tell.
    housingIsRegular: typeof found.housingIsRegular === 'boolean' ? found.housingIsRegular : undefined,
  };
}

/* -------------------------------------------------------------------------- */
/* Changing settings: the pure part                                           */
/* -------------------------------------------------------------------------- */

// Dismissed entries are an item's id ("surge:2026-10:Entertainment") and, for each purchase it
// covered, that id and the purchase's id joined by "|" (see ui/dismissals.js). Restoring an item
// removes both kinds.
const COVERS = '|';

/** The dismissed list minus one item: its id and the purchases remembered with it. */
function withoutItem(dismissed, id) {
  return dismissed.filter((entry) => entry !== id && !entry.startsWith(`${id}${COVERS}`));
}

/**
 * Applies one change to some settings and answers the new settings. Never changes the settings it is
 * given. Changes are written so that replaying one twice gives the same result as once, because a
 * change can be replayed onto a newer copy of the settings from Drive.
 *
 *   { type: 'set-budgets', budgets }          replaces all budgets
 *   { type: 'dismiss', entries: [...] }       marks items as fine (newest last)
 *   { type: 'restore', id }                   shows a dismissed item again
 *   { type: 'save-search', name, query }      saves a search, replacing one with the same query or name
 *   { type: 'delete-search', name | index }   deletes a saved search (by name when given, else position)
 *   { type: 'mark-subscription', key, mark }  remembers your decision about a subscription; mark null forgets it
 *   { type: 'set-comparisons', comparisons }  replaces your list of comparisons; null goes back to the built-in one
 *   { type: 'set-housing-regular', value }    true: count housing as regular spending; false: set it apart
 */
export function applySettingsChange(settings, change) {
  switch (change?.type) {
    case 'set-budgets':
      return { ...settings, budgets: cleanBudgets(change.budgets) };

    case 'dismiss': {
      const entries = (change.entries || []).filter((entry) => typeof entry === 'string');
      const kept = settings.dismissed.filter((entry) => !entries.includes(entry));
      return { ...settings, dismissed: [...kept, ...entries].slice(-MOST_DISMISSED_REMEMBERED) };
    }

    case 'restore':
      return { ...settings, dismissed: withoutItem(settings.dismissed, change.id) };

    case 'save-search': {
      if (!change.name || !change.query) return settings;
      const others = settings.savedSearches.filter((saved) => saved.query !== change.query && saved.name.toLowerCase() !== change.name.toLowerCase());
      return { ...settings, savedSearches: [...others, { name: change.name, query: change.query }].slice(-MOST_SAVED_SEARCHES) };
    }

    case 'delete-search': {
      const remaining = typeof change.name === 'string'
        ? settings.savedSearches.filter((saved) => saved.name !== change.name)
        : settings.savedSearches.filter((saved, position) => position !== change.index);
      return { ...settings, savedSearches: remaining };
    }

    case 'mark-subscription': {
      if (typeof change.key !== 'string' || !change.key) return settings;
      const { [change.key]: previousMark, ...otherMarks } = settings.subscriptionMarks;
      const marks = change.mark ? { ...otherMarks, [change.key]: change.mark } : otherMarks;
      return { ...settings, subscriptionMarks: cleanSubscriptionMarks(marks) };
    }

    case 'set-comparisons':
      return { ...settings, comparisons: cleanComparisons(change.comparisons) };

    case 'set-housing-regular':
      return { ...settings, housingIsRegular: change.value === true };

    default:
      return settings; // a change from a newer FinTrack that this one doesn't know about
  }
}

/** Replays a list of changes, oldest first, onto some settings. */
function applyChanges(settings, changes) {
  return changes.reduce(applySettingsChange, settings);
}

/**
 * Combines two copies of the settings file (when a failed upload left two in Drive). The newer one
 * wins for budgets, comparisons and the housing switch (a copy written before the switch existed doesn't have it, so the older value stays); dismissed items, saved searches and subscription decisions from both are kept.
 */
export function mergeSettings(older, newer) {
  const keptFromOlder = older.savedSearches.filter((saved) => !newer.savedSearches.some((other) => other.name === saved.name || other.query === saved.query));
  return {
    budgets: newer.budgets,
    dismissed: [...older.dismissed.filter((entry) => !newer.dismissed.includes(entry)), ...newer.dismissed],
    savedSearches: [...keptFromOlder, ...newer.savedSearches],
    subscriptionMarks: { ...older.subscriptionMarks, ...newer.subscriptionMarks },
    comparisons: newer.comparisons ?? older.comparisons,
    housingIsRegular: newer.housingIsRegular ?? older.housingIsRegular,
  };
}

/* -------------------------------------------------------------------------- */
/* What's saved on this device                                                */
/* -------------------------------------------------------------------------- */

/**
 * Where a queue is kept on this device. Your Drive data and the demo each have their own; the demo's
 * never leaves this device. Anything else (a test folder opened with ?local=) gets null: its changes
 * are kept in memory only, so they can never end up in your real settings in Drive.
 */
function queueKeyFor(source) {
  if (source === 'drive') return STORAGE_KEYS.unsentSettings;
  if (source === 'demo') return STORAGE_KEYS.demoSettings;
  return null;
}

let queueKeptInMemory = []; // the queue for a test folder (see queueKeyFor)

function readQueue(source) {
  const key = queueKeyFor(source);
  const stored = key ? localStore.read(key, []) : queueKeptInMemory;
  return Array.isArray(stored) ? stored : [];
}

function writeQueue(source, changes) {
  const key = queueKeyFor(source);
  if (!key) queueKeptInMemory = changes;
  else if (changes.length) localStore.write(key, changes);
  else localStore.remove(key);
}

/**
 * Before settings lived in Drive, saved searches and dismissed items lived in this browser only.
 * Once, when a real Drive database is shown, they are turned into queued changes, so they are
 * merged into the Drive file the first time it is sent. Nothing is lost if saving isn't allowed
 * yet: the queue keeps them and they show up immediately.
 */
function moveOlderListsIntoQueue() {
  if (localStore.read(STORAGE_KEYS.settingsMigrated)) return;

  const oldSearches = cleanSavedSearches(localStore.read(STORAGE_KEYS.savedFilters, []));
  const oldDismissed = localStore.read(STORAGE_KEYS.dismissedInsights, []);

  const changes = oldSearches.map((saved) => ({ type: 'save-search', name: saved.name, query: saved.query }));
  if (Array.isArray(oldDismissed) && oldDismissed.length) changes.push({ type: 'dismiss', entries: oldDismissed });

  // Queue them first, then mark it done, so a failure in between repeats the move instead of losing it.
  if (changes.length) writeQueue('drive', [...readQueue('drive'), ...changes]);
  localStore.write(STORAGE_KEYS.settingsMigrated, true);
  localStore.remove(STORAGE_KEYS.savedFilters);
  localStore.remove(STORAGE_KEYS.dismissedInsights);
}

/* -------------------------------------------------------------------------- */
/* Reading settings                                                           */
/* -------------------------------------------------------------------------- */

/** The effective settings for a raw database: what Drive has, with this device's unsent changes on top. */
export function settingsFor(raw) {
  const cleaned = cleanSettings(raw?.appSettings);
  const base = { ...cleaned, housingIsRegular: cleaned.housingIsRegular === true };
  return applyChanges(base, readQueue(raw?.source));
}

// The database currently on screen, and its effective settings. app.js calls useSettingsFor() every time
// it (re)builds, so the rest of the app can simply ask currentSettings().
let loadedRaw = null;
let effectiveSettings = emptySettings();

/** Makes `raw` the database whose settings currentSettings() answers with. Call it whenever data is shown. */
export function useSettingsFor(raw) {
  if (raw?.source === 'drive') moveOlderListsIntoQueue();
  loadedRaw = raw;
  effectiveSettings = settingsFor(raw);
}

/** The effective settings for the database on screen: { budgets, dismissed, savedSearches, subscriptionMarks, comparisons, housingIsRegular }. */
export function currentSettings() {
  return effectiveSettings;
}

/* -------------------------------------------------------------------------- */
/* Changing settings                                                          */
/* -------------------------------------------------------------------------- */

/**
 * Applies one change (see applySettingsChange for the kinds) on this device at once, and starts
 * sending it to Drive if FinTrack is allowed to. The screen updates straight away; sending goes on
 * quietly in the background.
 */
export function changeSettings(change) {
  const source = loadedRaw?.source;
  writeQueue(source, [...readQueue(source), change]);
  effectiveSettings = applySettingsChange(effectiveSettings, change);

  if (loadedRaw) sendUnsentSettings(loadedRaw);
}

/* -------------------------------------------------------------------------- */
/* Sending to Drive                                                           */
/* -------------------------------------------------------------------------- */

// Sends take turns, so a change made while one is under way waits for it instead of racing it.
let sendingQueue = Promise.resolve();

/**
 * Sends the settings changes waiting on this device to Drive. Answers true when something was sent.
 * Never throws: when it can't send (offline, no permission yet), the changes stay queued for next time.
 */
export function sendUnsentSettings(raw) {
  const thisSend = sendingQueue.then(() => sendQueuedChanges(raw)).catch((problem) => {
    console.warn('FinTrack: could not save settings', problem);
    return false;
  });
  sendingQueue = thisSend;
  return thisSend;
}

async function sendQueuedChanges(raw) {
  if (raw?.source !== 'drive' || !raw.folderId || !hasWriteAccess()) return false;

  const queued = readQueue('drive');
  if (!queued.length) return false;

  // Start from what Drive has right now, not from the copy loaded earlier, so a change made on
  // another device in the meantime is kept.
  const { files, settings: fromDrive, extraFields } = await readSettingsFilesFromDrive(raw.folderId);
  const newSettings = applyChanges(fromDrive, queued);
  const uploaded = { ...extraFields, schema: SCHEMA_VERSION, updated: new Date().toISOString(), ...newSettings };
  const text = JSON.stringify(uploaded, null, 2);

  const fileToUpdate = files[files.length - 1]; // the newest
  if (fileToUpdate) {
    await updateFileText(fileToUpdate.id, text, 'application/json');
  } else {
    const created = await createTextFile({
      name: SETTINGS_FILE_NAME,
      parentId: raw.folderId,
      text,
      mimeType: 'application/json',
      appProperties: { fintrack: SETTINGS_FILE_KIND },
    });
    files.push(created);
  }

  // Only now that the upload worked: forget what was sent (anything queued meanwhile stays), and use the new copy.
  writeQueue('drive', readQueue('drive').slice(queued.length));

  // A sync may have replaced the data on screen while this was uploading, with a copy of the settings
  // file from before this upload. So the new settings go to the data on screen too, not only to the
  // data this send started with. The whole file is kept, "updated" included: that's how app.js tells,
  // when a sync brings a copy, which one is newer.
  const fileId = files[files.length - 1].id;
  for (const target of new Set([raw, loadedRaw])) {
    if (target?.source !== 'drive') continue;
    const isOlderThanThisUpload = String(target.appSettings?.updated || '') <= uploaded.updated;
    if (isOlderThanThisUpload) {
      target.appSettings = uploaded;
      target.appSettingsFileId = fileId;
    }
  }
  if (loadedRaw) effectiveSettings = settingsFor(loadedRaw);

  // So the app opens offline with these settings too. Always the data on screen: an older copy saved
  // over it would bring back yesterday's transactions.
  await updateSavedCopy(loadedRaw);
  await trashOlderCopies(files.slice(0, -1));
  return true;
}

/**
 * The settings as Drive has them now. Normally one file. If a failed upload once left two, they are
 * combined (and the older one is trashed after the next successful send). Answers
 * { files, settings, extraFields }: the files oldest first; extraFields are any other values in the
 * newest file, which are written back untouched.
 */
async function readSettingsFilesFromDrive(databaseFolderId) {
  const files = await listAppFiles(databaseFolderId, SETTINGS_FILE_KIND);

  let settings = emptySettings();
  let extraFields = {};
  for (const file of files) {
    // A failed download (offline…) throws on purpose: better to send nothing than to overwrite a file we couldn't read.
    const fileText = await downloadText(file.id);
    let found;
    try {
      found = JSON.parse(fileText);
    } catch {
      continue; // damaged content: the next send overwrites it with good content
    }
    settings = mergeSettings(settings, cleanSettings(found));
    extraFields = { ...found };
    for (const knownField of ['schema', 'updated', 'budgets', 'dismissed', 'savedSearches', 'subscriptionMarks', 'comparisons', 'housingIsRegular']) delete extraFields[knownField];
  }
  return { files, settings, extraFields };
}

/** Trashes the older duplicate copies of the settings file (the app created them, so it may). */
async function trashOlderCopies(olderFiles) {
  for (const file of olderFiles) {
    try {
      await trashFile(file.id);
    } catch (problem) {
      console.warn('FinTrack: could not tidy an old settings file', problem);
    }
  }
}

/* -------------------------------------------------------------------------- */
/* Allowing FinTrack to save                                                  */
/* -------------------------------------------------------------------------- */

/** What the permission lets FinTrack do, and not do, in the sheet that asks for it. */
function allowSavingSheetHtml(isDemo) {
  const intro = isDemo
    ? '<p>This is the demo, so nothing you change here is saved to Google Drive. Changes and budgets stay on this device and are forgotten when you leave the demo.</p>'
    : '<p>To save a change you make here, such as a new category or a budget, FinTrack needs your OK to write to your Google Drive. Google will ask you to confirm.</p>';

  const details = `
      <div class="saving-lists">
        <div><h4>It can</h4><ul>
          <li>Create files in your FinTrack folder, one for each change you make</li>
          <li>Change or delete only those files, to undo a change or update your budgets</li>
        </ul></div>
        <div><h4>It can’t</h4><ul>
          <li>See anything in your Drive that it didn’t already see</li>
          <li>Change your database. Your changes are applied by the nightly sync</li>
        </ul></div>
      </div>
      <p class="small-print">You can take this back any time at myaccount.google.com/permissions.</p>`;

  const buttons = isDemo
    ? '<button class="btn" data-action="close-sheet">Got it</button>'
    : '<button class="btn primary" data-action="allow-saving-confirm">Allow saving</button> <button class="btn ghost" data-action="close-sheet">Not now</button>';

  return `
    <div class="sheet-head"><span class="pill">Saving changes</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <h3 class="saving-title">Let FinTrack save your changes</h3>
      ${intro}
      ${isDemo ? '' : details}
      <div class="saving-buttons">${buttons}</div>
    </div>`;
}

/**
 * The buttons of the "allow saving" sheet, for app.js to add to its action map.
 * `app` is the small set of things app.js lets modules use (database, raw, rebuild…).
 */
export function settingsActions(app) {
  return {
    // The Accounts switch "Count housing as regular spending": every page is rebuilt, so all of them change at once.
    'toggle-housing-regular': () => {
      const housingIsRegular = !currentSettings().housingIsRegular;
      changeSettings({ type: 'set-housing-regular', value: housingIsRegular });
      app.rebuild();
      app.showToast(housingIsRegular ? 'Housing now counts as regular spending' : 'Housing is shown beside your spending');
    },

    'allow-saving': () => {
      openSheet(allowSavingSheetHtml(app.database?.source === 'demo'));
    },

    'allow-saving-confirm': async (button) => {
      button.disabled = true;
      let allowed;
      try {
        // Straight from the click, as browsers insist for the Google window to open.
        allowed = await requestWriteAccess();
      } catch (problem) {
        button.disabled = false;
        showToast(problem?.message || 'Could not ask Google. Try again.');
        return;
      }

      closeTransactionSheet();
      if (!allowed) {
        showToast('Saving wasn’t allowed. You can try again from Accounts.');
        return;
      }

      showToast('Saving is on');
      // Anything made earlier and kept on this device can go now.
      if (app.raw?.source === 'drive') {
        await sendUnsentChanges(app.raw);
        await sendUnsentSettings(app.raw);
      }
      app.rebuild();
    },
  };
}
