// Notes for tonight's sync, written on the Review page.
//
// A note is a few lines in plain English ("The cash deposit on Aug 17 was from home", "Always put
// Walmart under Groceries"). It is saved as a .txt file in the FinTrack folder in Drive, and the next
// nightly Claude run applies every line, the same as a note dropped in that folder by hand (the runbook's
// "Override note"). This is the same note, in the same place and format, that the Android app writes
// (android/.../data/Notes.kt), because the nightly routine reads both the same way:
//   - name:          "Note from website - Nov 17, 9.35 AM.txt" (the app's says "phone"; dots, not colons, so a
//                    downloaded copy opens on Windows). It never starts with "FinTrack app", which is for change files.
//   - folder:        FinTrack (the parent of the Database folder), where the nightly sync looks
//   - mime type:     text/plain, and the content is the note as written
//   - appProperties: { fintrack: 'note' }, and no description (a change file keeps its JSON there)
//
// How a note travels:
//   1. You save it. It is kept on this device first, so writing one never fails, even offline.
//   2. It is sent as soon as FinTrack may save and there's a connection, and again after every sync,
//      until it goes. Once sent it shows as waiting.
//   3. The nightly run applies it and moves the file to FinTrack/Processed. Seeing the file gone from the
//      FinTrack folder is how the Review page knows it was applied, and it forgets the note.
// Undo drops a note that hasn't gone yet, and moves a sent one to Drive's trash.
//
// In the demo nothing is ever sent: notes just stay on this device.
//
// A note as kept on this device: { localId, text, writtenAt: '2026-11-17T09:35:12' (local time), fileId }
// where fileId is '' until the note has been sent.

import { escapeHtml, findElement } from '../core/dom.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentAccessToken, hasWriteAccess } from '../google/auth.js';
import { createTextFile, findInboxFolder, listAppFiles, trashFile, WriteAccessNeeded } from '../google/drive.js';
import { ICONS } from '../icons.js';
import { closeTransactionSheet, openSheet } from '../ui/transaction-sheet.js';
import { makeSureSavingIsAllowed, trashOrTryAgainLater } from './changes.js';

const NOTE_KIND = 'note'; // the value in a note file's appProperties, so FinTrack finds its own notes again
const MOST_TO_TYPE = 4000; // characters; a note is a few lines, this only stops a runaway paste

/** The kinds of line a note can hold, shown in the sheet. The same as the app's. */
const EXAMPLE_LINES = [
  'The cash deposit on Aug 17 was money from home, count it as Family Support',
  'Always put Walmart under Groceries and don\'t ask for a receipt',
  'The campus shop charge on Aug 24 was school supplies (Education)',
];

/* -------------------------------------------------------------------------- */
/* The notes kept on this device                                              */
/* -------------------------------------------------------------------------- */

/**
 * Where the notes are kept. Your Drive data and the demo each have their own, so nothing from the demo
 * can ever be sent to a real Drive. Anything else (a test folder opened with ?local=) gets null: its
 * notes are kept in memory only, until the page is closed.
 */
function storageKeyFor(source) {
  if (source === 'drive') return STORAGE_KEYS.notes;
  if (source === 'demo') return STORAGE_KEYS.demoNotes;
  return null;
}

let notesKeptInMemory = []; // the notes for a test folder (see storageKeyFor)

/** Every note still waiting, oldest first. Anything damaged is dropped. */
export function notesFor(source) {
  const key = storageKeyFor(source);
  const stored = key ? localStore.read(key, []) : notesKeptInMemory;
  if (!Array.isArray(stored)) return [];
  return stored.filter((note) => note && typeof note.localId === 'string' && typeof note.text === 'string');
}

function saveNotes(source, notes) {
  const key = storageKeyFor(source);
  if (!key) notesKeptInMemory = notes;
  else if (notes.length) localStore.write(key, notes);
  else localStore.remove(key);
}

const isSent = (note) => Boolean(note.fileId);

function makeLocalId() {
  return `note-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
}

const twoDigits = (number) => String(number).padStart(2, '0');

/** "2026-11-17T09:35:12": this device's local time, the way the app keeps it. */
function localTimestamp(moment) {
  const day = `${moment.getFullYear()}-${twoDigits(moment.getMonth() + 1)}-${twoDigits(moment.getDate())}`;
  return `${day}T${twoDigits(moment.getHours())}:${twoDigits(moment.getMinutes())}:${twoDigits(moment.getSeconds())}`;
}

/* -------------------------------------------------------------------------- */
/* Words and file names                                                       */
/* -------------------------------------------------------------------------- */

/** "Nov 17", in English whatever the device's language. */
function shortDayText(moment) {
  return moment.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
}

/** "9:35 AM". Some browsers put a narrow no-break space before AM/PM; a plain space reads (and matches) better. */
function clockText(moment) {
  return moment.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' }).replace(/\s/g, ' ');
}

/** "Note from website - Nov 17, 9.35 AM.txt" */
export function noteFileName(writtenAt) {
  const moment = new Date(writtenAt);
  return `Note from website - ${shortDayText(moment)}, ${clockText(moment).replace(':', '.')}.txt`;
}

/** "Nov 17, 9:35 AM": when a note was written, for the list. Empty when the time can't be read. */
export function writtenAtText(writtenAt) {
  const moment = new Date(writtenAt);
  if (Number.isNaN(moment.getTime())) return '';
  return `${shortDayText(moment)}, ${clockText(moment)}`;
}

/** Where a waiting note is, in a few words. */
export function whereTheNoteIs(note, source) {
  if (source === 'demo') return 'Demo: stays on this device';
  if (isSent(note)) return 'In your FinTrack folder · applies tonight';
  return 'On this device · sent at the next sync';
}

/* -------------------------------------------------------------------------- */
/* Sending                                                                    */
/* -------------------------------------------------------------------------- */

// Sends take turns: two at once could upload the same note twice.
let sendingNotes = Promise.resolve(false);

/**
 * Sends every note that hasn't gone yet (when FinTrack may save), then forgets the sent notes that the
 * nightly run has applied (their files have left the FinTrack folder). Never throws; whatever couldn't be
 * done is tried again next time. Resolves true when something changed, so the page should be redrawn.
 */
export function sendUnsentNotes(raw) {
  const thisSend = sendingNotes.then(() => sendAndCheckNotes(raw));
  sendingNotes = thisSend;
  return thisSend;
}

async function sendAndCheckNotes(raw) {
  const source = raw.source;
  let somethingChanged = false;
  try {
    if (source !== 'drive' || !raw.folderId || !currentAccessToken()) return false;
    if (!notesFor(source).length) return false; // nothing to send or check: no need to ask Drive anything

    const inboxFolderId = await findInboxFolder(raw.folderId);

    if (hasWriteAccess()) {
      for (const note of notesFor(source).filter((waiting) => !isSent(waiting))) {
        if (!isStillSaved(source, note.localId)) continue; // undone while earlier ones were uploading

        const file = await createTextFile({
          name: noteFileName(note.writtenAt),
          parentId: inboxFolderId,
          text: note.text,
          mimeType: 'text/plain',
          appProperties: { fintrack: NOTE_KIND },
        });

        // You pressed Undo while this one was uploading. The file is in Drive now, so take it back out,
        // or tonight's sync would apply a note you undid.
        if (!isStillSaved(source, note.localId)) {
          await trashOrTryAgainLater(file.id);
          continue;
        }

        // Saved as sent straight away, so a failure halfway never sends a note twice. The notes are read
        // again because the list may have changed while the upload ran.
        saveNotes(source, notesFor(source).map((saved) => (saved.localId === note.localId ? { ...saved, fileId: file.id } : saved)));
        somethingChanged = true;
      }
    }

    // A sent note that's no longer in the FinTrack folder has been applied and moved to Processed.
    const filesStillThere = new Set((await listAppFiles(inboxFolderId, NOTE_KIND)).map((file) => file.id));
    const savedNotes = notesFor(source);
    const stillWaiting = savedNotes.filter((note) => !isSent(note) || filesStillThere.has(note.fileId));
    if (stillWaiting.length !== savedNotes.length) {
      saveNotes(source, stillWaiting);
      somethingChanged = true;
    }
  } catch (error) {
    // No connection, signed out, or not allowed to save: nothing is lost, it all waits for next time.
    if (!(error instanceof WriteAccessNeeded)) console.warn('Couldn’t send notes yet:', error);
  }
  return somethingChanged;
}

function isStillSaved(source, localId) {
  return notesFor(source).some((note) => note.localId === localId);
}

/* -------------------------------------------------------------------------- */
/* Writing and undoing                                                        */
/* -------------------------------------------------------------------------- */

/**
 * Keeps a note, then sends it if it can be. In the demo it just stays on this device. Must be called
 * straight from a click, because it may have to ask Google for permission to save (and the browser
 * blocks a pop-up that isn't from a click), so everything before that question runs without waiting.
 * Resolves true when the note was kept.
 */
async function saveNote(text, app) {
  const trimmed = String(text || '').trim();
  if (!trimmed) {
    app.showToast('Write something first.');
    return false;
  }

  const source = app.raw.source;
  const notes = notesFor(source);
  notes.push({ localId: makeLocalId(), text: trimmed, writtenAt: localTimestamp(new Date()), fileId: '' });
  saveNotes(source, notes);
  closeTransactionSheet();
  app.rebuild();

  if (source === 'demo') {
    app.showToast('Saved. In the demo, notes stay on this device.');
    return true;
  }
  if (source !== 'drive') {
    app.showToast('Saved on this device.');
    return true;
  }

  if (!(await makeSureSavingIsAllowed(app))) return true; // it waits on this device; the toast said so

  await app.sendWhatsWaiting();
  const stillOnThisDevice = notesFor(source).some((note) => !isSent(note));
  app.showToast(stillOnThisDevice ? 'Saved on this device. It will be sent when you next sync.' : 'Saved. It applies at tonight’s sync.');
  return true;
}

/** Takes a note back: drops it, or moves its file to Drive's trash when it was already sent. */
async function undoNote(localId, app) {
  const source = app.raw.source;
  const note = notesFor(source).find((saved) => saved.localId === localId);
  if (!note) {
    app.rebuild(); // it's already gone (applied, or undone elsewhere); just redraw
    return;
  }

  // One that hasn't gone yet is simply dropped. If a send is uploading it right now, the send notices
  // it's gone and trashes the new file (see sendAndCheckNotes).
  if (isSent(note)) {
    try {
      await trashFile(note.fileId);
    } catch (error) {
      app.showToast(error instanceof WriteAccessNeeded
        ? 'FinTrack needs your OK to save before it can undo this. Allow saving on the Accounts page.'
        : 'Couldn’t undo that. Check your connection and try again.');
      return;
    }
  }

  saveNotes(source, notesFor(source).filter((saved) => saved.localId !== localId));
  app.rebuild();
  app.showToast('Note undone');
}

/** Forgets your account's notes on this device (signing out). Notes already in Drive stay there. */
export function forgetDriveNotes() {
  localStore.remove(STORAGE_KEYS.notes);
}

/** Forgets the demo's notes (leaving the demo). */
export function forgetDemoNotes() {
  localStore.remove(STORAGE_KEYS.demoNotes);
}

/* -------------------------------------------------------------------------- */
/* The sheet                                                                  */
/* -------------------------------------------------------------------------- */

/** The sheet a note is written in: a big text box, examples, and Save. `startingText` fills the box (Redo on a refused note). */
function openNoteSheet(startingText = '') {
  const examples = EXAMPLE_LINES.map((line) => `<div>${escapeHtml(line)}</div>`).join('');
  openSheet(`
    <div class="sheet-head"><span class="pill">Note</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body note-form">
      <h2 class="export-title" id="sheet-title">A note for Claude</h2>
      <p class="export-intro">One instruction per line, in plain English. "Always…" lines become standing rules; everything else is applied once.</p>
      <div class="export-form">
        <label class="form-field"><span class="form-label">Your note</span>
          <textarea class="form-input" id="note-text" rows="5" maxlength="${MOST_TO_TYPE}" placeholder="The $40 Zelle from Jordan on Oct 3 was paying me back for dinner">${escapeHtml(startingText)}</textarea>
        </label>
        <div class="note-line"><b>For example</b>${examples}</div>
        <div class="edit-buttons">
          <button type="button" class="btn primary" data-action="save-note">${ICONS.check}Save</button>
          <button type="button" class="btn" data-action="close-sheet">Cancel</button>
        </div>
      </div>
    </div>`);
  findElement('#note-text')?.focus(); // ready to type
}

/** Opens the Write a note sheet with `text` already in it. */
export function openNoteSheetWithText(text) {
  openNoteSheet(text);
}

/** What the buttons do. They go in app.js's ACTIONS. */
export function noteActions(app) {
  return {
    'write-note': () => openNoteSheet(),
    'save-note': () => saveNote(findElement('#note-text')?.value, app),
    'undo-note': (button) => undoNote(button.dataset.noteId, app),
  };
}
