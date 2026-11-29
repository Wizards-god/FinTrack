// The databases the patterns, projection and budgets sections run the website's code on: the demo,
// plus small made-up ones that reach the branches the demo's data doesn't (an empty database, one
// transaction, under 14 days of history, a month of net refunds, a leap year, a year boundary, ties).
//
// This is a helper, not a section (it lives next to lib.mjs, not in sections/). Each section saves the
// made-up input ({ meta, txns }) with its answers, so the Kotlin tests can build exactly the same database.
// Everything here is deterministic: the "random" days come from a small seeded generator.

import { importWebModule, loadDemoDatabase, readDemoJson } from './lib.mjs';

/* -------------------------------------------------------------------------- */
/* Made-up files                                                              */
/* -------------------------------------------------------------------------- */

const MADE_UP_META = {
  schema: 1,
  updated: '2026-10-16T02:55:00-05:00',
  owner: 'Test Owner',
  accounts: [{ id: 'chk', name: 'Test Checking', inst: 'Test Bank', type: 'checking', mask: '1111', bal: 1000 }],
  categories: [
    { name: 'Groceries', kind: 'spend', group: 'Food' },
    { name: 'Dining Out', kind: 'spend', group: 'Food' },
    { name: 'Coffee & Snacks', kind: 'spend', group: 'Food' },
    { name: 'Shopping', kind: 'spend', group: 'Shopping' },
    { name: 'Entertainment', kind: 'spend', group: 'Fun' },
    { name: 'Transport', kind: 'spend', group: 'Getting Around' },
    { name: 'Family Support', kind: 'family', group: 'Money In' },
    { name: 'Paybacks', kind: 'income', group: 'Money In' },
    { name: 'Transfer', kind: 'transfer', group: 'Excluded' },
  ],
  months: [],
};

const SPENDING_CATEGORIES = ['Groceries', 'Dining Out', 'Coffee & Snacks', 'Shopping', 'Entertainment', 'Transport'];

/** A small seeded random generator (a linear congruential one): the same seed always gives the same numbers in 0–1. */
function makeRandom(seed) {
  let state = seed >>> 0;
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 4294967296;
  };
}

const twoDigits = (number) => String(number).padStart(2, '0');
const toCents = (amount) => Math.round(amount * 100) / 100;

/** "2026-10-16" plus some days, worked out in UTC so it can't be thrown by a daylight-saving change. */
function plusDays(isoDate, count) {
  const date = new Date(`${isoDate}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
}

/** Times that sit right on the edges of the time-of-day bands. */
const EDGE_TIMES = ['00:00', '04:59', '05:00', '10:59', '11:00', '13:59', '14:00', '16:59', '17:00', '20:59', '21:00', '23:59'];

/**
 * Makes a stretch of ordinary-looking days, from `first` to `last`: 0 to 3 transactions a day. Most are
 * purchases (about half with a time, some right on a band edge), with now and then a refund, a reversed
 * charge, a pending one, money in, a transfer, a split purchase, and a big purchase on the 1st of each month.
 */
function generateDays({ first, last, seed, withExtras = true }) {
  const random = makeRandom(seed);
  const txns = [];
  let nextId = 1;
  const add = (fields) => txns.push({ id: `t${seed}-${nextId++}`, acct: 'chk', desc: `BANK ${nextId}`, status: '', ...fields });

  for (let date = first; date <= last; date = plusDays(date, 1)) {
    const isFirstOfMonth = date.endsWith('-01');
    // The very first day always has a purchase, so the history starts on the day asked for.
    const count = date === first ? 1 + Math.floor(random() * 2) : Math.floor(random() * 3.3);

    for (let index = 0; index < count; index++) {
      const category = SPENDING_CATEGORIES[Math.floor(random() * SPENDING_CATEGORIES.length)];
      const amount = toCents(3 + random() * random() * 70);
      const hasTime = random() < 0.55;
      const time = hasTime ? (random() < 0.3 ? EDGE_TIMES[Math.floor(random() * EDGE_TIMES.length)] : `${twoDigits(Math.floor(random() * 24))}:${twoDigits(Math.floor(random() * 60))}`) : undefined;
      const merchant = `Shop ${Math.floor(random() * 9)}`;
      const roll = random();

      if (withExtras && roll < 0.05) {
        add({ date, time, merchant, kind: 'refund', cat: category, amt: amount });
      } else if (withExtras && roll < 0.07) {
        add({ date, time, merchant, kind: 'spend', cat: category, amt: -amount, status: 'reversed' });
      } else if (withExtras && roll < 0.09) {
        add({ date, time, merchant, kind: 'spend', cat: category, amt: -amount, status: 'pending' });
      } else if (withExtras && roll < 0.11) {
        add({ date, time, merchant: 'Employer', kind: 'income', cat: 'Paybacks', amt: toCents(amount * 4) });
      } else if (withExtras && roll < 0.13) {
        add({ date, time, merchant: 'Moved', kind: 'transfer', cat: 'Transfer', amt: -toCents(amount * 3) });
      } else if (withExtras && roll < 0.15) {
        add({ date, time, merchant: 'Home', kind: 'family', cat: 'Family Support', amt: toCents(amount * 5) });
      } else if (withExtras && roll < 0.18) {
        // One purchase counted as two parts (a split's amounts are plain sizes, with no sign).
        const groceriesPart = toCents(amount * 0.6);
        const shoppingPart = toCents(amount * 0.4);
        add({
          date, time, merchant: 'Big Store', kind: 'spend', cat: 'Groceries', amt: -toCents(groceriesPart + shoppingPart),
          split: [{ kind: 'spend', cat: 'Groceries', amt: groceriesPart }, { kind: 'spend', cat: 'Shopping', amt: shoppingPart }],
        });
      } else {
        add({ date, time, merchant, kind: 'spend', cat: category, amt: -amount });
      }
    }

    // One big purchase on the 1st of each month, so there is always a day worth trimming.
    if (withExtras && isFirstOfMonth && date !== first) {
      add({ date, merchant: 'Big Purchase', kind: 'spend', cat: 'Shopping', amt: -612.5 });
    }
  }
  return txns;
}

/** The same purchases in three categories every day, so their budgets tie. */
function generateTies({ first, last }) {
  const txns = [];
  let nextId = 1;
  for (let date = first; date <= last; date = plusDays(date, 1)) {
    for (const category of ['Groceries', 'Shopping', 'Entertainment']) {
      txns.push({ id: `ties-${nextId++}`, acct: 'chk', date, merchant: `Shop ${category}`, desc: 'TIE', kind: 'spend', cat: category, amt: -5, status: '' });
    }
  }
  return txns;
}

/** A month where refunds outweigh purchases: spending so far is below zero. */
function refundHeavyMonth() {
  return [
    { id: 'r1', acct: 'chk', date: '2026-10-01', time: '09:30', merchant: 'Shoe Shop', desc: 'SHOES', kind: 'spend', cat: 'Shopping', amt: -20, status: '' },
    { id: 'r2', acct: 'chk', date: '2026-10-02', time: '10:15', merchant: 'Shoe Shop', desc: 'RETURN', kind: 'refund', cat: 'Shopping', amt: 200, status: '' },
    { id: 'r3', acct: 'chk', date: '2026-10-03', merchant: 'Cafe', desc: 'CAFE', kind: 'spend', cat: 'Coffee & Snacks', amt: -4.5, status: '' },
    { id: 'r4', acct: 'chk', date: '2026-10-04', merchant: 'Cafe', desc: 'CAFE', kind: 'refund', cat: 'Coffee & Snacks', amt: 4.5, status: '' },
  ];
}

const SINGLE_PURCHASE = [
  { id: 's1', acct: 'chk', date: '2026-10-16', time: '13:39', merchant: 'Lunch Place', desc: 'LUNCH', kind: 'spend', cat: 'Dining Out', amt: -12.5, status: '' },
];

/** Half-cent amounts, which are the cases where the rounding rule shows (Math.round rounds halves up). */
const HALF_CENT_AMOUNTS = [
  { id: 'h1', acct: 'chk', date: '2026-10-01', time: '08:00', merchant: 'A', desc: 'A', kind: 'spend', cat: 'Groceries', amt: -0.125, status: '' },
  { id: 'h2', acct: 'chk', date: '2026-10-02', time: '08:00', merchant: 'B', desc: 'B', kind: 'spend', cat: 'Groceries', amt: -0.375, status: '' },
  { id: 'h3', acct: 'chk', date: '2026-10-03', time: '08:00', merchant: 'C', desc: 'C', kind: 'spend', cat: 'Dining Out', amt: -2.675, status: '' },
  { id: 'h4', acct: 'chk', date: '2026-10-04', time: '08:00', merchant: 'D', desc: 'D', kind: 'spend', cat: 'Dining Out', amt: -1.005, status: '' },
  { id: 'h5', acct: 'chk', date: '2026-10-05', merchant: 'E', desc: 'E', kind: 'refund', cat: 'Groceries', amt: 0.125, status: '' },
];

/* -------------------------------------------------------------------------- */
/* The datasets                                                               */
/* -------------------------------------------------------------------------- */

/**
 * Every database the three sections run on, each as:
 *   { name, input,      // null for the demo, otherwise { meta, txns } (what the Kotlin test builds from)
 *     database,         // the website's built database
 *     today,            // referenceDate(database): where "no `to`" ranges end
 *     todays }          // the days the "how are we doing" functions are run for
 */
export async function loadDatasets() {
  const { buildDatabase } = await importWebModule('data/records.js');
  const { referenceDate } = await importWebModule('finance/spending.js');

  const made = (name, txns, todays) => {
    const meta = { ...MADE_UP_META };
    const input = { meta, txns };
    const database = buildDatabase({ meta, txns, source: 'drive', fetchedAt: '2026-10-16T08:00:00Z' });
    return { name, input, database, today: referenceDate(database), todays };
  };

  const demoDatabase = await loadDemoDatabase();
  const demo = {
    name: 'demo',
    input: null,
    database: demoDatabase,
    today: referenceDate(demoDatabase),
    todays: ['2026-10-16', '2026-10-01', '2026-10-31', '2026-09-30', '2026-08-15', '2026-07-20', '2026-07-03', '2026-11-03'],
  };

  return [
    demo,
    made('empty', [], ['2026-10-16', '2026-10-31']),
    made('single purchase', SINGLE_PURCHASE, ['2026-10-16', '2026-10-20', '2026-11-02']),
    made('under 14 days of history', generateDays({ first: '2026-10-05', last: '2026-10-12', seed: 7 }), ['2026-10-12', '2026-10-06', '2026-10-31', '2026-10-05']),
    made('refunds outweigh purchases', refundHeavyMonth(), ['2026-10-10', '2026-10-04', '2026-10-31']),
    made('half cents', HALF_CENT_AMOUNTS, ['2026-10-05', '2026-10-20']),
    made('long history', generateDays({ first: '2026-05-01', last: '2026-10-20', seed: 12345 }), ['2026-10-16', '2026-10-01', '2026-10-31', '2026-09-30', '2026-06-15', '2026-05-01', '2026-05-20', '2026-12-31']),
    made('data starts mid-month', generateDays({ first: '2026-07-15', last: '2026-10-16', seed: 99 }), ['2026-10-16', '2026-08-20', '2026-07-31']),
    made('across a year boundary', generateDays({ first: '2026-10-01', last: '2027-01-20', seed: 2027 }), ['2027-01-10', '2027-01-31', '2027-01-01', '2026-12-15']),
    made('leap year', generateDays({ first: '2028-01-01', last: '2028-03-05', seed: 29 }), ['2028-02-29', '2028-02-15', '2028-03-01', '2028-01-31']),
    made('tied budgets', generateTies({ first: '2026-07-01', last: '2026-10-16' }), ['2026-10-16', '2026-09-30', '2026-10-31']),
  ];
}

/* -------------------------------------------------------------------------- */
/* Budgets to try                                                             */
/* -------------------------------------------------------------------------- */

/** The demo's own budgets, straight from public/demo/app-settings.json. */
export function demoBudgets() {
  return readDemoJson('app-settings.json').budgets;
}

/**
 * The budgets every "how are we doing" function is tried with: { name, budgets }, where budgets is
 * { total, categories } as in the settings. Some hold limits that must be ignored (0, negative).
 */
export function budgetSets() {
  return [
    { name: 'demo budgets', budgets: demoBudgets() },
    { name: 'tight', budgets: { total: 300, categories: { Groceries: 60, 'Dining Out': 20, Shopping: 15, Entertainment: 10, 'Coffee & Snacks': 5 } } },
    { name: 'total only', budgets: { total: 800, categories: {} } },
    { name: 'none', budgets: { total: null, categories: {} } },
    { name: 'limits that are ignored', budgets: { total: -5, categories: { Nothing: 50, Groceries: 0, Transport: -10 } } },
    { name: 'generous', budgets: { total: 100000, categories: { Groceries: 100000, Shopping: 100000 } } },
    { name: 'tied categories', budgets: { total: 120, categories: { Groceries: 100, Shopping: 100, Entertainment: 100 } } },
    { name: 'tied categories, other order', budgets: { total: 120, categories: { Entertainment: 100, Shopping: 100, Groceries: 100 } } },
    { name: 'tied and tight', budgets: { total: 45, categories: { Entertainment: 50, Groceries: 50, Shopping: 50 } } },
  ];
}

/**
 * The months to look at when working out "how are we doing" on `today`: the month it is, the one before and
 * the one after (a past and a future month), and, for the first of the days given, every month with data.
 */
export async function monthsToCheck(database, today, includeAllDataMonths) {
  const { addMonths } = await importWebModule('core/format.js');
  const thisMonth = today.slice(0, 7);
  const months = new Set([addMonths(thisMonth, -2), addMonths(thisMonth, -1), thisMonth, addMonths(thisMonth, 1)]);
  if (includeAllDataMonths) for (const month of database.months) months.add(month);
  return [...months].sort();
}

/** A Map can't be written as JSON; a list of [key, value] pairs can, and it keeps the order. */
export function pairsOf(map) {
  return [...map.entries()];
}
