// Changes and notes the nightly sync couldn't apply.
//
// For every inbox file it handles, the nightly sync writes an entry in meta.processed:
//   { file: '<Drive file id>', name: '<file name>', type: 'app_change' | 'override' | …, at, result }
// where result is "applied" or "couldn't apply: <the line> (<why>)". Older entries may hold other free
// text, so anything that doesn't start with "couldn't apply" counts as applied.
//
// Review shows each refusal in a "Couldn't apply" card with Redo and Dismiss. To say what a change or
// note was, and to be able to redo it, this device remembers what it sent (keyed by the file's Drive id).
// A refusal for a file this device doesn't remember (sent from another device, or dropped in the folder
// by hand) still shows, named after its file, but it has no Redo.
//
// Dismissing is remembered on this device only.

import { formatShortDate } from '../core/format.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { saveChange } from './changes.js';
import { notesFor, openNoteSheetWithText } from './notes.js';

const FAILURE_PREFIX = 'couldn\'t apply';
const TYPES_FROM_THE_APP_OR_A_NOTE = ['app_change', 'override'];
const MOST_ITEMS_REMEMBERED = 100;
const MOST_DISMISSALS_REMEMBERED = 200;
const DAYS_A_REFUSAL_STAYS = 14; // counted back from the sync that wrote the data, so the demo keeps its example
const LONGEST_NOTE_QUOTED = 60;
const DAY_MS = 24 * 60 * 60 * 1000;

/* -------------------------------------------------------------------------- */
/* What this device sent                                                      */
/* -------------------------------------------------------------------------- */

function readList(key) {
  const stored = localStore.read(key, []);
  return Array.isArray(stored) ? stored : [];
}

/** "Campus Burrito, Oct 16 → Groceries": what a change did to one transaction, or to a merchant. */
function describeEditForRedo(edit, transactionsById) {
  const answer = {
    category: edit.category,
    'merchant-category': edit.category,
    note: edit.note ? 'new note' : 'note cleared',
    'looks-right': 'looks right',
  }[edit.type];

  if (edit.type === 'merchant-category') return `Always ${edit.merchant} → ${answer}`;
  const transaction = transactionsById.get(edit.transactionId);
  if (!transaction) return `A transaction → ${answer}`;
  return `${transaction.merchant}, ${formatShortDate(transaction.date)} → ${answer}`;
}

function titleOfChange(change, raw) {
  const transactionsById = new Map(raw.txns.map((transaction) => [transaction.id, transaction]));
  return change.edits.map((edit) => describeEditForRedo(edit, transactionsById)).join('; ');
}

/** The first line of a note, shortened, to say which note it was. */
function titleOfNote(text) {
  const firstLine = text.trim().split('\n')[0];
  return firstLine.length <= LONGEST_NOTE_QUOTED ? firstLine : `${firstLine.slice(0, LONGEST_NOTE_QUOTED - 1)}…`;
}

/**
 * Remembers the changes and notes of this Drive data that are in the FinTrack folder, waiting for
 * tonight's sync. Called whenever data is shown, so by the time one is processed it is already known here.
 */
export function rememberWhatWasSent(raw) {
  if (raw.source !== 'drive') return;

  const remembered = readList(STORAGE_KEYS.sentItems);
  const knownFileIds = new Set(remembered.map((item) => item.fileId));
  const added = [];

  for (const pending of raw.pendingChanges || []) {
    if (!pending.fileId || knownFileIds.has(pending.fileId)) continue;
    added.push({ fileId: pending.fileId, kind: 'change', change: pending.change, title: titleOfChange(pending.change, raw) });
  }
  for (const note of notesFor(raw.source)) {
    if (!note.fileId || knownFileIds.has(note.fileId)) continue;
    added.push({ fileId: note.fileId, kind: 'note', text: note.text, title: titleOfNote(note.text) });
  }

  if (added.length) localStore.write(STORAGE_KEYS.sentItems, [...remembered, ...added].slice(-MOST_ITEMS_REMEMBERED));
}

/** Forgets everything remembered here (signing out: it belongs to the account you're leaving). */
export function forgetSentItems() {
  localStore.remove(STORAGE_KEYS.sentItems);
  localStore.remove(STORAGE_KEYS.dismissedFailures);
}

/* -------------------------------------------------------------------------- */
/* What was refused                                                           */
/* -------------------------------------------------------------------------- */

const isRefusal = (processedFile) => processedFile.result.trim().toLowerCase().startsWith(FAILURE_PREFIX);

/** The reason out of "couldn't apply: <the line> (<why>)": the last bracketed part, or everything after the colon. */
function reasonFrom(result) {
  const afterColon = result.replace(/^[^:]*:\s*/, '').trim();
  const bracketed = afterColon.match(/\(([^()]*)\)\s*$/);
  return bracketed ? bracketed[1] : afterColon;
}

/** "FinTrack app - Oct 16 Campus Burrito.txt" → "Oct 16 Campus Burrito". */
function nameWithoutDecoration(fileName) {
  return fileName.replace(/^FinTrack app - /, '').replace(/\.txt$/, '');
}

/**
 * The refusals to show on Review, newest first:
 *   [{ fileId, title, reason, kind: 'change' | 'note' | 'unknown', change, text }]
 * `change` and `text` are there for the ones this device remembers, which can be redone.
 */
export function failedEdits(database) {
  const remembered = new Map(readList(STORAGE_KEYS.sentItems).map((item) => [item.fileId, item]));
  const dismissed = new Set(readList(STORAGE_KEYS.dismissedFailures));
  const oldestAllowed = new Date(database.lastSyncAt).getTime() - DAYS_A_REFUSAL_STAYS * DAY_MS;

  const items = [];
  for (const processedFile of database.processed || []) {
    if (!isRefusal(processedFile) || !processedFile.fileId || dismissed.has(processedFile.fileId)) continue;
    const processedAt = new Date(processedFile.at).getTime();
    if (Number.isFinite(processedAt) && processedAt < oldestAllowed) continue;

    const known = remembered.get(processedFile.fileId);
    if (!known && !TYPES_FROM_THE_APP_OR_A_NOTE.includes(processedFile.type)) continue;

    items.push({
      fileId: processedFile.fileId,
      title: known?.title || nameWithoutDecoration(processedFile.name) || 'A change',
      reason: reasonFrom(processedFile.result),
      kind: known?.kind || 'unknown',
      change: known?.change || null,
      text: known?.text || '',
      at: processedFile.at,
    });
  }
  return items.sort((a, b) => (a.at < b.at ? 1 : -1));
}

/** Hides one refusal on this device. */
function dismissFailure(fileId) {
  const dismissed = readList(STORAGE_KEYS.dismissedFailures);
  if (dismissed.includes(fileId)) return;
  localStore.write(STORAGE_KEYS.dismissedFailures, [...dismissed, fileId].slice(-MOST_DISMISSALS_REMEMBERED));
}

/* -------------------------------------------------------------------------- */
/* Buttons                                                                    */
/* -------------------------------------------------------------------------- */

/** What the buttons do. They go in app.js's ACTIONS. */
export function failedEditActions(app) {
  return {
    // Redo queues the same change again; for a note it opens Write a note with the text filled in. Either
    // way the old card goes away, because it has been answered.
    'redo-failed': async (button) => {
      const item = failedEdits(app.database).find((failed) => failed.fileId === button.dataset.fileId);
      if (!item) return;

      if (item.kind === 'note') {
        dismissFailure(item.fileId);
        app.rebuild();
        openNoteSheetWithText(item.text);
        return;
      }
      if (item.kind === 'change' && await saveChange({ edits: item.change.edits }, app)) {
        dismissFailure(item.fileId);
        app.rebuild();
      }
    },

    'dismiss-failed': (button) => {
      dismissFailure(button.dataset.fileId);
      app.rebuild();
    },
  };
}
