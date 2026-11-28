// Review: everything the nightly sync couldn't settle on its own, spending that looks unusual, how to
// answer it all, the sync log and the standing rules.

import { ICONS } from '../icons.js';
import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { countOf, formatMoney, formatShortDate, formatSignedMoney, formatTimeAgo } from '../core/format.js';
import { failedEdits } from '../data/failed-edits.js';
import { notesFor, whereTheNoteIs, writtenAtText } from '../data/notes.js';
import { accountName } from '../data/records.js';
import { cardCoverage } from '../finance/card.js';
import { FLAG_TYPES } from '../ui/flag-types.js';
import { overrideNoteLine } from '../ui/override-note.js';
import { UNUSUAL_WINDOW_DAYS } from '../finance/anomalies.js';
import { unusualActivity, unusualItemHtml } from './insights.js';

const LOG_ENTRIES_SHOWN = 12;

/** Makes sure a note ends like a sentence before another sentence follows it. */
const asSentence = (text) => (/[.!?]$/.test(text.trim()) ? text.trim() : `${text.trim()}.`);

export function reviewPage({ database }) {
  const flagged = database.transactions.filter((transaction) => transaction.flag);
  const gaps = database.card?.gaps || [];
  const pendingReceipts = database.pendingReceipts;
  const unusual = unusualActivity(database); // { needsALook, markedFine }
  const refused = failedEdits(database); // changes and notes the nightly sync couldn't apply
  const nothingWaiting = !flagged.length && !pendingReceipts.length && !gaps.length && !unusual.needsALook.length && !refused.length;

  const html = `
  <div class="grid">
    ${nothingWaiting ? '<section class="card span-12"><div class="empty"><b>All clear</b>Nothing needs you right now. Claude flags anything it can\'t sort out on its own.</div></section>' : ''}
    ${couldntApplyCard(refused)}
    ${waitingForSyncCard(database)}
    ${notesCard(database)}
    ${addScreenshotsCard(database)}
    ${missingScreenshotsCard(database, gaps)}
    ${unusualActivityCard(database, unusual)}
    ${FLAG_TYPES.map((flagType) => flaggedCard(database, flagType, flagged)).join('')}
    ${pendingReceiptsCard(pendingReceipts)}
    <section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">How to correct things</h2><p class="card-sub">Open any transaction and tap Edit to change its category or add a note, or write a note for tonight’s sync above. Notes dropped in your FinTrack folder work too: a .txt file, one instruction per line, in plain English.</p></div></div>
      <div class="note-line" style="white-space:pre-wrap">Aug 31 · Alex (Zelle) · <span class="num">+$28.00</span> → paying me back for dinner
The cash deposit on Aug 17 was money from home, count it as Family Support
Always put Walmart under Groceries and don't ask for a receipt
The campus shop charge on Aug 24 was school supplies (Education)</div>
      <p class="card-sub" style="margin-top:10px">"Always…" lines become standing rules. Everything else is applied once. Processed notes, screenshots and receipts move to FinTrack/Processed so they're never read twice.</p>
    </section>
    ${syncLogCard(database)}
    ${standingRulesCard(database)}
  </div>`;

  const waiting = [];
  if (refused.length) waiting.push(`${countOf(refused.length, 'change')} couldn’t be applied`);
  if (flagged.length) waiting.push(`${countOf(flagged.length, 'transaction')} need${flagged.length === 1 ? 's' : ''} a quick look`);
  if (unusual.needsALook.length) waiting.push(`${countOf(unusual.needsALook.length, 'unusual thing')} to check`);
  const subtitle = waiting.length ? waiting.join(' · ') : 'Nothing waiting on you';
  return { title: 'Review', subtitle, html };
}

/**
 * Changes and notes the nightly sync read but couldn't apply (data/failed-edits.js): what it was, why,
 * and Redo (sends it again; a note opens Write a note with its text) or Dismiss. Only a change or note
 * this device remembers can be redone.
 */
function couldntApplyCard(refused) {
  if (!refused.length) return '';

  const items = refused.map((failed) => {
    const fileId = escapeHtml(failed.fileId);
    const redoButton = failed.kind === 'unknown'
      ? ''
      : `<button class="btn small" data-action="redo-failed" data-file-id="${fileId}">${ICONS.sync}Redo</button>`;
    return `<div class="review-item">
      <div class="review-what">${escapeHtml(failed.title)}</div>
      <div></div>
      <div class="review-why">${escapeHtmlMarkingAmounts(asSentence(failed.reason))}</div>
      <div class="review-actions">
        ${redoButton}
        <button class="btn small" data-action="dismiss-failed" data-file-id="${fileId}">Dismiss</button>
      </div>
    </div>`;
  });

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Couldn’t apply <span class="badge" style="margin-left:6px;vertical-align:2px">${refused.length}</span></h2><p class="card-sub">The nightly sync read these but couldn’t apply them. Redo sends one again; Dismiss hides it on this device.</p></div></div>
      ${items.join('')}
    </section>`;
}

/**
 * Changes you made in the app that the nightly sync hasn't applied yet, each with an Undo.
 * (Once the sync applies one it becomes part of the data and leaves this list.)
 */
function waitingForSyncCard(database) {
  const pendingChanges = database.pendingChangeList;
  if (!pendingChanges.length) return '';

  const anyOnlyOnThisDevice = pendingChanges.some((pending) => pending.unsent);
  let subtitle = 'Saved. The nightly sync applies these tonight.';
  if (anyOnlyOnThisDevice) {
    subtitle = database.source === 'demo'
      ? 'In the demo, changes stay on this device.'
      : 'Some are saved on this device and will be sent when you next sync.';
  }

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Waiting for tonight’s sync <span class="badge" style="margin-left:6px;vertical-align:2px">${pendingChanges.length}</span></h2><p class="card-sub">${escapeHtml(subtitle)}</p></div></div>
      ${pendingChanges.map((pending) => pendingChangeItem(database, pending)).join('')}
    </section>`;
}

/** One pending change: what it's about, what it does, and Undo. */
function pendingChangeItem(database, pending) {
  const lines = pending.lines.map((line) => {
    const transaction = line.transactionId && database.transactionsById.get(line.transactionId);
    const what = transaction
      ? `<a href="#" data-transaction-id="${escapeHtml(transaction.id)}">${escapeHtml(transaction.merchant)}</a> <span class="small-print">· ${escapeHtml(formatShortDate(transaction.date))} · <span class="num">${escapeHtml(formatSignedMoney(transaction.amount))}</span></span>`
      : `${escapeHtml(line.merchant)} <span class="small-print">· every purchase here, now and from now on</span>`;
    return `<div class="pending-line"><div class="review-what">${what}</div><div class="review-why">${escapeHtmlMarkingAmounts(line.describe)}</div></div>`;
  });

  const where = pending.unsent ? ' <span class="pill">On this device</span>' : '';
  return `<div class="review-item pending-item">
      <div>${lines.join('')}</div>
      <div class="review-actions-inline">${where}<button class="btn small" data-action="undo-change" data-change-id="${escapeHtml(pending.changeId)}">${ICONS.undo}Undo</button></div>
    </div>`;
}

/**
 * "Notes for tonight's sync": write a note in plain English and the next nightly run applies it (see
 * data/notes.js for how it travels). Each note still waiting shows where it is, with Undo.
 */
function notesCard(database) {
  const notes = notesFor(database.source);
  const demoNote = database.source === 'demo' ? '<p class="small-print" style="margin:8px 0 0">In the demo, notes stay on this device.</p>' : '';

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Notes for tonight’s sync</h2><p class="card-sub">Tell Claude what something was, or how to sort things from now on. The next nightly run applies every line.</p></div></div>
      ${notes.map((note) => noteItem(note, database.source)).join('')}
      <button class="btn primary" data-action="write-note" type="button" style="margin-top:${notes.length ? 12 : 0}px">${ICONS.edit}Write a note</button>
      ${demoNote}
    </section>`;
}

/**
 * "Add screenshots": choose card screenshots or receipts and they go to your FinTrack folder in Drive, where
 * tonight's sync reads them (data/screenshots.js).
 */
function addScreenshotsCard(database) {
  const demoNote = database.source === 'demo' ? '<p class="small-print" style="margin:8px 0 0">In the demo, nothing is uploaded.</p>' : '';
  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Screenshots for tonight’s sync</h2><p class="card-sub">Card screenshots and receipts (images or PDFs) go straight to your FinTrack folder in Drive, and tonight’s run reads them.</p></div></div>
      <button class="btn primary" data-action="add-screenshots" type="button">${ICONS.arrowUp}Add screenshots</button>
      ${demoNote}
    </section>`;
}

/** One note that hasn't been applied yet: its text, when it was written and where it is, and Undo. */
function noteItem(note, source) {
  const writtenAt = writtenAtText(note.writtenAt);
  const where = whereTheNoteIs(note, source);
  return `<div class="review-item pending-item">
      <div>
        <div class="note-text">${escapeHtmlMarkingAmounts(note.text)}</div>
        <div class="small-print">${escapeHtml(writtenAt ? `${writtenAt} · ${where}` : where)}</div>
      </div>
      <div class="review-actions-inline"><button class="btn small" data-action="undo-note" data-note-id="${escapeHtml(note.localId)}">${ICONS.undo}Undo</button></div>
    </div>`;
}

/**
 * Spending that stands out (see finance/anomalies.js), each with the transactions behind it and a
 * "Looks fine" button. Items you've marked as fine are tucked away underneath, where they can be restored.
 * Nothing at all when there's neither.
 */
function unusualActivityCard(database, { needsALook, markedFine }) {
  if (!needsALook.length && !markedFine.length) return '';

  const badge = needsALook.length ? ` <span class="badge" style="margin-left:6px;vertical-align:2px">${needsALook.length}</span>` : '';
  const items = needsALook.map((anomaly) => unusualItemHtml(database, anomaly, { showTransactions: true })).join('');
  const nothingNew = needsALook.length ? '' : '<p class="small-print" style="margin:0">Nothing new. Anything else that looks out of the ordinary will show up here.</p>';

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Unusual activity${badge}</h2><p class="card-sub">Spending from the last ${UNUSUAL_WINDOW_DAYS} days that stands out. If it’s what you expected, mark it as fine.</p></div><a class="card-link" href="/insights">Insights →</a></div>
      ${items}${nothingNew}
      ${markedFineList(database, markedFine)}
    </section>`;
}

/** "Marked as fine (2)", folded away: items you dismissed that still apply, each with a Restore button. */
function markedFineList(database, markedFine) {
  if (!markedFine.length) return '';
  const items = markedFine.map((anomaly) => unusualItemHtml(database, anomaly, { markedFine: true })).join('');
  return `<details class="marked-fine"><summary>Marked as fine (${markedFine.length})</summary>${items}</details>`;
}

/** Card date ranges no screenshot covers yet, and how much spending that probably hides. */
function missingScreenshotsCard(database, gaps) {
  if (!gaps.length) return '';
  const coverage = cardCoverage(database);
  const amountMissing = coverage && coverage.notItemizedYet > 1 ? `<span class="small-print num">${formatMoney(coverage.notItemizedYet)}</span>` : '';
  const rows = gaps.map((gap) => `<div class="review-item"><div class="review-what">${escapeHtml(formatShortDate(gap.from))} – ${escapeHtml(formatShortDate(gap.to))}</div><div></div><div class="review-why">${escapeHtml(asSentence(gap.note || 'No screenshot covers this stretch'))} In your card app, scroll to these dates, screenshot them with a little overlap, and drop them in your FinTrack folder.</div></div>`);

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Card screenshots missing <span class="badge" style="margin-left:6px;vertical-align:2px">${gaps.length}</span></h2><p class="card-sub">The card balance is exact, but these stretches of card history haven't been itemized.</p></div>${amountMissing}</div>
      ${rows.join('')}
    </section>`;
}

/** One card per kind of flag, e.g. "Needs a receipt (3)", listing those transactions. */
function flaggedCard(database, flagType, flagged) {
  const items = flagged.filter((transaction) => transaction.flag.type === flagType.type);
  if (!items.length) return '';
  const total = items.reduce((sum, transaction) => sum + Math.abs(transaction.amount), 0);
  // With several in a list, one tap can mark them all (it asks first: see askToMarkAllRight in data/changes.js).
  const markAllButton = items.length >= 2
    ? `<button class="btn small" data-action="mark-all-right" data-flag-type="${escapeHtml(flagType.type)}" type="button">${ICONS.check}Mark all as right</button>`
    : '';

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">${escapeHtml(flagType.title)} <span class="badge" style="margin-left:6px;vertical-align:2px">${items.length}</span></h2><p class="card-sub">${escapeHtml(flagType.hint)}</p></div><div class="review-actions-inline">${markAllButton}<span class="small-print num">${formatMoney(total)}</span></div></div>
      ${items.map((transaction) => flaggedItem(database, transaction)).join('')}
    </section>`;
}

function flaggedItem(database, transaction) {
  // A receipt answers a needs_receipt flag, so only the other kinds get a note line to copy.
  const copyButton = transaction.flag.type !== 'needs_receipt'
    ? `<button class="btn small" data-copy-text="${escapeHtml(overrideNoteLine(transaction))}">${ICONS.copy}Copy note line</button>`
    : '';
  return `<div class="review-item">
      <div class="review-what">${escapeHtml(transaction.merchant)} <span class="small-print">· ${escapeHtml(formatShortDate(transaction.date))} · ${escapeHtml(accountName(database, transaction.accountId))}</span></div>
      <div class="num" style="font-weight:500">${escapeHtml(formatSignedMoney(transaction.amount))}</div>
      <div class="review-why">${escapeHtmlMarkingAmounts(transaction.flag.message)}</div>
      <div class="review-actions">
        <button class="btn small" data-transaction-id="${escapeHtml(transaction.id)}">Details</button>
        <button class="btn small" data-action="looks-right" data-for-transaction="${escapeHtml(transaction.id)}">${ICONS.check}Looks right</button>
        <button class="btn small" data-action="edit-transaction" data-for-transaction="${escapeHtml(transaction.id)}">${ICONS.edit}Edit</button>
        ${copyButton}
      </div>
    </div>`;
}

/** Receipts that were read but haven't matched a transaction yet. */
function pendingReceiptsCard(pendingReceipts) {
  if (!pendingReceipts.length) return '';
  const rows = pendingReceipts.map((receipt) => {
    const date = receipt.date ? escapeHtml(formatShortDate(receipt.date)) : 'no date';
    const waiting = receipt.waitingSince ? ` · waiting since ${escapeHtml(formatShortDate(receipt.waitingSince))}` : '';
    return `<div class="review-item"><div class="review-what">${escapeHtml(receipt.merchant || receipt.fileName)} <span class="small-print">· ${date}</span></div><div class="num">${receipt.amount != null ? formatMoney(receipt.amount) : ''}</div><div class="review-why">${escapeHtmlMarkingAmounts(receipt.summary)}${waiting}</div></div>`;
  });

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">Receipts waiting for a match</h2><p class="card-sub">Read and remembered. Claude retries the match every night as new transactions arrive.</p></div></div>
      ${rows.join('')}
    </section>`;
}

function syncLogCard(database) {
  const newestFirst = database.syncLog.slice().reverse().slice(0, LOG_ENTRIES_SHOWN);
  const entries = newestFirst.map((entry) => `<div><time>${escapeHtml(formatTimeAgo(entry.at))} · ${escapeHtml(entry.by)}</time>${escapeHtmlMarkingAmounts(entry.summary)}</div>`).join('');

  return `<section class="card span-12">
      <details ${newestFirst.length ? 'open' : ''}><summary><h2 class="card-title" style="display:inline">Sync log</h2></summary>
        <div class="sync-log" style="margin-top:12px">${entries || '<span class="small-print">No runs yet</span>'}</div>
      </details>
    </section>`;
}

function standingRulesCard(database) {
  const rules = database.rules.map((rule) => `<div class="rule"><span class="rule-origin">${rule.isYours ? 'yours' : 'default'}</span><span class="rule-when">${escapeHtml(rule.when)}</span><span class="rule-then">→ ${escapeHtml(rule.then)}</span></div>`);

  return `<section class="card span-12">
      <details><summary><h2 class="card-title" style="display:inline">Standing rules (${database.rules.length})</h2></summary>
        <div class="rule-list" style="margin-top:14px">${rules.join('')}</div>
      </details>
    </section>`;
}
