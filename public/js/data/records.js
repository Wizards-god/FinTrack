// The database files use short keys to stay small ("amt", "acct", "cp"). Good for storage, but code
// full of t.amt and t.cp reads like a puzzle. This file translates every record once, right after
// loading, into objects with plain names. The rest of the app only ever sees these.
//
// The file format itself is unchanged (the nightly sync writes it), so nothing in Drive needs migrating.
//
// One rule to keep in mind: an amount is always from its own account's point of view.
// −45.00 on Demo Checking means money left checking; +45.00 on the card means the card got paid.

import { roundToCents } from '../core/math.js';
import { EXCLUDED_KINDS, HOUSING_CATEGORY, HOUSING_KIND, isSpendingKind, ONE_TIME_CATEGORY, ONE_TIME_GROUP, ONE_TIME_KIND } from '../finance/kinds.js';

/**
 * Turns the raw files (as assembled by database.js) into the database every page works with.
 * @param raw  { meta, txns, source, fetchedAt, folderId? }
 * @param options.housingIsRegular  the "count housing as regular spending" setting (data/settings.js). Off (the
 *        default): housing purchases and refunds are set apart from regular spending, see toParts.
 */
export function buildDatabase(raw, { housingIsRegular = false } = {}) {
  const meta = raw.meta;
  const categories = new Map(categoriesWithOneTime(meta.categories).map((category) => [category.name, category]));
  const accounts = new Map((meta.accounts || []).map((rawAccount) => [rawAccount.id, toAccount(rawAccount)]));

  const transactions = raw.txns.map((rawTransaction) => toTransaction(rawTransaction, categories, accounts, housingIsRegular));
  transactions.sort(newestFirst);

  return {
    source: raw.source, // 'drive', 'demo' or 'local'
    housingIsRegular, // true: housing counts as regular spending; false: it is set apart (kind 'housing' on its parts)
    fetchedAt: raw.fetchedAt, // when this device downloaded it
    folderId: raw.folderId || '', // the Drive folder it came from
    ownerName: meta.owner || '',
    lastSyncAt: meta.updated, // when the nightly sync last wrote it
    accounts,
    categories, // name → { name, kind, group }
    externalAccounts: meta.external || {}, // places money goes that aren't tracked accounts, e.g. a brokerage
    transactions, // newest first
    transactionsById: new Map(transactions.map((transaction) => [transaction.id, transaction])),
    // Changes you made in the app that the nightly sync hasn't applied yet (see data/changes.js), one entry per
    // change: { changeId, fileId, localId, unsent, madeAt, lines: [{ transactionId, merchant, describe }] }.
    // `transactionId` is empty on a "every purchase at this merchant" line. The Review page lists these.
    pendingChangeList: raw._pendingChangeList || [],
    months: [...new Set(transactions.map((transaction) => transaction.month))].sort(),
    card: toCardDetails(meta.card),
    rules: (meta.rules || []).map(toRule),
    pendingReceipts: (meta.receipts_pending || []).map(toPendingReceipt),
    syncLog: (meta.log || []).map(toLogEntry),
    alerts: (meta.alerts || []).map((alert) => ({ message: alert.msg || '' })),
    processed: (meta.processed || []).map(toProcessedFile),
  };
}

/**
 * The category list with a "One-time" category in it. The nightly sync adds that category itself once it
 * knows about one-time purchases; until then (or if a list never had it) this adds it, so it can still be
 * chosen and shown. A list that already has a category of kind one_off is returned as it is.
 */
export function categoriesWithOneTime(categoryList) {
  const categories = categoryList || [];
  if (categories.some((category) => category.kind === ONE_TIME_KIND)) return categories;
  return [...categories, { name: ONE_TIME_CATEGORY, kind: ONE_TIME_KIND, group: ONE_TIME_GROUP }];
}

/** An account's name, or the name of an outside place like a brokerage, or at worst its raw id. */
export function accountName(database, accountId) {
  return database.accounts.get(accountId)?.name || database.externalAccounts[accountId] || accountId;
}

/**
 * Which kinds of category a transaction may be moved to, as a list of category kinds (see finance/kinds.js).
 * Empty means its category can't be changed in the app: transfers, card payments, investing and tuition
 * are about moving money, not spending it, and a split already names its own categories.
 *   a purchase (money out)             → spending categories, or One-time
 *   money in (income, Family Support or a refund) → Family Support, income categories, spending (it becomes a refund) or One-time
 * Works on a built transaction ({ kind, amount, split }) and on a raw one ({ kind, amt, split }) alike.
 */
export function allowedCategoryKinds(transaction) {
  const amount = transaction.amount ?? transaction.amt;
  if (transaction.split) return [];
  if (amount < 0 && ['spend', ONE_TIME_KIND].includes(transaction.kind)) return ['spend', ONE_TIME_KIND];
  if (amount > 0 && ['spend', 'refund', 'family', 'income', ONE_TIME_KIND].includes(transaction.kind)) return ['family', 'income', 'spend', ONE_TIME_KIND];
  return [];
}

function toTransaction(raw, categories, accounts, housingIsRegular) {
  const transaction = {
    id: raw.id,
    accountId: raw.acct,
    date: raw.date, // "2026-10-16", Central time
    time: raw.time || '', // "13:39"; only card screenshots have times
    amount: raw.amt,
    merchant: raw.merchant,
    bankText: raw.desc || '', // the description exactly as the bank or card app wrote it
    kind: raw.kind, // see finance/kinds.js
    category: raw.cat,
    wasCategory: raw.was || '', // the spending category it had before it became one-time ('' when none)
    status: raw.status || '', // '', 'pending' or 'reversed'
    note: raw.note || '',
    receipt: raw.receipt ? { fileId: raw.receipt.file, fileName: raw.receipt.name || '', summary: raw.receipt.summary || '' } : null,
    flag: raw.flag ? { type: raw.flag.type, message: raw.flag.msg } : null,
    // One transaction counted as two kinds, e.g. a wire that was mostly tuition plus some Family Support.
    split: Array.isArray(raw.split) && raw.split.length ? raw.split.map((part) => ({ kind: part.kind, category: part.cat, amount: part.amt })) : null,
    counterpartyId: raw.cp || '', // the other account in a transfer, card payment or investment
    pairedId: raw.pair || '', // the other half: a transfer's second leg, a reversal's charge, a refund's purchase…
    source: raw.src || '', // cashflow, zolve_screenshot, manual or override
    sortedBy: raw.by || '', // rule, claude, override, receipt or user
    // Your changes to this transaction that the nightly sync hasn't applied yet, already visible above (data/changes.js):
    // [{ changeId, fileId, localId, unsent, describe }]. `unsent` is true while the change is only on this device.
    pendingChanges: raw._pending || [],
  };

  // Totals work on "parts": the split if there is one, otherwise the whole transaction as one part.
  // Split amounts are stored as plain sizes, so each part takes the sign of the transaction.
  const sign = Math.sign(transaction.amount) || 1;
  transaction.parts = (transaction.split
    ? transaction.split.map((part) => ({ kind: part.kind, category: part.category, amount: roundToCents(Math.abs(part.amount) * sign) }))
    : [{ kind: transaction.kind, category: transaction.category, amount: transaction.amount }]
  ).map((part) => withHousingKind(part, housingIsRegular));

  transaction.isExcluded = transaction.parts.every((part) => EXCLUDED_KINDS.has(part.kind));
  transaction.group = categories.get(transaction.category)?.group || (EXCLUDED_KINDS.has(transaction.kind) ? 'Excluded' : 'Other');
  transaction.month = transaction.date.slice(0, 7);
  transaction.sortKey = transaction.date + (transaction.time || '99:99'); // no time = end of that day
  transaction.searchText = [
    transaction.merchant,
    transaction.bankText,
    transaction.note,
    transaction.category,
    transaction.wasCategory,
    transaction.receipt?.summary,
    accounts.get(transaction.accountId)?.name,
  ].filter(Boolean).join(' ').toLowerCase();

  return transaction;
}

/**
 * The one place that sets housing apart. A Housing purchase or refund part (stored as `spend` or `refund`) gets the
 * kind `housing` in memory unless housing counts as regular spending, so every check for regular spending leaves
 * it out on its own. `storedKind` keeps what is really saved, for the CSV export; the transaction's own `kind`
 * is never changed, so edits (moving it to another category, splitting, one-time) always see the saved kind.
 * This runs again on every rebuild, so a new category or a flipped setting takes effect straight away.
 */
function withHousingKind(part, housingIsRegular) {
  const isHousing = !housingIsRegular && part.category === HOUSING_CATEGORY && isSpendingKind(part.kind);
  return { ...part, kind: isHousing ? HOUSING_KIND : part.kind, storedKind: part.kind };
}

function newestFirst(a, b) {
  if (a.sortKey < b.sortKey) return 1;
  if (a.sortKey > b.sortKey) return -1;
  return 0;
}

function toAccount(raw) {
  return {
    id: raw.id,
    name: raw.name,
    institution: raw.inst || '',
    type: raw.type, // checking, savings or credit
    mask: raw.mask || '', // last four digits
    balance: raw.bal || 0, // for a credit card this is negative: what you owe
    available: Number.isFinite(raw.avail) ? raw.avail : null, // available balance, or available credit on a card
    asOf: raw.as_of || '',
    syncedAt: raw.synced || '', // when Cashflow last refreshed it from the bank
    limit: raw.limit || null, // credit limit, cards only
  };
}

function toCardDetails(raw) {
  if (!raw) return null;
  return {
    accountId: raw.acct,
    limit: raw.limit || null,
    openingOwed: raw.opening_owed || 0, // owed before the first itemized charge
    itemizedSince: raw.itemized_since || '', // the first day screenshots cover; before it the card's purchases aren't known
    // Balance readings from your card-app screenshots, oldest first.
    snapshots: (raw.snapshots || []).map((snapshot) => ({ takenAt: snapshot.at, available: snapshot.avail, owed: snapshot.owed, fileId: snapshot.file })),
    // Date ranges no transactions screenshot covers yet.
    gaps: (raw.gaps || []).filter((gap) => gap && gap.from && gap.to).map((gap) => ({ from: gap.from, to: gap.to, note: gap.note || '' })),
  };
}

function toRule(raw) {
  return { when: raw.when, then: raw.then, isYours: raw.src !== 'default' };
}

function toPendingReceipt(raw) {
  return {
    fileName: raw.name || '',
    merchant: raw.merchant || '',
    date: raw.date || '',
    amount: raw.amt ?? null,
    summary: raw.summary || '',
    waitingSince: raw.since || '',
    isStale: Boolean(raw.stale), // unmatched for 30 days
  };
}

/**
 * One inbox file the nightly sync has handled (a change from the app, a note, a receipt…).
 * The Drive id is kept under "file", and the result is "applied" or "couldn't apply: <line> (<why>)".
 * Older entries may hold other free text; anything that doesn't start with "couldn't apply" counts as applied.
 */
function toProcessedFile(raw) {
  return { fileId: raw.file || '', name: raw.name || '', type: raw.type || '', at: raw.at || '', result: String(raw.result || '') };
}

function toLogEntry(raw) {
  return { at: raw.at, by: raw.by || 'nightly', summary: raw.summary || '' };
}
