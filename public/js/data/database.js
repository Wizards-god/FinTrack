// Loading the database: from Google Drive, from the built-in demo, or from a local folder (for testing).
// The last copy fetched from Drive is kept on this device so the app opens instantly next time,
// even offline. It lives in IndexedDB (data/offline-store.js), which has room for a big database;
// localStorage (about 5 MB) is only the fallback for browsers where IndexedDB doesn't work.
//
// The database is one meta.json (accounts, categories, rules, the sync log…) plus one file of
// transactions per month: txns-2026-08.json, txns-2026-09.json, …
//
// Next to it, two things the app itself wrote travel with the raw database (so the offline copy has
// them too): app-settings.json (budgets, items marked as fine, saved searches: data/settings.js) and
// the change files still waiting in the inbox for tonight's sync (data/changes.js).

import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentAccessToken, SignInNeeded } from '../google/auth.js';
import { downloadJson, findDatabaseFolder, findInboxFolder, listAppFiles, listDatabaseFiles } from '../google/drive.js';
import { problemsWithDownload } from './download-check.js';
import { clearSavedCopy, readSavedCopy, writeSavedCopy } from './offline-store.js';

const MONTH_FILE_NAME = /^txns-(\d{4}-\d{2})\.json$/;
const SETTINGS_FILE_NAME = 'app-settings.json';

// How many times the saved copy has been deleted on this device (signing out). A download that started
// before a deletion must not save itself afterwards, or the data would come back right after you signed out.
let deletionsSoFar = 0;

/** Where the data came from last time: 'drive', 'demo', or null. */
export function lastDataSource() {
  return localStore.read(STORAGE_KEYS.dataSource);
}

/** Joins meta.json with the month files into one raw database. A transaction id seen twice is only counted once. */
function assembleRawDatabase(meta, monthFiles, source, extra = {}) {
  if (!meta || meta.schema !== 1) throw new Error('meta.json is missing or has an unknown schema version.');

  const transactions = [];
  const seenIds = new Set();
  for (const monthFile of monthFiles) {
    for (const transaction of monthFile.txns || []) {
      if (!transaction || !transaction.id || seenIds.has(transaction.id)) continue;
      seenIds.add(transaction.id);
      transactions.push(transaction);
    }
  }
  return { meta, txns: transactions, source, fetchedAt: new Date().toISOString(), ...extra };
}

/**
 * Thrown when a download from Drive fails its checks (data/download-check.js). It carries the copy saved
 * on this device (or null when there is none), which is what should stay on screen instead.
 */
export class IncompleteDownload extends Error {
  constructor(problems, savedCopy) {
    super(`Tonight's data looks incomplete: ${problems.join('; ')}`);
    this.name = 'IncompleteDownload';
    this.savedCopy = savedCopy;
  }
}

/**
 * Downloads the database from Drive and keeps a copy on this device. Answers null when you signed out
 * while it was downloading: then nothing is saved or shown. Throws IncompleteDownload when the files
 * don't add up; the saved copy is left exactly as it was.
 */
export async function loadFromDrive() {
  if (!currentAccessToken()) throw new SignInNeeded();
  const deletionsAtStart = deletionsSoFar;

  const folderId = await findDatabaseFolder();
  const files = await listDatabaseFiles(folderId);
  const metaFile = files.get('meta.json');
  if (!metaFile) throw new Error('No meta.json in FinTrack/Database yet. The nightly sync creates it.');

  const monthFiles = [...files.values()].filter((file) => MONTH_FILE_NAME.test(file.name));
  const [meta, ...months] = await Promise.all([downloadJson(metaFile.id), ...monthFiles.map((file) => downloadJson(file.id))]);

  // Before anything is replaced: do the files add up? If not, the saved copy stays.
  const problems = problemsWithDownload(meta, monthFiles.map((file, index) => ({ name: file.name, data: months[index] })));
  if (problems.length) {
    console.warn('FinTrack: the download looks incomplete', problems);
    throw new IncompleteDownload(problems, await loadSavedDatabase());
  }

  const [appSettings, pendingChanges] = await Promise.all([
    loadAppSettings(files.get(SETTINGS_FILE_NAME)),
    loadPendingChanges(folderId),
  ]);
  const raw = assembleRawDatabase(meta, months, 'drive', {
    folderId,
    appSettings: appSettings.settings,
    appSettingsFileId: appSettings.fileId,
    pendingChanges,
  });

  // You signed out while the files were coming down: throw them away instead of saving or showing them.
  if (deletionsSoFar !== deletionsAtStart) return null;

  // Written before the wait below, so nothing can happen between the check above and this write.
  localStore.write(STORAGE_KEYS.dataSource, 'drive');
  await saveCopyOnThisDevice(raw);
  return raw;
}

/**
 * The settings the app saved in Drive (app-settings.json), given the file found by name, if any.
 * Answers { settings, fileId }. A missing or unreadable file is not a reason to fail the whole load.
 */
async function loadAppSettings(settingsFile) {
  if (!settingsFile) return { settings: null, fileId: null };
  try {
    return { settings: await downloadJson(settingsFile.id), fileId: settingsFile.id };
  } catch (problem) {
    console.warn('FinTrack: could not read app-settings.json', problem);
    return { settings: null, fileId: settingsFile.id };
  }
}

/**
 * The changes made in the app that the nightly sync hasn't applied yet: the change files still in the
 * FinTrack folder. Each file's description holds the change itself, so nothing needs downloading.
 * Answers [{ fileId, createdTime, change }], skipping files whose description can't be read.
 */
async function loadPendingChanges(databaseFolderId) {
  try {
    const inboxFolderId = await findInboxFolder(databaseFolderId);
    const changeFiles = await listAppFiles(inboxFolderId, 'change');

    const pendingChanges = [];
    for (const file of changeFiles) {
      try {
        const change = JSON.parse(file.description);
        if (change && Array.isArray(change.edits)) pendingChanges.push({ fileId: file.id, createdTime: file.createdTime, change });
      } catch {
        // Not one of our change files, or damaged. Leave it alone.
      }
    }
    return pendingChanges;
  } catch (problem) {
    // Pending changes are a nicety: without them the data is still right, just without the not-yet-applied edits.
    console.warn('FinTrack: could not list pending changes', problem);
    return [];
  }
}

/**
 * Saves `raw` again as this device's copy, after the app changed it without a new download: a change
 * or a settings update it just sent to Drive, or an Undo. Without this, opening the app offline would
 * show the copy from before. Only for Drive data you're still signed in to: signing out forgets the
 * data source first (forgetSavedDatabase), so a send that finishes late can't bring the copy back.
 */
export async function updateSavedCopy(raw) {
  if (raw?.source !== 'drive' || lastDataSource() !== 'drive') return;
  await saveCopyOnThisDevice(raw);
}

/**
 * Keeps the copy just fetched from Drive for next time: in IndexedDB if possible, otherwise in
 * localStorage (which works as long as the database fits in its ~5 MB).
 */
async function saveCopyOnThisDevice(raw) {
  const savedInIndexedDb = await writeSavedCopy(raw);
  if (savedInIndexedDb) {
    // A copy left in localStorage (by an older FinTrack, or by an earlier fallback) is out of date now,
    // and an unfinished delete from an earlier sign-out no longer matters: the old copy was replaced.
    localStore.remove(STORAGE_KEYS.savedDatabase);
    localStore.remove(STORAGE_KEYS.deletePending);
    return;
  }

  // IndexedDB is blocked or full. Also delete any older copy still in it, because loadSavedDatabase()
  // looks in IndexedDB first and would pick that up instead of this newer one.
  if (await clearSavedCopy()) localStore.remove(STORAGE_KEYS.deletePending);
  localStore.write(STORAGE_KEYS.savedDatabase, raw);
}

async function fetchJson(url, errorIfMissing) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(errorIfMissing);
  return response.json();
}

/** Loads meta.json and the month files it lists from a folder on this website. */
async function loadFromWebFolder(folderUrl, source, describeMissingFile) {
  const meta = await fetchJson(new URL('meta.json', folderUrl), describeMissingFile('meta.json'));
  const monthFileNames = (meta.months || []).map((month) => `txns-${month}.json`);
  const months = await Promise.all(monthFileNames.map((name) => fetchJson(new URL(name, folderUrl), describeMissingFile(name))));
  return assembleRawDatabase(meta, months, source);
}

/** The made-up data in /demo, for trying the app without connecting anything. */
export async function loadDemo() {
  const demoFolder = new URL('../../demo/', import.meta.url);
  const raw = await loadFromWebFolder(demoFolder, 'demo', (name) => `demo/${name} missing`);

  // The demo has a few sample budgets, and nothing waiting for a sync. Missing sample settings are no reason to fail.
  raw.appSettings = await fetchJson(new URL('app-settings.json', demoFolder), 'demo/app-settings.json missing').catch(() => null);
  raw.appSettingsFileId = null;
  raw.pendingChanges = [];

  // Remember "demo" for the next start only when there's no real copy on this device to show.
  // Otherwise one look at /?demo would hide your real data (and the offline use and notifications
  // that depend on it) on every later start.
  if (!(await loadSavedDatabase())) localStore.write(STORAGE_KEYS.dataSource, 'demo');
  return raw;
}

/** Leaving the demo forgets the "demo" marker only. A real saved copy stays on this device. */
export function forgetDemoMode() {
  if (lastDataSource() === 'demo') localStore.remove(STORAGE_KEYS.dataSource);
}

/** For testing: a database folder served next to the app, opened with ?local=folder/ */
export async function loadFromLocalFolder(path) {
  const folderUrl = new URL(path.endsWith('/') ? path : `${path}/`, location.href);
  return loadFromWebFolder(folderUrl, 'local', (name) => `${name} missing`);
}

/** True when a saved copy has what buildDatabase() needs: meta.json and a list of transactions. */
function looksIntact(saved) {
  return Boolean(saved && saved.meta && Array.isArray(saved.txns));
}

/**
 * The copy saved from the last Drive sync, if there is one and it looks intact; otherwise null.
 * Async, because IndexedDB only answers asynchronously: `const saved = await loadSavedDatabase();`
 *
 * It looks in IndexedDB first. Older versions of FinTrack saved the copy in localStorage instead;
 * when one of those turns up, it's moved into IndexedDB, and the localStorage copy is removed only
 * once that has worked, so it's never lost.
 */
export async function loadSavedDatabase() {
  // You signed out earlier but the delete didn't go through (IndexedDB couldn't be reached). Finish it
  // first, and show nothing from the old copy until it's really gone.
  if (localStore.read(STORAGE_KEYS.deletePending)) {
    const copyIsGone = await clearSavedCopy();
    if (!copyIsGone) return null;
    localStore.remove(STORAGE_KEYS.deletePending);
  }

  const fromIndexedDb = await readSavedCopy();
  if (looksIntact(fromIndexedDb)) return fromIndexedDb;

  const fromLocalStorage = localStore.read(STORAGE_KEYS.savedDatabase);
  if (!looksIntact(fromLocalStorage)) return null;

  const movedToIndexedDb = await writeSavedCopy(fromLocalStorage);
  if (movedToIndexedDb) localStore.remove(STORAGE_KEYS.savedDatabase);
  return fromLocalStorage;
}

/**
 * Deletes the saved copy from this device (signing out), wherever it was kept. Answers true once it's
 * really gone. When IndexedDB can't be reached right now, it answers false and leaves a note, so the
 * next start finishes the delete before showing anything (see loadSavedDatabase).
 */
export async function forgetSavedDatabase() {
  deletionsSoFar += 1; // first, so any download still under way knows not to save itself (see loadFromDrive)
  localStore.remove(STORAGE_KEYS.savedDatabase);
  localStore.remove(STORAGE_KEYS.dataSource);

  localStore.write(STORAGE_KEYS.deletePending, true);
  const copyIsGone = await clearSavedCopy();
  if (copyIsGone) localStore.remove(STORAGE_KEYS.deletePending);
  return copyIsGone;
}
