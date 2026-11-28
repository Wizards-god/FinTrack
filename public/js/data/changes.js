// Changes you make from the app: a transaction's category, its note, "this looks right", and
// "always put this merchant under that category".
//
// How a change travels:
//   1. You save it. It is added to a queue on this device and shows up at once (withPendingChanges
//      lays it over the data, so the new category appears straight away).
//   2. When FinTrack is allowed to save and there's a connection, the queue is sent: each change becomes
//      one small .txt file in your FinTrack folder (the nightly sync's inbox). The file's Drive
//      description also holds the change as JSON, so the app can read it back without downloading anything.
//   3. The nightly sync applies the file and moves it to Processed. From then on it's simply part of
//      the database, and nothing here has to remember it.
//   Until step 3 the change is "pending". Undo drops it from the queue, or trashes the file in Drive.
//
// In the demo nothing is ever sent: the queue just stays on this device.
//
// A change looks like this (one save = one change = one file; a change may hold several edits):
//   { v: 1, madeAt: '2026-11-06T14:03:00.000Z', edits: [
//       { type: 'category', transactionId: 'demo-0082', category: 'Groceries' },
//       { type: 'note', transactionId: 'demo-0082', note: 'Lunch with Sam' },        // note '' clears the note
//       { type: 'looks-right', transactionId: 'demo-0083' },                           // clears the "needs a look" flag
//       { type: 'merchant-category', merchant: 'Campus Burrito', category: 'Groceries' } ] }

import { escapeHtml } from '../core/dom.js';
import { countOf, formatShortDate } from '../core/format.js';
import { localStore, sessionStore, STORAGE_KEYS } from '../core/storage.js';
import { isOneTimeKind, isSpendingKind, ONE_TIME_CATEGORY, ONE_TIME_KIND } from '../finance/kinds.js';
import { merchantKey } from '../finance/spending.js';
import { ICONS } from '../icons.js';
import { currentAccessToken, hasWriteAccess, requestWriteAccess, wantsWriteAccess } from '../google/auth.js';
import { createTextFile, findInboxFolder, trashFile, WriteAccessNeeded } from '../google/drive.js';
import { closeTransactionSheet, openSheet, openTransactionSheet, readEditForm, shownTransactionId, showEditForm } from '../ui/transaction-sheet.js';
import { transactionSummary } from '../ui/override-note.js';
import { updateSavedCopy } from './database.js';
import { allowedCategoryKinds, categoriesWithOneTime } from './records.js';

const CHANGE_FORMAT_VERSION = 1;
const FILE_NAME_START = 'FinTrack app - '; // the nightly sync recognizes the app's files by this
const FILE_TEXT_START = 'Changes made in the FinTrack app'; // and by this
const LONGEST_NOTE_SHOWN = 60; // characters of a note quoted in "Note → …"
const LONGEST_NAME_IN_FILE_NAME = 60;

// Set for this tab once you've said no to Google's "let FinTrack save" question, so the next save
// doesn't ask again straight away (sessionStorage: it's forgotten when the tab or app is closed).
const SAVING_DECLINED_KEY = 'ft.savingDeclined';

/* -------------------------------------------------------------------------- */
/* The queue of changes that haven't reached Drive yet                        */
/* -------------------------------------------------------------------------- */

/**
 * Where a queue is kept on this device. Your Drive data and the demo each have their own, so nothing
 * from the demo can ever be sent to a real Drive. Anything else (a test folder opened with ?local=)
 * gets null: its changes are kept in memory only, until the page is closed.
 */
function queueKeyFor(source) {
  if (source === 'drive') return STORAGE_KEYS.unsentChanges;
  if (source === 'demo') return STORAGE_KEYS.demoChanges;
  return null;
}

let queueKeptInMemory = []; // the queue for a test folder (see queueKeyFor)

/** The queue, oldest first: [{ localId, createdTime, change }]. Anything damaged is dropped. */
function readQueue(source) {
  const key = queueKeyFor(source);
  const stored = key ? localStore.read(key, []) : queueKeptInMemory;
  if (!Array.isArray(stored)) return [];
  return stored.filter((entry) => entry && typeof entry.localId === 'string' && Array.isArray(entry.change?.edits));
}

function writeQueue(source, queue) {
  const key = queueKeyFor(source);
  if (!key) queueKeptInMemory = queue;
  else if (queue.length) localStore.write(key, queue);
  else localStore.remove(key);
}

// The data on screen. app.js calls useChangesFor() every time it shows data, so a send that finishes
// after a sync replaced the data still adds its change to the right copy (see rememberAsSent).
let rawOnScreen = null;

/** Tells this module which data is on screen now. Call it whenever data is shown. */
export function useChangesFor(raw) {
  rawOnScreen = raw;
}

/*
 * Change files you undid that are still in Drive. Normally Undo moves the file to the trash at once; this
 * list is for when it couldn't (you undid a change while it was uploading, and then trashing the new file
 * failed: no connection, or the sign-in ran out). Every send tries them again, and until then they're left
 * out of the pending changes, so a change you undid never comes back on screen.
 */
function filesToTrash() {
  const stored = localStore.read(STORAGE_KEYS.changeFilesToTrash, []);
  return Array.isArray(stored) ? stored : [];
}

/** Moves a change file to Drive's trash, or remembers to try again on the next send. Never throws. */
export async function trashOrTryAgainLater(fileId) {
  try {
    await trashFile(fileId);
    localStore.write(STORAGE_KEYS.changeFilesToTrash, filesToTrash().filter((id) => id !== fileId));
  } catch {
    if (!filesToTrash().includes(fileId)) localStore.write(STORAGE_KEYS.changeFilesToTrash, [...filesToTrash(), fileId]);
  }
}

/** True while the change with this local id is still waiting on this device (not sent, not undone). */
function isStillQueued(source, localId) {
  return readQueue(source).some((entry) => entry.localId === localId);
}

function makeLocalId() {
  return `local-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
}

/**
 * Every change that hasn't been applied by the nightly sync yet, oldest first:
 * the ones already in your Drive folder (raw.pendingChanges) and the ones still only on this device.
 *   [{ fileId, createdTime, change, unsent, localId }]
 * `unsent` changes have a localId and no fileId; sent ones have a fileId and no localId.
 */
export function pendingChangesFor(raw) {
  const undoneButNotTrashedYet = new Set(filesToTrash());
  const sentToDrive = (raw.pendingChanges || []).filter((pending) => !undoneButNotTrashedYet.has(pending.fileId)).map((pending) => ({
    fileId: pending.fileId,
    createdTime: pending.createdTime,
    change: pending.change,
    unsent: false,
    localId: null,
  }));
  const onThisDeviceOnly = readQueue(raw.source).map((entry) => ({
    fileId: null,
    createdTime: entry.createdTime,
    change: entry.change,
    unsent: true,
    localId: entry.localId,
  }));
  return [...sentToDrive, ...onThisDeviceOnly];
}

/* -------------------------------------------------------------------------- */
/* Showing pending changes straight away                                      */
/* -------------------------------------------------------------------------- */

/**
 * The raw data with every pending change applied on top, so a new category or note shows up immediately.
 * Returns a new object and never touches the one passed in: only the transactions that change are
 * copied, the rest are shared. Each changed transaction gets `_pending` (what records.js turns into
 * `pendingChanges`), and the result gets `_pendingChangeList` for the Review page.
 *
 * Edits that don't fit are skipped quietly: a transaction that no longer exists, a category that was
 * removed, a split transaction (its categories can't be changed in the app).
 */
export function withPendingChanges(raw, pendingChanges) {
  const categoryKinds = new Map(categoriesWithOneTime(raw.meta.categories).map((category) => [category.name, category.kind]));
  const transactions = raw.txns.slice();
  const indexById = new Map(transactions.map((transaction, index) => [transaction.id, index]));
  const alreadyCopied = new Set(); // indexes of transactions we've made our own copy of
  const pendingChangeList = [];

  /** The copy of a transaction that's safe to change. The first call makes the copy; later calls reuse it. */
  function copyOf(index) {
    if (!alreadyCopied.has(index)) {
      transactions[index] = { ...transactions[index], _pending: [...(transactions[index]._pending || [])] };
      alreadyCopied.add(index);
    }
    return transactions[index];
  }

  for (const pending of pendingChanges) {
    const edits = (pending.change?.edits || []).filter(isWellFormedEdit);
    const changeId = pending.localId || pending.fileId;
    const describedByTransaction = new Map(); // transaction index → what this change did to it
    const lines = [];

    for (const edit of edits) {
      if (edit.type === 'merchant-category') {
        const description = describeEdit(edit);
        const matchingIndexes = indexesOfMerchantsPurchases(transactions, edit.merchant);
        for (const index of matchingIndexes) {
          if (applyCategory(copyOf(index), edit.category, categoryKinds)) addDescription(describedByTransaction, index, description);
        }
        lines.push({ transactionId: '', merchant: edit.merchant, describe: description });
        continue;
      }

      const index = indexById.get(edit.transactionId);
      if (index === undefined) continue; // that transaction isn't in the data (any more)
      const didSomething = applyEditToTransaction(copyOf(index), edit, categoryKinds);
      if (!didSomething) continue;
      addDescription(describedByTransaction, index, describeEdit(edit));
      lines.push({ transactionId: edit.transactionId, merchant: '', describe: describeEdit(edit) });
    }

    // One entry per change on each transaction it touched, so the sheet shows one Undo per change.
    for (const [index, descriptions] of describedByTransaction) {
      transactions[index]._pending.push({
        changeId,
        fileId: pending.fileId,
        localId: pending.localId,
        unsent: pending.unsent,
        describe: descriptions.join(' · '),
      });
    }

    if (lines.length) {
      pendingChangeList.push({
        changeId,
        fileId: pending.fileId,
        localId: pending.localId,
        unsent: pending.unsent,
        madeAt: pending.change.madeAt || pending.createdTime || '',
        lines,
      });
    }
  }

  return { ...raw, txns: transactions, _pendingChangeList: pendingChangeList };
}

function addDescription(describedByTransaction, index, description) {
  if (!describedByTransaction.has(index)) describedByTransaction.set(index, []);
  describedByTransaction.get(index).push(description);
}

/** True for an edit with the pieces its type needs. Files in Drive could say anything. */
function isWellFormedEdit(edit) {
  if (!edit || typeof edit !== 'object') return false;
  switch (edit.type) {
    case 'category': return isText(edit.transactionId) && isText(edit.category);
    case 'note': return isText(edit.transactionId) && typeof edit.note === 'string';
    case 'looks-right': return isText(edit.transactionId);
    case 'merchant-category': return isText(edit.merchant) && isText(edit.category);
    default: return false;
  }
}

const isText = (value) => typeof value === 'string' && value.trim() !== '';

/** The indexes of every purchase and refund at one merchant (split transactions are left alone). */
function indexesOfMerchantsPurchases(transactions, merchant) {
  const wantedKey = merchantKey(merchant);
  const indexes = [];
  transactions.forEach((transaction, index) => {
    const isPurchaseOrRefund = isSpendingKind(transaction.kind) && !transaction.split;
    if (isPurchaseOrRefund && merchantKey(transaction.merchant) === wantedKey) indexes.push(index);
  });
  return indexes;
}

/** Applies one edit (not a merchant one) to a transaction copy. True when it changed something. */
function applyEditToTransaction(transaction, edit, categoryKinds) {
  switch (edit.type) {
    case 'category':
      return applyCategory(transaction, edit.category, categoryKinds);
    case 'note': {
      const note = edit.note.trim();
      if (note === (transaction.note || '')) return false;
      if (note) transaction.note = note;
      else delete transaction.note;
      return true;
    }
    case 'looks-right':
      if (!transaction.flag) return false;
      delete transaction.flag;
      return true;
    default:
      return false;
  }
}

/**
 * Moves a transaction (a copy of the raw record) to another category and sets its kind to match:
 * a spending category makes it spending, or a refund when the money came in; the other categories
 * (Family Support, income…) carry their own kind. True when something changed.
 *
 * One-time works in both directions. Moving a purchase INTO One-time remembers the spending category it
 * came from (`was`), so it can show "One-time · was Travel". Moving it OUT again drops that note, and the
 * category you pick decides the kind (spend, or refund when the money came in).
 */
function applyCategory(transaction, categoryName, categoryKinds) {
  const categoryKind = categoryKinds.get(categoryName);
  if (!categoryKind || transaction.cat === categoryName) return false;
  if (!allowedCategoryKinds(transaction).includes(categoryKind)) return false;

  const wasOneTime = isOneTimeKind(transaction.kind);
  const becomesOneTime = categoryKind === ONE_TIME_KIND;
  if (becomesOneTime && !wasOneTime && categoryKinds.get(transaction.cat) === 'spend') transaction.was = transaction.cat;
  if (!becomesOneTime) delete transaction.was;

  transaction.cat = categoryName;
  transaction.kind = categoryKind === 'spend' && transaction.amt > 0 ? 'refund' : categoryKind;
  transaction.by = 'user';
  return true;
}

/** What an edit did, in a few words, for the sheet and the Review page: "Category → Groceries". */
function describeEdit(edit) {
  switch (edit.type) {
    case 'category': return `Category → ${edit.category}`;
    case 'note': return edit.note.trim() ? `Note → ${shortened(edit.note.trim(), LONGEST_NOTE_SHOWN)}` : 'Note cleared';
    case 'looks-right': return 'Marked as looking right';
    case 'merchant-category': return `Always → ${edit.category}`;
    default: return '';
  }
}

function shortened(text, longest) {
  return text.length <= longest ? text : `${text.slice(0, longest - 1)}…`;
}

/* -------------------------------------------------------------------------- */
/* The file Drive gets                                                        */
/* -------------------------------------------------------------------------- */

/**
 * Finds a transaction's date, merchant and amount by id. Works with the built database
 * (when saving from the app) and with the raw data (when sending from data/changes.js alone).
 */
function transactionLookup(source) {
  if (source?.transactionsById) return (id) => source.transactionsById.get(id);

  const rawById = new Map((source?.txns || []).map((transaction) => [transaction.id, transaction]));
  return (id) => {
    const transaction = rawById.get(id);
    return transaction && { date: transaction.date, merchant: transaction.merchant, amount: transaction.amt };
  };
}

/** "Nov 6, 2026 at 2:03 pm", in this device's time zone. */
function whenText(madeAt) {
  const moment = new Date(madeAt);
  if (Number.isNaN(moment.getTime())) return 'an unknown time';
  const day = moment.toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
  const time = moment.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' }).replace(/\s/g, ' ').toLowerCase();
  return `${day} at ${time}`;
}

/** What one edit asks for, written the way an override note line asks for it. */
function instructionFor(edit) {
  switch (edit.type) {
    case 'category':
    case 'merchant-category': return `category: ${edit.category}`;
    case 'note': return edit.note.trim() ? `note: ${edit.note.trim()}` : 'clear the note';
    case 'looks-right': return 'looks right, clear the flag';
    default: return '';
  }
}

/**
 * The text inside the change file. The nightly sync (Claude) reads it, and so can you:
 *
 *   Changes made in the FinTrack app on Nov 6, 2026 at 2:03 pm. Apply each line exactly like an override note line.
 *   [id demo-0082] Oct 16 · Campus Burrito · −$13.14 → category: Groceries
 *   [merchant Campus Burrito] every purchase here, past and future → category: Groceries
 *
 * Each line names the transaction by its full id, so the sync never has to guess which one is meant.
 * `database` is the built database or the raw data; it's only used to look up each transaction's date, merchant and amount.
 */
export function changeFileText(change, database) {
  const findTransaction = transactionLookup(database);
  const lines = [`${FILE_TEXT_START} on ${whenText(change.madeAt)}. Apply each line exactly like an override note line.`];

  for (const edit of change.edits.filter(isWellFormedEdit)) {
    if (edit.type === 'merchant-category') {
      lines.push(`[merchant ${edit.merchant}] every purchase here, past and future → ${instructionFor(edit)}`);
      continue;
    }
    const transaction = findTransaction(edit.transactionId);
    const summary = transaction ? `${transactionSummary(transaction)} ` : '';
    lines.push(`[id ${edit.transactionId}] ${summary}→ ${instructionFor(edit)}`);
  }
  return lines.join('\n');
}

/** Characters Drive file names and our own listings could trip over. */
function withoutAwkwardCharacters(text) {
  return text.replace(/[\\/:*?"<>|\r\n]+/g, ' ').replace(/\s+/g, ' ').trim();
}

/** e.g. "FinTrack app - Oct 16 Campus Burrito.txt", named after the first thing the change is about. */
export function changeFileName(change, database) {
  const findTransaction = transactionLookup(database);
  const firstEdit = change.edits.find(isWellFormedEdit);

  let about = formatShortDate(change.madeAt.slice(0, 10));
  if (firstEdit?.type === 'merchant-category') {
    about = `Always ${firstEdit.merchant}`;
  } else if (firstEdit) {
    const transaction = findTransaction(firstEdit.transactionId);
    if (transaction) about = `${formatShortDate(transaction.date)} ${transaction.merchant}`;
  }
  return `${FILE_NAME_START}${shortened(withoutAwkwardCharacters(about), LONGEST_NAME_IN_FILE_NAME)}.txt`;
}

/* -------------------------------------------------------------------------- */
/* Saving, sending and undoing                                                */
/* -------------------------------------------------------------------------- */

/**
 * Checks a change against the data. Returns the reason it can't be saved, or '' when it's fine.
 * (Edits for a transaction or category that doesn't exist would be skipped when applied, so catching
 * them here means nothing is queued that could never do anything.)
 */
function problemWith(change, database) {
  if (!Array.isArray(change?.edits) || !change.edits.length) return 'There’s nothing to save.';

  for (const edit of change.edits) {
    if (!isWellFormedEdit(edit)) return 'That change isn’t complete.';
    if (edit.category && !database.categories.has(edit.category)) return 'That category doesn’t exist any more.';
    if (edit.transactionId && !database.transactionsById.has(edit.transactionId)) return 'That transaction isn’t in your data any more.';

    // A category change has to be one this transaction is allowed to make (a split, say, can't be moved),
    // or applying it would skip it silently while the app said it was saved.
    if (edit.type === 'category') {
      const transaction = database.transactionsById.get(edit.transactionId);
      const kindWanted = database.categories.get(edit.category)?.kind;
      if (!allowedCategoryKinds(transaction).includes(kindWanted)) return 'That purchase can’t be moved to that category.';
    }

    // "Always" only makes sense for a spending category: a standing rule that turned every purchase at a
    // shop into Family Support or income would quietly take them out of your spending.
    if (edit.type === 'merchant-category' && database.categories.get(edit.category)?.kind !== 'spend') {
      return 'Only a spending category can be used for every purchase at a place.';
    }

    // `database` already has your pending changes on it, so a second tap on "Looks right" (or one for a
    // transaction that was never flagged) would do nothing. Refusing it keeps empty changes out of Drive.
    if (edit.type === 'looks-right' && !database.transactionsById.get(edit.transactionId).flag) {
      return 'That’s already marked as looking right.';
    }
  }
  return '';
}

/**
 * Saves a change: it shows at once, then it's sent to your Drive folder if it can be.
 *   - In the demo it just stays on this device.
 *   - If you've never allowed FinTrack to save, Google is asked now. This must be called straight from
 *     a click (everything before that question runs without waiting), or the browser blocks the pop-up.
 *   - If there's no connection, or you're signed out, it waits in the queue and goes with the next sync.
 * `change` is { edits: [...] }; the version and time are added here. Resolves true when the change was
 * queued (whether or not it has reached Drive yet), false when it was rejected.
 *
 * Everything up to the first `await` happens immediately, so the page already shows the change when the
 * caller has the promise in hand.
 */
export async function saveChange(change, app) {
  const problem = problemWith(change, app.database);
  if (problem) {
    app.showToast(problem);
    return false;
  }

  const source = app.raw.source;
  const queuedChange = { v: CHANGE_FORMAT_VERSION, madeAt: new Date().toISOString(), edits: change.edits };
  const queue = readQueue(source);
  queue.push({ localId: makeLocalId(), createdTime: queuedChange.madeAt, change: queuedChange });
  writeQueue(source, queue);
  app.rebuild();

  if (source === 'demo') {
    app.showToast('Saved. In the demo, changes stay on this device.');
    return true;
  }
  if (source !== 'drive') {
    app.showToast('Saved on this device.');
    return true;
  }

  if (!(await makeSureSavingIsAllowed(app))) return true; // it waits on this device; the toast said why

  await sendWhatsWaiting(app);
  const stillWaiting = readQueue(source).length > 0;
  app.showToast(stillWaiting ? 'Saved on this device. It will be sent when you next sync.' : 'Saved. It applies at tonight’s sync.');
  return true;
}

/**
 * Makes sure FinTrack may save to Drive before something is sent (used for changes and for notes).
 * True when it may. Otherwise it says why the thing stays on this device, and answers false.
 * Must be called straight from a click, because Google's question is a pop-up.
 *
 * `words` replaces the toasts when what is being sent isn't kept on this device meanwhile (screenshots
 * are only uploaded when you choose them): { asking, declined, notAllowed }.
 */
export async function makeSureSavingIsAllowed(app, words = {}) {
  if (hasWriteAccess() || wantsWriteAccess()) return true;

  // You said no (or closed Google's window) earlier in this visit: don't ask on every save. The thing
  // waits on this device; the Accounts page has the button to allow saving whenever you want.
  if (sessionStore.read(SAVING_DECLINED_KEY)) {
    app.showToast(words.declined || 'Saved on this device. Allow saving on the Accounts page to send it to Drive.');
    return false;
  }

  // First time: explain, then let Google ask.
  app.showToast(words.asking || 'Saved on this device. Google will now ask to let FinTrack save changes.');
  const allowed = await askToAllowSaving();
  if (!allowed) {
    sessionStore.write(SAVING_DECLINED_KEY, true);
    app.showToast(words.notAllowed || 'Not allowed, so it stays on this device. You can allow saving on the Accounts page.');
    return false;
  }
  return true;
}

/** Asks Google for permission to save. False when you say no, close the pop-up, or it can't be shown. */
async function askToAllowSaving() {
  try {
    return await requestWriteAccess();
  } catch {
    return false;
  }
}

/** Sends the queue (and anything else the app has waiting, like settings), then redraws. */
async function sendWhatsWaiting(app) {
  if (typeof app.sendWhatsWaiting === 'function') {
    await app.sendWhatsWaiting();
    return;
  }
  if (await sendUnsentChanges(app.raw)) app.rebuild();
}

// Sends take turns: each one starts when the one before has finished. Two at once could upload the
// same change twice; and a change saved while a send is under way still gets a send of its own,
// instead of waiting for the next sync.
let sendingQueue = Promise.resolve(0);

/**
 * Sends every change waiting on this device as a file in your FinTrack folder, oldest first.
 * A change leaves the queue only after its file was uploaded, so a dropped connection loses nothing:
 * it stops there and the rest goes next time. Never throws. Returns how many changes were sent.
 */
export function sendUnsentChanges(raw) {
  const thisSend = sendingQueue.then(() => sendQueuedChanges(raw));
  sendingQueue = thisSend;
  return thisSend;
}

async function sendQueuedChanges(raw) {
  let sentCount = 0;
  try {
    if (raw.source !== 'drive' || !raw.folderId || !hasWriteAccess() || !currentAccessToken()) return 0;
    for (const fileId of filesToTrash()) await trashOrTryAgainLater(fileId); // undone changes still in Drive
    const queue = readQueue(raw.source);
    if (!queue.length) return 0;

    const inboxFolderId = await findInboxFolder(raw.folderId);

    for (const entry of queue) {
      if (!isStillQueued(raw.source, entry.localId)) continue; // undone while earlier ones were uploading

      const file = await createTextFile({
        name: changeFileName(entry.change, raw),
        parentId: inboxFolderId,
        text: changeFileText(entry.change, raw),
        mimeType: 'text/plain',
        description: JSON.stringify(entry.change), // how the app reads its pending changes back
        appProperties: { fintrack: 'change' },
      });

      // You pressed Undo while this one was uploading. The file is in Drive now, so take it back out,
      // or tonight's sync would apply a change you undid.
      if (!isStillQueued(raw.source, entry.localId)) {
        await trashOrTryAgainLater(file.id);
        continue;
      }

      // Only now is it safe to forget it on this device. Read the queue again: it may have grown meanwhile.
      writeQueue(raw.source, readQueue(raw.source).filter((queued) => queued.localId !== entry.localId));
      rememberAsSent(raw, {
        fileId: file.id,
        localId: entry.localId, // so an Undo button drawn while it was still unsent can find it
        createdTime: entry.createdTime,
        sentAt: new Date().toISOString(), // lets a sync that was already downloading keep it on screen (see app.js)
        change: entry.change,
      });
      sentCount++;
    }
  } catch (error) {
    // No connection, signed out, or not allowed to save: whatever wasn't sent stays queued for next time.
    if (!(error instanceof WriteAccessNeeded)) console.warn('Couldn’t send changes yet:', error);
  }

  // The copy kept on this device for opening offline should know the change is in Drive now. Always
  // the data on screen: an older copy saved over it would bring back yesterday's transactions.
  if (sentCount) await updateSavedCopy(rawOnScreen);
  return sentCount;
}

/**
 * Adds a sent change to the pending list of the data this send started with, and of the data on
 * screen now, if a sync replaced it while the file was uploading (the sync's listing of the folder
 * was made before the file existed, so it doesn't have it).
 */
function rememberAsSent(raw, sentChange) {
  for (const target of new Set([raw, rawOnScreen])) {
    if (target?.source !== 'drive') continue;
    target.pendingChanges = target.pendingChanges || [];
    const alreadyThere = target.pendingChanges.some((pending) => pending.fileId === sentChange.fileId);
    if (!alreadyThere) target.pendingChanges.push(sentChange);
  }
}

/**
 * Takes a change back. One that's still only on this device is dropped from the queue; one that's in
 * your Drive folder is moved to the trash (the app made the file, so it's allowed to). Then the page
 * is rebuilt without it. Resolves true when it's gone.
 */
export async function undoChange(changeId, app) {
  const raw = app.raw;
  const queue = readQueue(raw.source);

  // Dropping a change from the queue is enough even while a send is under way: the send checks the
  // queue again after each upload and trashes the file of a change you undid (see sendQueuedChanges).
  if (queue.some((entry) => entry.localId === changeId)) {
    writeQueue(raw.source, queue.filter((entry) => entry.localId !== changeId));
    app.rebuild();
    app.showToast('Change undone');
    return true;
  }

  // By its file id, or by its local id when the Undo button was drawn before the upload finished.
  const sentChange = (raw.pendingChanges || []).find((pending) => pending.fileId === changeId || pending.localId === changeId);
  if (!sentChange) {
    app.rebuild(); // it's already gone (the sync applied it, or it was undone elsewhere); just redraw
    return false;
  }

  try {
    await trashFile(sentChange.fileId);
  } catch (error) {
    app.showToast(error instanceof WriteAccessNeeded
      ? 'FinTrack needs your OK to save before it can undo this. Allow saving on the Accounts page.'
      : 'Couldn’t undo that. Check your connection and try again.');
    return false;
  }

  // A sync may have replaced the data on screen while the file was being trashed, with a listing made
  // before it was. So the change comes out of both, and it's the data on screen that's saved for offline.
  for (const target of new Set([raw, app.raw])) {
    if (target) target.pendingChanges = (target.pendingChanges || []).filter((pending) => pending.fileId !== sentChange.fileId);
  }
  await updateSavedCopy(app.raw);
  app.rebuild();
  app.showToast('Change undone');
  return true;
}

/* -------------------------------------------------------------------------- */
/* Buttons                                                                    */
/* -------------------------------------------------------------------------- */

/** Draws the open sheet again if it's showing a transaction's details, so it picks up what just changed. */
function refreshSheetIfShowingDetails(app) {
  const shownId = shownTransactionId();
  if (shownId && app.database.transactionsById.has(shownId)) openTransactionSheet(app.database, shownId);
}

/**
 * A note as the database can hold it. The nightly sync never stores a double quote or a backslash in a
 * value (its way of reading the files back depends on that), so they become ' and / here, before the
 * note is shown or sent.
 */
function cleanNote(text) {
  return String(text || '').trim().replace(/"/g, "'").replace(/\\/g, '/');
}

/**
 * The edit form's Save button: works out what changed and saves just that.
 * Answering a flagged transaction by giving it a category also counts as "looks right",
 * so it leaves the Review list instead of staying there with the answer already given.
 */
async function saveEditForm(app) {
  const form = readEditForm(app.database);
  if (!form) return;

  const transaction = app.database.transactionsById.get(form.transactionId);
  if (!transaction) return;

  const edits = [];
  const categoryChanged = form.category && form.category !== transaction.category;
  const note = cleanNote(form.note);
  if (categoryChanged) edits.push({ type: 'category', transactionId: transaction.id, category: form.category });
  if (note !== transaction.note) edits.push({ type: 'note', transactionId: transaction.id, note });
  // A standing rule is for spending categories only, so it is never saved while One-time is chosen.
  const chosenCategoryKind = app.database.categories.get(form.category || transaction.category)?.kind;
  if (form.alwaysForMerchant && chosenCategoryKind === 'spend') edits.push({ type: 'merchant-category', merchant: transaction.merchant, category: form.category || transaction.category });
  if (categoryChanged && transaction.flag) edits.push({ type: 'looks-right', transactionId: transaction.id });

  if (!edits.length) {
    app.showToast('Nothing changed.');
    return;
  }

  const saving = saveChange({ edits }, app); // the change is applied before this returns its promise
  openTransactionSheet(app.database, transaction.id); // back to the details, now showing the change
  await saving;
  refreshSheetIfShowingDetails(app); // the notice under the amount changes once the file is sent
}

/** The transactions flagged with one kind of flag (a Review card's list). */
function flaggedOfType(database, flagType) {
  return database.transactions.filter((transaction) => transaction.flag?.type === flagType);
}

/**
 * "Mark 4 as right?": the question before marking a whole Review list at once. It is one change with
 * one "looks right" line per transaction, so a single Undo takes them all back.
 */
function askToMarkAllRight(app, flagType) {
  const count = flaggedOfType(app.database, flagType).length;
  if (!count) return;
  openSheet(`
    <div class="sheet-head"><span class="pill">Review</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <h2 class="export-title" id="sheet-title">Mark ${count} as right?</h2>
      <p class="export-intro">${escapeHtml(countOf(count, 'transaction'))} will be marked as looking right and leave Review. Undo is in the waiting notice until tonight's sync applies it.</p>
      <div class="edit-buttons">
        <button type="button" class="btn primary" data-action="confirm-mark-all-right" data-flag-type="${escapeHtml(flagType)}">${ICONS.check}Mark ${count} as right</button>
        <button type="button" class="btn" data-action="close-sheet">Cancel</button>
      </div>
    </div>`);
}

async function markAllRight(app, flagType) {
  const edits = flaggedOfType(app.database, flagType).map((transaction) => ({ type: 'looks-right', transactionId: transaction.id }));
  closeTransactionSheet();
  if (!edits.length) return;
  // saveChange shows its own toasts (and a refusal says why), so ours comes after them, once it's saved.
  if (await saveChange({ edits }, app)) app.showToast(`Marked ${edits.length} as right`);
}

/**
 * What the buttons do. They go in app.js's ACTIONS. The transaction is named with `data-for-transaction`
 * (not `data-transaction-id`, which app.js treats as "open this transaction's sheet").
 */
export function editActions(app) {
  return {
    'edit-transaction': (button) => showEditForm(app.database, button.dataset.forTransaction),

    'save-edit': () => saveEditForm(app),

    // "Mark as one-time" on an unusually large purchase: the same category change the edit form makes.
    'mark-one-time': async (button) => {
      const saved = await saveChange({ edits: [{ type: 'category', transactionId: button.dataset.forTransaction, category: ONE_TIME_CATEGORY }] }, app);
      // saveChange shows its own toasts (and a refusal says why), so ours comes after them, once the change
      // is really saved. Undo is in the pending notice.
      if (saved) app.showToast('Marked as one-time');
    },

    'cancel-edit': (button) => openTransactionSheet(app.database, button.dataset.forTransaction),

    'looks-right': async (button) => {
      const saving = saveChange({ edits: [{ type: 'looks-right', transactionId: button.dataset.forTransaction }] }, app);
      // The change is already on screen; redraw the sheet now so its "Looks right" button goes away at
      // once, rather than after the upload (a second tap meanwhile would only be refused).
      refreshSheetIfShowingDetails(app);
      await saving;
      refreshSheetIfShowingDetails(app); // the notice changes to "applies at tonight's sync" once it's sent
    },

    'mark-all-right': (button) => askToMarkAllRight(app, button.dataset.flagType),
    'confirm-mark-all-right': (button) => markAllRight(app, button.dataset.flagType),

    'undo-change': async (button) => {
      await undoChange(button.dataset.changeId, app);
      refreshSheetIfShowingDetails(app);
    },
  };
}
