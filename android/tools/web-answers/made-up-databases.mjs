// Small made-up databases for the sections in ./sections, for the cases the demo data alone doesn't reach:
// an empty month, a single transaction, a refund, a tie. Each one is built by the website's own
// buildDatabase, and the raw input (meta and transactions) is saved with the answers, so the Kotlin
// test can build the very same database (see MadeUpDatabase.kt in android/core/src/test).
//
// This file is not a section: only the files inside ./sections are run by export-web-answers.mjs.

import { importWebModule, readDemoJson } from './lib.mjs';

const DEMO_META = readDemoJson('meta.json');

/** The day the made-up databases say they were last synced: in a database from the demo, that is "today". */
export const DEFAULT_TODAY = '2026-10-16';

/* -------------------------------------------------------------------------- */
/* Raw transactions, as they sit in a month file                              */
/* -------------------------------------------------------------------------- */

/** A purchase of `dollars` (a positive number) at a merchant. Extra fields (time, note, split, status…) can be added. */
export function purchase(id, date, merchant, dollars, category = 'Dining Out', extra = {}) {
  return { id, acct: 'demo-checking', date, amt: -dollars, merchant, kind: 'spend', cat: category, src: 'manual', by: 'claude', ...extra };
}

/** A refund of `dollars` from a merchant: money back into the account, kind "refund". */
export function refund(id, date, merchant, dollars, category = 'Dining Out', extra = {}) {
  return { id, acct: 'demo-checking', date, amt: dollars, merchant, kind: 'refund', cat: category, src: 'manual', by: 'claude', ...extra };
}

/**
 * A one-time purchase of `dollars` (a positive number): kept out of regular spending, in the One-time category,
 * remembering the spending category it came from in `was`.
 */
export function oneTimePurchase(id, date, merchant, dollars, wasCategory = 'Travel', extra = {}) {
  return { id, acct: 'demo-checking', date, amt: -dollars, merchant, kind: 'one_off', cat: 'One-time', was: wasCategory, src: 'manual', by: 'claude', ...extra };
}

/** Money in (income by default; pass kind 'family' for Family Support). */
export function moneyIn(id, date, merchant, dollars, category = 'Paybacks', kind = 'income', extra = {}) {
  return { id, acct: 'demo-checking', date, amt: dollars, merchant, kind, cat: category, src: 'manual', by: 'claude', ...extra };
}

/** Any transaction at all, for transfers, card payments, investing and other kinds. */
export function otherTransaction(id, date, merchant, amount, kind, category, extra = {}) {
  return { id, acct: 'demo-checking', date, amt: amount, merchant, kind, cat: category, src: 'manual', by: 'claude', ...extra };
}

/* -------------------------------------------------------------------------- */
/* Building a database                                                        */
/* -------------------------------------------------------------------------- */

/**
 * Builds a made-up database with the website's own code. It borrows the demo's accounts and categories.
 * `today` is the day the database says it was last synced, which is "today" for anything that asks
 * referenceDate (the database is built as a demo one).
 *
 * `accounts` can be given to add accounts the demo doesn't have, such as a second card, and `card` to give the card
 * details (meta.json's `card`: what was owed before the first itemized charge, and so on), which made-up databases
 * otherwise go without.
 *
 * `categories` can be given to leave the demo's out, e.g. a list without the One-time category (as the nightly sync's
 * meta.json still is until it learns about one-time purchases), which the website then adds itself.
 *
 * `housingIsRegular` is the "count housing as regular spending" setting the database is built with: off (the
 * default) sets Housing apart from regular spending, on counts it as the website always used to.
 *
 * Returns { name, today, meta, txns, housingIsRegular, database }. Use madeUpInput() for the part that is saved with the answers.
 */
export async function madeUpDatabase(name, txns, { today = DEFAULT_TODAY, categories = DEMO_META.categories, accounts = DEMO_META.accounts, card, housingIsRegular = false } = {}) {
  const { buildDatabase } = await importWebModule('data/records.js');
  const meta = {
    schema: 1,
    updated: `${today}T02:55:00-05:00`,
    owner: '',
    accounts,
    external: DEMO_META.external,
    categories,
    months: [],
    ...(card ? { card } : {}),
  };
  const database = buildDatabase({ meta, txns, source: 'demo', fetchedAt: '2026-10-16T08:00:00Z' }, { housingIsRegular });
  return { name, today, meta, txns, housingIsRegular, database };
}

/** What the Kotlin test needs to rebuild the same database: its name, its "today", the raw meta and transactions, and the housing setting. */
export function madeUpInput(made) {
  return { name: made.name, today: made.today, meta: made.meta, txns: made.txns, housingIsRegular: made.housingIsRegular };
}
