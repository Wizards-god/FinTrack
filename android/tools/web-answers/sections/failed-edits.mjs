// Answers for the "Couldn't apply" card: which of the nightly sync's refusals are shown, what each says
// and whether it can be redone (data/failed-edits.js failedEdits), and the titles the website gives the
// changes and notes it sends (rememberWhatWasSent). Checked by FailedEditsAnswersTest.kt.
//
// failed-edits.js reads what this browser remembers (localStorage), so a pretend browser is set up.

import { FROZEN_TODAY, importWebModule, save } from '../lib.mjs';
import { installPretendBrowser, removePretendBrowser, storage } from '../pretend-browser.mjs';

const LAST_SYNC = '2026-11-24T08:55:00-06:00';

// Everything the nightly sync might have written in meta.processed.
const PROCESSED = [
  { file: 'f-bracket', name: 'FinTrack app - Nov 23 Main Street Noodles.txt', type: 'app_change', at: '2026-11-24T02:55:00-06:00',
    result: "couldn't apply: [id demo-0174] Nov 23 · Main Street Noodles · −$12.21 → category: Tuition (a purchase can't be moved to Tuition)" },
  { file: 'f-two-lines', name: 'FinTrack app - Nov 20 Campus Burrito.txt', type: 'app_change', at: '2026-11-21T02:55:00-06:00',
    result: "couldn't apply: [id a] x → category: Nope (no such category); [id b] y → note: z (no such transaction)" },
  { file: 'f-no-bracket', name: 'FinTrack app - Always Walmart.txt', type: 'app_change', at: '2026-11-22T02:55:00-06:00',
    result: "couldn't apply: nothing in the line matched anything" },
  { file: 'f-capital', name: 'Note from phone - Nov 17, 9.35 am.txt', type: 'override', at: '2026-11-23T02:55:00-06:00',
    result: "Couldn't apply: the cash deposit line (no such deposit)" },
  { file: 'f-applied', name: 'FinTrack app - Nov 1 Coffee.txt', type: 'app_change', at: '2026-11-24T02:55:00-06:00', result: 'applied' },
  { file: 'f-free-text', name: 'Note from phone - Nov 2.txt', type: 'override', at: '2026-11-24T02:55:00-06:00', result: 'Moved 2 lines to Groceries' },
  { file: '', name: 'FinTrack app - no id.txt', type: 'app_change', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: x (y)" },
  { file: 'f-old', name: 'FinTrack app - Oct 1 Old.txt', type: 'app_change', at: '2026-11-01T02:55:00-06:00', result: "couldn't apply: x (too old to show)" },
  { file: 'f-receipt', name: 'walgreens.jpg', type: 'receipt', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: not readable (blurry)" },
  { file: 'f-remembered-receipt', name: 'weird.jpg', type: 'receipt', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: x (remembered anyway)" },
  { file: 'f-dismissed', name: 'FinTrack app - Nov 3 Dismissed.txt', type: 'app_change', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: x (dismissed)" },
  { file: 'f-remembered-change', name: 'FinTrack app - Nov 5 Campus Burrito.txt', type: 'app_change', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: x (remembered change)" },
  { file: 'f-remembered-note', name: 'Note from phone - Nov 6.txt', type: 'override', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: the note's line (remembered note)" },
  { file: 'f-no-name', name: '', type: 'app_change', at: '2026-11-24T02:55:00-06:00', result: "couldn't apply: x (nameless)" },
  { file: 'f-no-time', name: 'FinTrack app - No time.txt', type: 'app_change', at: '', result: "couldn't apply: x (no time given)" },
];

const REMEMBERED = [
  { fileId: 'f-remembered-receipt', kind: 'change', title: 'Walgreens, Nov 4 → Groceries', change: { v: 1, madeAt: '2026-11-04T10:00:00.000Z', edits: [{ type: 'category', transactionId: 't-1', category: 'Groceries' }] } },
  { fileId: 'f-remembered-change', kind: 'change', title: 'Campus Burrito, Nov 5 → Dining Out', change: { v: 1, madeAt: '2026-11-05T10:00:00.000Z', edits: [{ type: 'category', transactionId: 't-2', category: 'Dining Out' }] } },
  { fileId: 'f-remembered-note', kind: 'note', title: 'Always put Walmart under Groceries', text: 'Always put Walmart under Groceries\nand the rest' },
  { fileId: 'f-dismissed', kind: 'change', title: 'Dismissed one', change: { v: 1, madeAt: '2026-11-03T10:00:00.000Z', edits: [] } },
];

const DISMISSED = ['f-dismissed'];

// What the website writes as the titles of the changes and notes it sends.
const TRANSACTIONS = [
  { id: 't-1', merchant: 'Campus Burrito', date: '2026-10-16' },
  { id: 't-2', merchant: 'Main Street Noodles', date: '2026-11-23' },
];

const CHANGES_SENT = [
  { fileId: 'c-1', change: { v: 1, madeAt: 'x', edits: [{ type: 'category', transactionId: 't-1', category: 'Groceries' }] } },
  { fileId: 'c-2', change: { v: 1, madeAt: 'x', edits: [{ type: 'note', transactionId: 't-2', note: 'Lunch with Sam' }, { type: 'note', transactionId: 't-1', note: '' }] } },
  { fileId: 'c-3', change: { v: 1, madeAt: 'x', edits: [{ type: 'looks-right', transactionId: 't-1' }, { type: 'merchant-category', merchant: 'Campus Burrito', category: 'Groceries' }] } },
  { fileId: 'c-4', change: { v: 1, madeAt: 'x', edits: [{ type: 'category', transactionId: 'gone', category: 'Groceries' }] } },
];

const NOTES_SENT = [
  { localId: 'n-1', text: 'The cash deposit on Aug 17 was from home', writtenAt: '2026-11-17T09:35:12', fileId: 'n-file-1' },
  { localId: 'n-2', text: '  A very long first line that goes on and on and on and on and on and on and on and on\nsecond line', writtenAt: '2026-11-17T09:36:12', fileId: 'n-file-2' },
  { localId: 'n-3', text: 'x'.repeat(60), writtenAt: '2026-11-17T09:37:12', fileId: 'n-file-3' },
  { localId: 'n-4', text: 'y'.repeat(61), writtenAt: '2026-11-17T09:38:12', fileId: 'n-file-4' },
];

export default async function exportFailedEdits() {
  installPretendBrowser();
  try {
    await exportFailedEditAnswers();
  } finally {
    removePretendBrowser();
  }
}

async function exportFailedEditAnswers() {
  const failed = await importWebModule('data/failed-edits.js');
  const records = await importWebModule('data/records.js');

  // The refusals shown, with what the browser remembers.
  storage.set('ft.sentItems', JSON.stringify(REMEMBERED));
  storage.set('ft.dismissedFailures', JSON.stringify(DISMISSED));
  const database = records.buildDatabase({
    meta: { schema: 1, updated: LAST_SYNC, owner: '', accounts: [], months: [], categories: [], processed: PROCESSED },
    txns: [],
    source: 'drive',
    fetchedAt: LAST_SYNC,
  });
  const shown = failed.failedEdits(database).map((item) => ({
    fileId: item.fileId, title: item.title, reason: item.reason, kind: item.kind, hasChange: Boolean(item.change), text: item.text,
  }));

  // The titles it remembers for what it sends.
  storage.delete('ft.sentItems');
  storage.set('ft.notes', JSON.stringify(NOTES_SENT));
  failed.rememberWhatWasSent({ source: 'drive', txns: TRANSACTIONS, pendingChanges: CHANGES_SENT });
  const rememberedTitles = JSON.parse(storage.get('ft.sentItems')).map((item) => ({ fileId: item.fileId, kind: item.kind, title: item.title }));

  save('failed-edits.json', {
    frozenToday: FROZEN_TODAY,
    lastSyncAt: LAST_SYNC,
    processed: PROCESSED,
    remembered: REMEMBERED,
    dismissed: DISMISSED,
    shown,
    transactions: TRANSACTIONS,
    changesSent: CHANGES_SENT,
    notesSent: NOTES_SENT,
    rememberedTitles,
  });
}