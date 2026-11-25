// Small made-up databases for the streaks section. The demo alone leaves many branches untested (no sync gap,
// no card gap, a refund-only day, a split purchase, a category with exactly three purchases...), so each
// scenario here builds a tiny history that exercises one of them.
//
// A scenario is { name, todays, input }:
//   todays  the days the website's answers are worked out for ("today" in each run)
//   input   { meta, txns, source, fetchedAt }: what buildDatabase (website) takes. It is written into the
//           answers as it is, so the Kotlin tests can build exactly the same database.
//
// This file is only a helper: export-web-answers.mjs runs the files in ./sections, not this one.

import { readDemoJson } from './lib.mjs';
import { shiftDays } from './recurring-scenarios.mjs';

const DEMO_META = readDemoJson('meta.json');

/**
 * The demo's categories, plus a few made up to try the name ordering ("apple pie" must sort before
 * "Zebra Treats", and "apple pie" before "Apple Pie"), a spending category with no group, and a category
 * that is money in. "Mystery" is deliberately missing, so it falls back to the Other group.
 */
const CATEGORIES = [
  ...DEMO_META.categories,
  { name: 'apple pie', kind: 'spend', group: 'Food' },
  { name: 'Apple Pie', kind: 'spend', group: 'Food' },
  { name: 'Zebra Treats', kind: 'spend', group: 'Fun' },
  { name: 'banana split', kind: 'spend', group: 'Food' },
  { name: 'Mixed 10', kind: 'spend', group: 'Fun' },
  { name: 'Mixed 2', kind: 'spend', group: 'Fun' },
  { name: 'No Group Place', kind: 'spend', group: '' },
  { name: 'Side Gig', kind: 'income', group: 'Money In' },
];

/** A checking account, a savings account and a card. */
const ACCOUNTS = [
  { id: 'chk', name: 'Test Checking', inst: 'Test Bank', type: 'checking', mask: '0001', bal: 2000, as_of: '2026-10-16' },
  { id: 'sav', name: 'Test Savings', inst: 'Test Bank', type: 'savings', mask: '0002', bal: 500, avail: 495, as_of: '2026-10-16' },
  { id: 'card', name: 'Test Card', inst: 'Test Card Co', type: 'credit', mask: '0003', bal: -100, avail: 2900, limit: 3000, as_of: '2026-10-16' },
];

/** A little deterministic random number generator, so everyday spending is the same every run. */
function randomNumbers(seed) {
  let state = seed;
  return () => {
    state = (state * 1664525 + 1013904223) % 4294967296;
    return state / 4294967296;
  };
}

/** What a scenario's code uses to add transactions. */
function newBuilder() {
  const txns = [];

  const add = (fields) => {
    txns.push({ id: `t${String(txns.length + 1).padStart(4, '0')}`, acct: 'chk', time: '', desc: '', note: '', status: '', ...fields });
  };

  const builder = {
    txns,

    /** A purchase: money out of checking (amount is the positive size). */
    spend(date, merchant, amount, options = {}) {
      add({ date, merchant, amt: -amount, kind: 'spend', cat: options.cat ?? 'Dining Out', status: options.status ?? '', acct: options.acct ?? 'chk', split: options.split });
    },

    /** A refund: money back into checking. */
    refund(date, merchant, amount, options = {}) {
      add({ date, merchant, amt: amount, kind: 'refund', cat: options.cat ?? 'Dining Out', acct: options.acct ?? 'chk', status: options.status ?? '' });
    },

    /** Any other transaction: money in, a transfer, a card payment, investing, tuition, a void. */
    other(date, merchant, amount, kind, cat, options = {}) {
      add({ date, merchant, amt: amount, kind, cat, acct: options.acct ?? 'chk', status: options.status ?? '', split: options.split });
    },

    /** A purchase on each date. */
    spendOn(dates, merchant, amount, options = {}) {
      for (const date of dates) builder.spend(date, merchant, amount, options);
    },

    /**
     * Everyday purchases on most days between two dates: each day is quiet with chance `quietChance`.
     * The category is picked from `categories`.
     */
    everyday(fromDate, toDate, seed, { quietChance = 0.4, categories = ['Dining Out', 'Groceries', 'Shopping'], acct = 'chk' } = {}) {
      const next = randomNumbers(seed);
      for (let date = fromDate; date <= toDate; date = shiftDays(date, 1)) {
        if (next() < quietChance) continue;
        const cat = categories[Math.floor(next() * categories.length)];
        const amount = Math.round((3 + next() * 40) * 100) / 100;
        builder.spend(date, `Shop ${cat}`, amount, { cat, acct });
      }
    },
  };
  return builder;
}

/** `count` dates `gapDays` apart, starting on `firstDate`. */
function everyNDays(firstDate, gapDays, count) {
  return Array.from({ length: count }, (_, index) => shiftDays(firstDate, gapDays * index));
}

/** The first day of each of `count` months, starting with the month of `firstDate` (used for rent). */
function firstOfEachMonth(firstDate, count) {
  const [year, month] = firstDate.split('-').map(Number);
  return Array.from({ length: count }, (_, index) => {
    const date = new Date(Date.UTC(year, month - 1 + index, 1));
    return date.toISOString().slice(0, 10);
  });
}

/* -------------------------------------------------------------------------- */
/* The scenarios                                                              */
/* -------------------------------------------------------------------------- */

const scenarios = [];

/**
 * Adds a scenario. `fill(builder)` adds its transactions.
 *   updated  when the database says it was last synced (the website's meta.updated)
 *   card     the card's details as meta.json holds them (acct, itemized_since, snapshots, gaps), or none
 */
function scenario(name, todays, fill, { updated = '2026-10-16T02:55:00-05:00', card } = {}) {
  const builder = newBuilder();
  fill(builder);

  const meta = { schema: 1, updated, owner: 'Test', accounts: ACCOUNTS, categories: CATEGORIES, external: {}, months: [] };
  if (card) meta.card = card;
  scenarios.push({ name, todays, input: { meta, txns: builder.txns, source: 'drive', fetchedAt: '2026-10-16T08:00:00Z' } });
}

/** A snapshot of the card's balance, as meta.json keeps it. */
function snapshot(at) {
  return { at, avail: 2200.1, owed: 799.9, file: 'shot' };
}

// --- Nothing, or almost nothing --------------------------------------------

scenario('no transactions', ['2026-10-16'], () => {});

scenario('history starts after today', ['2026-10-16', '2026-10-20', '2026-10-21'], (b) => {
  b.spend('2026-10-20', 'Late Cafe', 5);
});

scenario('a single purchase', ['2026-10-10', '2026-10-11', '2026-10-12', '2026-10-16'], (b) => {
  b.spend('2026-10-10', 'Only Cafe', 5);
});

scenario('a single transaction that is not a purchase', ['2026-10-16'], (b) => {
  b.other('2026-10-10', 'Paycheck', 500, 'income', 'Paybacks');
});

// --- Runs: best, current, ties ---------------------------------------------

scenario('quiet week then a purchase', ['2026-10-16', '2026-10-09', '2026-10-08'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-08', 'Cafe', 5);
  b.spend('2026-10-15', 'Cafe', 5);
});

scenario('equal runs: the latest one is the best', ['2026-10-16', '2026-10-13'], (b) => {
  b.spendOn(everyNDays('2026-09-01', 4, 9), 'Cafe', 6); // runs of 3 quiet days between purchases
});

scenario('a longer early run beats a later shorter one', ['2026-10-16'], (b) => {
  b.spend('2026-08-01', 'Cafe', 5);
  b.spend('2026-08-12', 'Cafe', 5); // 10 quiet days
  b.spend('2026-08-16', 'Cafe', 5); // 3 quiet days
  b.spend('2026-10-10', 'Cafe', 5); // long quiet stretch, then 5 quiet days to Oct 15
});

scenario('spent today and spent yesterday', ['2026-10-16', '2026-10-15'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-15', 'Cafe', 5);
  b.spend('2026-10-16', 'Cafe', 5);
});

scenario('purchases every single day', ['2026-10-16'], (b) => {
  b.spendOn(everyNDays('2026-10-01', 1, 16), 'Cafe', 5);
});

// --- What the app can know: sync and card ----------------------------------

scenario('the sync is a few days behind', ['2026-10-16', '2026-10-12', '2026-10-11', '2026-10-10', '2026-10-09'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-05', 'Cafe', 5);
}, { updated: '2026-10-10T02:55:00-05:00' });

scenario('the sync is later than today', ['2026-10-16', '2026-10-05'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-03', 'Cafe', 5);
}, { updated: '2026-10-25T02:55:00-05:00' });

scenario('no sync date at all', ['2026-10-16', '2026-10-05'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-03', 'Cafe', 5);
}, { updated: '' });

scenario('the sync date is a plain day', ['2026-10-16', '2026-10-13'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-03', 'Cafe', 5);
}, { updated: '2026-10-12' });

scenario('the sync is in an earlier month than today', ['2026-10-16', '2026-10-02'], (b) => {
  b.spend('2026-09-01', 'Cafe', 5);
  b.spend('2026-09-20', 'Cafe', 5);
}, { updated: '2026-09-28T02:55:00-05:00' });

scenario('today is the first of the month', ['2026-10-01', '2026-10-02'], (b) => {
  b.everyday('2026-08-20', '2026-10-02', 31, { quietChance: 0.5 });
}, { updated: '2026-10-01T02:55:00-05:00' });

scenario('card: the newest snapshot limits it', ['2026-10-16', '2026-10-12', '2026-10-13'], (b) => {
  b.spend('2026-09-05', 'Cafe', 5);
  b.spend('2026-09-20', 'Card Cafe', 7, { acct: 'card' });
  b.spend('2026-10-09', 'Card Cafe', 7, { acct: 'card' });
}, { card: { acct: 'card', limit: 3000, itemized_since: '2026-09-01', snapshots: [snapshot('2026-10-12T08:00')], gaps: [] } });

scenario('card: a card transaction newer than the snapshot limits it', ['2026-10-16', '2026-10-14', '2026-10-15'], (b) => {
  b.spend('2026-09-05', 'Cafe', 5);
  b.spend('2026-10-14', 'Card Cafe', 7, { acct: 'card' });
}, { card: { acct: 'card', limit: 3000, itemized_since: '2026-09-01', snapshots: [snapshot('2026-10-10T08:00')], gaps: [] } });

scenario('card: its limit ties with the sync', ['2026-10-16'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-02', 'Card Cafe', 7, { acct: 'card' });
}, { updated: '2026-10-13T02:55:00-05:00', card: { acct: 'card', limit: 3000, itemized_since: '2026-09-01', snapshots: [snapshot('2026-10-13T08:00')], gaps: [] } });

scenario('card: the sync is earlier than the card, so the sync limits it', ['2026-10-16'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-14', 'Card Cafe', 7, { acct: 'card' });
}, { updated: '2026-10-10T02:55:00-05:00', card: { acct: 'card', limit: 3000, itemized_since: '2026-09-01', snapshots: [], gaps: [] } });

scenario('card: nothing on it yet', ['2026-10-16'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
}, { card: { acct: 'card', limit: 3000, itemized_since: '', snapshots: [], gaps: [] } });

scenario('card: snapshots out of order and one with no time stamp', ['2026-10-16'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
}, { card: { acct: 'card', limit: 3000, itemized_since: '2026-09-15', snapshots: [snapshot('2026-10-12T08:00'), snapshot('2026-10-05T08:00'), snapshot('')], gaps: [] } });

scenario('card: gaps in the screenshots', ['2026-10-16', '2026-09-30'], (b) => {
  b.everyday('2026-08-25', '2026-10-16', 77, { quietChance: 0.6 });
  b.spend('2026-09-12', 'Gap Cafe', 9); // a purchase inside a gap still counts as spent
}, {
  card: {
    acct: 'card', limit: 3000, itemized_since: '2026-08-30',
    snapshots: [snapshot('2026-10-17T08:00')],
    gaps: [
      { from: '2026-09-10', to: '2026-09-14', note: 'missing screenshots' },
      { from: '2026-09-20', to: '2026-09-20' }, // a one-day gap
      { from: '2026-10-01' }, // no end: left out
      null,
    ],
  },
});

scenario('card: itemizing began after the history did', ['2026-10-16'], (b) => {
  b.spend('2026-09-01', 'Cafe', 5);
  b.spend('2026-09-30', 'Cafe', 5);
}, { card: { acct: 'card', limit: 3000, itemized_since: '2026-09-20', snapshots: [snapshot('2026-10-17T08:00')], gaps: [] } });

// --- Bills that bill by themselves -----------------------------------------

scenario('rent and a subscription do not break a streak', ['2026-10-16', '2026-10-02', '2026-09-20'], (b) => {
  b.spendOn(firstOfEachMonth('2026-06-01', 5), 'Rent Co', 800, { cat: 'Housing' });
  b.spendOn(['2026-06-14', '2026-07-14', '2026-08-14', '2026-09-14', '2026-10-14'], 'Stream Co', 12.99, { cat: 'Bills & Subscriptions' });
  b.spend('2026-09-05', 'Cafe', 6);
  b.spend('2026-08-05', 'Cafe', 6);
});

scenario('a bill day with another purchase is a spent day', ['2026-10-16'], (b) => {
  b.spendOn(firstOfEachMonth('2026-06-01', 5), 'Rent Co', 800, { cat: 'Housing' });
  b.spend('2026-09-01', 'Cafe', 6);
  b.spend('2026-08-14', 'Cafe', 6);
});

scenario('a charge outside half to double the bill is not the bill', ['2026-10-16'], (b) => {
  b.spendOn(firstOfEachMonth('2026-06-01', 5), 'Gym Co', 40, { cat: 'Health & Fitness' });
  b.spend('2026-07-10', 'Gym Co', 20); // exactly half: still the bill
  b.spend('2026-08-10', 'Gym Co', 19.99); // just under half
  b.spend('2026-09-10', 'Gym Co', 80); // exactly double: still the bill
  b.spend('2026-09-20', 'Gym Co', 80.01); // just over double
});

scenario('bill merchants that differ only in case are one merchant', ['2026-10-16'], (b) => {
  b.spend('2026-06-08', 'Stream Co', 10);
  b.spend('2026-07-08', 'STREAM CO ', 10);
  b.spend('2026-08-08', 'stream co', 10);
  b.spend('2026-09-08', 'Stream Co', 10);
  b.spend('2026-10-08', 'Stream Co', 10);
});

scenario('a bill that stopped is still forgiven for its old months', ['2026-10-16'], (b) => {
  b.spendOn(['2026-04-05', '2026-05-05', '2026-06-05', '2026-07-05'], 'Old Plan', 15, { cat: 'Bills & Subscriptions' });
  b.spend('2026-05-20', 'Cafe', 6);
});

// --- What counts as a purchase ---------------------------------------------

scenario('refunds, reversed, pending and money moving are not (or are) purchases', ['2026-10-16', '2026-10-12'], (b) => {
  b.spend('2026-10-01', 'Cafe', 8);
  b.refund('2026-10-02', 'Cafe', 8); // a refund-only day
  b.spend('2026-10-03', 'Cafe', 8, { status: 'reversed' });
  b.spend('2026-10-04', 'Cafe', 8, { status: 'pending' });
  b.other('2026-10-05', 'Paycheck', 900, 'income', 'Paybacks');
  b.other('2026-10-06', 'To Savings', -100, 'transfer', 'Transfer');
  b.other('2026-10-07', 'Card Payment', -100, 'card_payment', 'Card Payment');
  b.other('2026-10-08', 'Broker', -100, 'invest', 'Investing');
  b.other('2026-10-09', 'University', -1000, 'tuition', 'Tuition');
  b.other('2026-10-10', 'Void', -1, 'void', 'Void');
  b.other('2026-10-11', 'Family', 400, 'family', 'Family Support');
  b.spend('2026-10-12', 'Cafe', 8);
  b.spend('2026-10-12', 'Cafe Two', 4);
  b.refund('2026-10-12', 'Cafe', 3); // a purchase and a refund the same day: still a spent day
  b.spend('2026-10-14', 'Cafe', 0.4);
});

scenario('a refund that is bigger than the purchase the same day', ['2026-10-16'], (b) => {
  b.spend('2026-10-05', 'Shop', 10, { cat: 'Shopping' });
  b.refund('2026-10-05', 'Shop', 30, { cat: 'Shopping' });
  b.refund('2026-10-09', 'Shop', 15, { cat: 'Shopping' });
});

scenario('split purchases', ['2026-10-16', '2026-10-10'], (b) => {
  b.spend('2026-10-02', 'Big Store', 30, { split: [{ kind: 'spend', cat: 'Groceries', amt: 20 }, { kind: 'spend', cat: 'Dining Out', amt: 10 }] });
  b.spend('2026-10-04', 'Big Store', 30, { split: [{ kind: 'spend', cat: 'Groceries', amt: 20 }, { kind: 'transfer', cat: 'Transfer', amt: 10 }] });
  b.spend('2026-10-06', 'Big Store', 30, { split: [{ kind: 'transfer', cat: 'Transfer', amt: 30 }] });
  b.spend('2026-10-08', 'Big Store', 30, { split: [{ kind: 'spend', cat: 'Groceries', amt: 15 }, { kind: 'spend', cat: 'Groceries', amt: 15 }] });
  b.spend('2026-10-09', 'Big Store', 30, { split: [{ kind: 'spend', cat: 'Dining Out', amt: 25 }, { kind: 'refund', cat: 'Groceries', amt: 5 }] });
  b.spend('2026-10-12', 'Big Store', 30, { split: [{ kind: 'income', cat: 'Paybacks', amt: 5 }, { kind: 'spend', cat: 'Shopping', amt: 25 }] });
});

scenario('charges after today are ignored', ['2026-10-10', '2026-10-16'], (b) => {
  b.spend('2026-10-01', 'Cafe', 5);
  b.spend('2026-10-12', 'Cafe', 5);
  b.spend('2026-10-14', 'Cafe', 5, { cat: 'Shopping' });
});

// --- Month counts ----------------------------------------------------------

scenario('this month and last month at the same point', ['2026-10-16', '2026-10-12', '2026-10-31', '2026-10-01'], (b) => {
  b.everyday('2026-08-01', '2026-10-20', 5, { quietChance: 0.55 });
}, { updated: '2026-10-31T02:55:00-05:00' });

scenario('history begins partway through last month', ['2026-10-16'], (b) => {
  b.everyday('2026-09-20', '2026-10-16', 6);
});

scenario('history begins on the first of last month', ['2026-10-16', '2026-10-01'], (b) => {
  b.everyday('2026-09-01', '2026-10-16', 7);
});

scenario('last month is shorter than the day we are at (a leap year)', ['2028-03-31', '2028-03-30', '2028-03-29', '2028-03-10'], (b) => {
  b.everyday('2028-01-15', '2028-04-02', 8, { quietChance: 0.5 });
}, { updated: '2028-04-02T02:55:00-05:00' });

scenario('last month is shorter than the day we are at (not a leap year)', ['2027-03-31', '2027-03-30', '2027-03-29', '2027-03-28'], (b) => {
  b.everyday('2027-01-15', '2027-04-02', 9, { quietChance: 0.5 });
}, { updated: '2027-04-02T02:55:00-05:00' });

scenario('a 30 day month before the 31st', ['2026-05-31', '2026-05-30', '2026-05-15'], (b) => {
  b.everyday('2026-03-20', '2026-06-02', 10, { quietChance: 0.5 });
}, { updated: '2026-06-02T02:55:00-05:00' });

scenario('across a year boundary', ['2027-01-05', '2027-01-31', '2027-02-01', '2027-02-10', '2026-12-31'], (b) => {
  b.everyday('2026-11-15', '2027-02-12', 2027, { quietChance: 0.5 });
}, { updated: '2027-02-12T02:55:00-05:00' });

scenario('around the leap day', ['2028-02-28', '2028-02-29', '2028-03-01', '2028-03-02'], (b) => {
  b.everyday('2028-02-20', '2028-03-05', 29, { quietChance: 0.5 });
}, { updated: '2028-03-05T02:55:00-05:00' });

// --- Categories ------------------------------------------------------------

scenario('a category needs three purchases', ['2026-10-16'], (b) => {
  b.spendOn(['2026-09-01', '2026-09-20'], 'Cafe', 5, { cat: 'Dining Out' }); // two purchases: no row
  b.spendOn(['2026-09-02', '2026-09-21', '2026-10-05'], 'Mart', 5, { cat: 'Groceries' }); // exactly three: a row
  b.spendOn(['2026-09-03', '2026-09-22', '2026-10-06', '2026-10-07'], 'Gift Shop', 5, { cat: 'Gifts' });
  b.spend('2026-09-04', 'Gift Shop', 5, { cat: 'Gifts', status: 'reversed' }); // reversed ones are not counted
});

scenario('categories that are not a choice, not listed, or not spending', ['2026-10-16'], (b) => {
  b.spendOn(['2026-09-01', '2026-09-20', '2026-10-05'], 'Landlord', 800, { cat: 'Housing' });
  b.spendOn(['2026-09-02', '2026-09-21', '2026-10-06'], 'Streams', 12, { cat: 'Bills & Subscriptions' });
  b.spendOn(['2026-09-03', '2026-09-22', '2026-10-07'], 'The Bank', 12, { cat: 'Fees & Taxes' });
  b.spendOn(['2026-09-04', '2026-09-23', '2026-10-08'], 'Mystery Shop', 12, { cat: 'Mystery' }); // not a listed category
  b.spendOn(['2026-09-05', '2026-09-24', '2026-10-09'], 'Gig Place', 12, { cat: 'Side Gig' }); // a money-in category
  b.spendOn(['2026-09-06', '2026-09-25', '2026-10-10'], 'Anywhere', 12, { cat: 'No Group Place' }); // listed, but no group
  b.spendOn(['2026-09-07', '2026-09-26', '2026-10-11'], 'Anywhere', 12, { cat: 'Other' });
  b.refund('2026-09-08', 'Shop', 5, { cat: 'Clothing' });
  b.refund('2026-09-27', 'Shop', 5, { cat: 'Clothing' });
  b.refund('2026-10-12', 'Shop', 5, { cat: 'Clothing' }); // refunds are not purchases
});

scenario('categories with the same streaks are ordered by name', ['2026-10-16', '2026-10-10'], (b) => {
  // Every category here is bought on the same days, so current and best streaks tie exactly.
  const names = ['Zebra Treats', 'apple pie', 'Apple Pie', 'banana split', 'Mixed 2', 'Mixed 10', 'Travel', 'Clothing', 'Gifts', 'Coffee & Snacks', 'Education'];
  for (const name of names) b.spendOn(['2026-09-01', '2026-09-10', '2026-10-02'], 'Same Day Shop', 5, { cat: name });
});

scenario('ordering by current streak, then best streak, then name', ['2026-10-16', '2026-10-12'], (b) => {
  b.spendOn(['2026-09-01', '2026-09-30', '2026-10-01'], 'A', 5, { cat: 'Groceries' }); // a long run in the middle, spent early in Oct
  b.spendOn(['2026-09-20', '2026-09-21', '2026-10-10'], 'B', 5, { cat: 'Shopping' }); // short best, recent
  b.spendOn(['2026-09-01', '2026-09-02', '2026-09-03'], 'C', 5, { cat: 'Travel' }); // long current
  b.spendOn(['2026-09-01', '2026-09-02', '2026-09-03'], 'D', 5, { cat: 'Education' }); // same as Travel
  b.spendOn(['2026-10-14', '2026-10-15', '2026-10-16'], 'E', 5, { cat: 'Gifts' }); // spent today: current 0
});

scenario('a category streak counts only that category', ['2026-10-16'], (b) => {
  b.spendOn(['2026-09-01', '2026-09-05', '2026-09-09', '2026-09-30'], 'Cafe', 5, { cat: 'Dining Out' });
  b.spendOn(['2026-09-02', '2026-09-03', '2026-09-04', '2026-09-20'], 'Mart', 5, { cat: 'Groceries' });
  b.refund('2026-09-12', 'Cafe', 5, { cat: 'Dining Out' });
  b.spend('2026-09-15', 'Cafe', 5, { cat: 'Dining Out', status: 'reversed' });
  b.spendOn(firstOfEachMonth('2026-06-01', 5), 'Gym Co', 40, { cat: 'Health & Fitness' }); // a bill: not forgiven inside its category
});

// --- Long, seeded histories ------------------------------------------------

scenario('a long history with bills, a card and gaps', ['2026-10-16', '2026-10-01', '2026-09-15', '2026-08-31', '2026-12-05'], (b) => {
  b.everyday('2026-05-01', '2026-10-16', 12345, { quietChance: 0.55, categories: ['Dining Out', 'Groceries', 'Shopping', 'Coffee & Snacks', 'Entertainment'] });
  b.everyday('2026-07-01', '2026-10-14', 777, { quietChance: 0.7, categories: ['Transport', 'Travel'], acct: 'card' });
  b.spendOn(firstOfEachMonth('2026-05-01', 6), 'Rent Co', 800, { cat: 'Housing' });
  b.spendOn(['2026-05-12', '2026-06-12', '2026-07-12', '2026-08-12', '2026-09-12', '2026-10-12'], 'Stream Co', 12.99, { cat: 'Bills & Subscriptions' });
}, {
  card: {
    acct: 'card', limit: 3000, itemized_since: '2026-07-01',
    snapshots: [snapshot('2026-10-15T08:00')],
    gaps: [{ from: '2026-08-10', to: '2026-08-14', note: 'a week of missing screenshots' }, { from: '2026-09-27', to: '2026-09-29', note: '' }],
  },
});

scenario('a long history with no card', ['2026-10-16', '2026-07-04', '2026-05-30'], (b) => {
  b.everyday('2026-02-01', '2026-10-16', 4242, { quietChance: 0.5, categories: ['Dining Out', 'Groceries', 'Gifts', 'Clothing'] });
}, { updated: '2026-10-14T02:55:00-05:00' });

/** All the scenarios, each { name, todays, input }. */
export const STREAK_SCENARIOS = scenarios;
