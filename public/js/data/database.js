// Loading the database: from Google Drive, from the built-in demo, or from a local folder (for testing).
// The last copy fetched from Drive is kept in this browser so the app opens instantly next time,
// even offline.
//
// The database is one meta.json (accounts, categories, rules, the sync log…) plus one file of
// transactions per month: txns-2026-08.json, txns-2026-09.json, …

import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentAccessToken, SignInNeeded } from '../google/auth.js';
import { downloadJson, findDatabaseFolder, listDatabaseFiles } from '../google/drive.js';

const MONTH_FILE_NAME = /^txns-(\d{4}-\d{2})\.json$/;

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

export async function loadFromDrive() {
  if (!currentAccessToken()) throw new SignInNeeded();

  const folderId = await findDatabaseFolder();
  const files = await listDatabaseFiles(folderId);
  const metaFile = files.get('meta.json');
  if (!metaFile) throw new Error('No meta.json in FinTrack/Database yet. The nightly sync creates it.');

  const monthFiles = [...files.values()].filter((file) => MONTH_FILE_NAME.test(file.name));
  const [meta, ...months] = await Promise.all([downloadJson(metaFile.id), ...monthFiles.map((file) => downloadJson(file.id))]);

  const raw = assembleRawDatabase(meta, months, 'drive', { folderId });
  localStore.write(STORAGE_KEYS.savedDatabase, raw);
  localStore.write(STORAGE_KEYS.dataSource, 'drive');
  return raw;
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
  localStore.write(STORAGE_KEYS.dataSource, 'demo');
  return raw;
}

/** For testing: a database folder served next to the app, opened with ?local=folder/ */
export async function loadFromLocalFolder(path) {
  const folderUrl = new URL(path.endsWith('/') ? path : `${path}/`, location.href);
  return loadFromWebFolder(folderUrl, 'local', (name) => `${name} missing`);
}

/** The copy saved from the last Drive sync, if it looks intact. */
export function loadSavedDatabase() {
  const saved = localStore.read(STORAGE_KEYS.savedDatabase);
  return saved && saved.meta && Array.isArray(saved.txns) ? saved : null;
}

export function forgetSavedDatabase() {
  localStore.remove(STORAGE_KEYS.savedDatabase);
  localStore.remove(STORAGE_KEYS.dataSource);
}
