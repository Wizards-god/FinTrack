// Small made-up databases for the recurring and forecast sections. The demo alone leaves many branches
// untested (a trial charge, a bill on the 31st, a paycheck that is late...), so each scenario here builds a
// tiny history that exercises one of them.
//
// A scenario is { name, todays, input }:
//   todays  the days the website's answers are worked out for ("today" in each run)
//   input   { meta, txns, source, fetchedAt }: what buildDatabase (website) takes. It is written into the
//           answers as it is, so the Kotlin tests can build exactly the same database.
//
// This file is only a helper: export-web-answers.mjs runs the files in ./sections, not this one.

import { readDemoJson } from './lib.mjs';

/* -------------------------------------------------------------------------- */
/* Calendar days as text, without any time zone                               */
/* -------------------------------------------------------------------------- */

/** "2026-10-16" shifted by `count` days. */
export function shiftDays(isoDate, count) {
  const date = new Date(`${isoDate}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
}

/** The same day (or `dueDay`) `count` months later; a day the month doesn't have moves back to its last day. */
function shiftMonths(isoDate, count, dueDay) {
  const [year, month, day] = isoDate.split('-').map(Number);
  const target = new Date(Date.UTC(year, month - 1 + count, 1));
  const lastDay = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  target.setUTCDate(Math.min(dueDay ?? day, lastDay));
  return target.toISOString().slice(0, 10);
}

/* -------------------------------------------------------------------------- */
/* Building one scenario                                                      */
/* -------------------------------------------------------------------------- */

const DEMO_META = readDemoJson('meta.json');

/** The categories are the demo's, plus nothing: "Mystery" is deliberately missing so it falls back to the Other group. */
const CATEGORIES = DEMO_META.categories;

/** Accounts: a checking account, a savings account and a card, with the balances the scenario asks for. */
function accountsFor({ checking, savings, cardOwed }) {
  return [
    { id: 'chk', name: 'Test Checking', inst: 'Test Bank', type: 'checking', mask: '0001', bal: checking, as_of: '2026-10-16' },
    { id: 'sav', name: 'Test Savings', inst: 'Test Bank', type: 'savings', mask: '0002', bal: savings, avail: savings - 5, as_of: '2026-10-16' },
    { id: 'card', name: 'Test Card', inst: 'Test Card Co', type: 'credit', mask: '0003', bal: -cardOwed, avail: 3000 - cardOwed, limit: 3000, as_of: '2026-10-16' },
  ];
}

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
      add({ date, merchant, amt: -amount, kind: 'spend', cat: options.cat ?? 'Bills & Subscriptions', status: options.status ?? '', acct: options.acct ?? 'chk', split: options.split, time: options.time ?? '' });
    },

    /** A refund: money back into checking. */
    refund(date, merchant, amount, options = {}) {
      add({ date, merchant, amt: amount, kind: 'refund', cat: options.cat ?? 'Shopping' });
    },

    /** Money in: Family Support by default, or income. */
    deposit(date, merchant, amount, options = {}) {
      add({ date, merchant, amt: amount, kind: options.kind ?? 'family', cat: options.cat ?? 'Family Support', status: options.status ?? '', split: options.split });
    },

    /** A purchase on each date. `amounts` is one number for all of them, or one number per date. */
    spendOn(dates, merchant, amounts, options = {}) {
      dates.forEach((date, index) => builder.spend(date, merchant, Array.isArray(amounts) ? amounts[index] : amounts, options));
    },

    /** A deposit on each date. */
    depositOn(dates, merchant, amounts, options = {}) {
      dates.forEach((date, index) => builder.deposit(date, merchant, Array.isArray(amounts) ? amounts[index] : amounts, options));
    },

    /** Everyday purchases (groceries, coffee) on most days between two dates, with a few big days. */
    everyday(fromDate, toDate, seed, { bigDay } = {}) {
      const next = randomNumbers(seed);
      for (let date = fromDate; date <= toDate; date = shiftDays(date, 1)) {
        if (next() < 0.35) continue; // a quiet day
        const merchant = ['Corner Cafe', 'Fresh Mart', 'Bus Pass Kiosk', 'Late Slice'][Math.floor(next() * 4)];
        const amount = Math.round((3 + next() * 40) * 100) / 100;
        builder.spend(date, merchant, amount, { cat: merchant === 'Fresh Mart' ? 'Groceries' : 'Dining Out' });
      }
      if (bigDay) builder.spend(bigDay, 'Laptop Store', 1500, { cat: 'Shopping' });
    },
  };
  return builder;
}

/** `count` dates `gapDays` apart, starting on `firstDate`. */
export function everyNDays(firstDate, gapDays, count) {
  return Array.from({ length: count }, (_, index) => shiftDays(firstDate, gapDays * index));
}

/** `count` dates, one a month from `firstDate`, aiming for `dueDay` (default: the first date's own day). */
export function everyMonth(firstDate, count, dueDay) {
  return Array.from({ length: count }, (_, index) => shiftMonths(firstDate, index, dueDay));
}

/* -------------------------------------------------------------------------- */
/* The scenarios                                                              */
/* -------------------------------------------------------------------------- */

const scenarios = [];

/**
 * Adds a scenario. `fill(builder)` adds its transactions. `balances` set the accounts (the forecast starts
 * from the spendable money they add up to).
 */
function scenario(name, todays, fill, balances = {}) {
  const builder = newBuilder();
  fill(builder);

  const meta = {
    schema: 1,
    updated: '2026-10-16T02:55:00-05:00',
    owner: 'Test',
    accounts: accountsFor({ checking: 2000, savings: 500, cardOwed: 100, ...balances }),
    categories: CATEGORIES,
    external: {},
    months: [],
  };
  scenarios.push({ name, todays, input: { meta, txns: builder.txns, source: 'drive', fetchedAt: '2026-10-16T08:00:00Z' } });
}

// --- Rhythms ---------------------------------------------------------------

scenario('weekly bill, five charges', ['2026-09-20', '2026-10-01', '2026-10-16'], (b) => {
  b.spendOn(everyNDays('2026-08-30', 7, 5), 'Laundry Card', 6, { cat: 'Personal Care' });
});

scenario('weekly gaps of 6 and 8 days still fit', ['2026-10-10', '2026-10-16'], (b) => {
  b.spendOn(['2026-09-12', '2026-09-18', '2026-09-26', '2026-10-02', '2026-10-10'], 'Gym Locker', 4.5, { cat: 'Health & Fitness' });
});

scenario('two charges a week apart are not a weekly bill', ['2026-10-16'], (b) => {
  b.spendOn(['2026-10-02', '2026-10-09'], 'Saturday Market', 14);
});

scenario('every 2 weeks with three charges', ['2026-09-30', '2026-10-16', '2026-10-30'], (b) => {
  b.spendOn(everyNDays('2026-08-21', 14, 4), 'Cleaner Visit', 55, { cat: 'Other' });
});

scenario('gap of 9 days fits no schedule', ['2026-10-16'], (b) => {
  b.spendOn(['2026-08-30', '2026-09-08', '2026-09-17', '2026-09-26'], 'Odd Rhythm', 9);
});

scenario('monthly pair of the same amount', ['2026-10-16', '2026-11-20', '2026-12-30'], (b) => {
  b.spendOn(['2026-09-05', '2026-10-05'], 'Cloud Notes', 2.99);
});

scenario('monthly pair 1.5% apart passes, 3% apart fails', ['2026-10-16'], (b) => {
  b.spendOn(['2026-09-05', '2026-10-05'], 'Almost Same', [10, 10.15]);
  b.spendOn(['2026-09-07', '2026-10-07'], 'Not Same Enough', [10, 10.31]);
});

scenario('two charges in the same month are not monthly', ['2026-10-30'], (b) => {
  b.spendOn(['2026-10-01', '2026-10-27'], 'Same Month Shop', 20);
});

scenario('monthly bill with three charges and wobbling dates', ['2026-10-16', '2026-11-12'], (b) => {
  b.spendOn(['2026-07-03', '2026-08-04', '2026-09-02', '2026-10-05'], 'Phone Co', 25);
});

scenario('yearly bill', ['2026-10-16', '2027-09-01', '2027-11-20'], (b) => {
  b.spendOn(['2025-09-10', '2026-09-12'], 'Domain Renewal', 18, { cat: 'Education' });
});

scenario('yearly bill with a price rise', ['2026-10-16'], (b) => {
  b.spendOn(['2024-03-10', '2025-03-11', '2026-03-12'], 'Antivirus Annual', [29.99, 29.99, 39.99]);
});

scenario('bill due on the 31st', ['2026-03-02', '2026-04-15', '2026-05-01', '2026-06-05'], (b) => {
  b.spendOn(['2026-01-31', '2026-02-28', '2026-03-31'], 'Rent Co', 800, { cat: 'Housing' });
});

scenario('bill due on the 30th through February and a leap year', ['2028-03-05', '2028-04-01'], (b) => {
  b.spendOn(['2027-12-30', '2028-01-30', '2028-02-29'], 'Insurance Co', 120);
});

scenario('bill on the 28th stays on the 28th', ['2026-10-16'], (b) => {
  b.spendOn(['2026-08-28', '2026-09-28'], 'Storage Unit', 60);
});

// --- Prices ----------------------------------------------------------------

scenario('price went up once', ['2026-10-16', '2026-11-30'], (b) => {
  b.spendOn(everyMonth('2026-05-05', 6), 'StreamBox', [12.99, 12.99, 12.99, 14.99, 14.99, 14.99]);
});

scenario('price went up just now', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-06-05', 5), 'Music Plan', [9.99, 9.99, 9.99, 9.99, 11.99]);
});

scenario('second price rise compares with the price just before', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-06-08', 5), 'News Site', [12.99, 12.99, 14.99, 14.99, 16.99]);
});

scenario('price went down', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-06-08', 5), 'Cheaper Plan', [20, 20, 20, 20, 15]);
});

scenario('amount moves every time (electricity)', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-06-12', 5), 'Power Co', [61.2, 72.45, 58.1, 80.0, 69.9], { cat: 'Housing' });
});

scenario('charges within 25% of each other', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-07-10', 4), 'Water Co', [40, 44, 38, 46], { cat: 'Housing' });
});

scenario('price jumps more than double: not a bill', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-07-10', 4), 'Big Jump', [10, 10, 10, 25]);
});

scenario('price drops to less than half: not a bill', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-07-10', 4), 'Big Drop', [30, 30, 30, 10]);
});

scenario('old prices (more than a year ago) are not judged', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2025-04-03', 18), 'Old Plan', [5, 5, 5, 5, 5, 5, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8]);
});

scenario('tiny price change is not news', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-06-03', 5), 'Tax Moves It', [20, 20, 20, 20, 20.4]);
});

// --- Trials, doubles and restarts -----------------------------------------

scenario('trial charge then the real price', ['2026-10-16', '2026-11-15'], (b) => {
  b.spendOn(['2026-09-10', '2026-09-28', '2026-10-28'], 'FitTrack Plus', [0.99, 11.99, 11.99], { cat: 'Bills & Subscriptions' });
});

scenario('trial charge, only the first two charges so far', ['2026-10-16'], (b) => {
  b.spendOn(['2026-09-28', '2026-10-12'], 'FitTrack Plus', [0.99, 11.99]);
});

scenario('a trial-looking pair in Food is just shopping', ['2026-10-16'], (b) => {
  b.spendOn(['2026-08-28', '2026-09-28', '2026-10-28'], 'Cafe Luna', [1.5, 6, 6], { cat: 'Dining Out' });
});

scenario('trial followed by a purchase too soon', ['2026-10-16'], (b) => {
  b.spendOn(['2026-08-01', '2026-08-10', '2026-08-15'], 'Arcade App', [1, 9.99, 9.99]);
});

scenario('trial second charge exactly 3 and exactly 35 days later', ['2026-10-16'], (b) => {
  b.spendOn(['2026-07-01', '2026-07-04', '2026-08-03'], 'Edge Three', [0.5, 5, 5]);
  b.spendOn(['2026-07-01', '2026-08-05', '2026-09-05'], 'Edge Thirty Five', [0.5, 5, 5]);
  b.spendOn(['2026-07-01', '2026-08-06', '2026-09-06'], 'Edge Thirty Six', [0.5, 5, 5]);
});

scenario('first charge over $2 or second under 4 times the first is no trial', ['2026-10-16'], (b) => {
  b.spendOn(['2026-07-01', '2026-07-20', '2026-08-20'], 'Too Pricey First', [2.5, 12, 12]);
  b.spendOn(['2026-07-01', '2026-07-20', '2026-08-20'], 'Not Four Times', [1.5, 5, 5]);
});

scenario('double charge within 3 days is ignored', ['2026-10-16'], (b) => {
  b.spendOn(['2026-07-05', '2026-08-05', '2026-08-07', '2026-09-05', '2026-10-05', '2026-10-06'], 'Hosting Co', 15);
});

scenario('same amount every 3 days does not thin into a weekly bill', ['2026-10-16'], (b) => {
  b.spendOn(everyNDays('2026-09-01', 3, 12), 'Coffee Cart', 6, { cat: 'Dining Out' });
});

scenario('a charge a few days later at another amount is kept', ['2026-10-16'], (b) => {
  b.spendOn(['2026-08-05', '2026-09-05', '2026-09-07', '2026-10-05'], 'Utility Plus', [30, 30, 31, 30]);
});

scenario('a skipped month starts a new run (needs three charges)', ['2026-10-16'], (b) => {
  b.spendOn(['2026-02-05', '2026-03-05', '2026-04-05', '2026-06-20', '2026-07-20'], 'Restart Two', 9);
  b.spendOn(['2026-02-05', '2026-03-05', '2026-04-05', '2026-06-20', '2026-07-20', '2026-08-20'], 'Restart Three', 7);
});

// --- Late, lapsed and new ---------------------------------------------------

scenario('monthly bill that is on time, late, very late and lapsed', ['2026-10-04', '2026-10-05', '2026-10-06', '2026-10-20', '2026-10-23', '2026-10-24', '2026-11-30'], (b) => {
  b.spendOn(['2026-07-05', '2026-08-05', '2026-09-05'], 'Gym Plan', 30, { cat: 'Health & Fitness' });
});

scenario('weekly bill that stops', ['2026-09-30', '2026-10-10', '2026-10-13', '2026-10-14', '2026-10-16'], (b) => {
  b.spendOn(everyNDays('2026-08-01', 7, 5), 'Weekly Box', 12);
});

scenario('new subscription (and one that is too old to be new)', ['2026-10-16', '2026-11-15', '2026-12-10'], (b) => {
  b.spendOn(['2026-04-02', '2026-05-02', '2026-06-02'], 'Old Habit', 10);
  b.spendOn(['2026-09-14', '2026-10-14'], 'New Habit', 4.99);
  b.spendOn(['2026-09-30', '2026-10-30'], 'Brand New', 6.5);
});

scenario('history shorter than one cycle before the first charge', ['2026-10-30'], (b) => {
  b.spendOn(['2026-09-25', '2026-10-25'], 'Fresh Sub', 8);
});

// --- What counts as a purchase ---------------------------------------------

scenario('reversed and refunded charges', ['2026-10-16'], (b) => {
  b.spendOn(['2026-07-05', '2026-08-05', '2026-09-05'], 'Reversed Mid', 20);
  b.spend('2026-10-05', 'Reversed Mid', 20, { status: 'reversed' });
  b.spendOn(['2026-08-09', '2026-09-09', '2026-10-09'], 'Refunded Plan', 12);
  b.refund('2026-10-10', 'Refunded Plan', 12);
  b.spend('2026-09-15', 'Pending Only', 9, { status: 'pending' });
  b.spend('2026-10-15', 'Pending Only', 9, { status: 'pending' });
});

scenario('a split purchase counts only its spending part', ['2026-10-16'], (b) => {
  b.spend('2026-08-05', 'Split Shop', 30, { split: [{ kind: 'spend', cat: 'Groceries', amt: 20 }, { kind: 'transfer', cat: 'Transfer', amt: 10 }] });
  b.spend('2026-09-05', 'Split Shop', 30, { split: [{ kind: 'spend', cat: 'Groceries', amt: 20 }, { kind: 'transfer', cat: 'Transfer', amt: 10 }] });
  b.spend('2026-10-05', 'Split Shop', 20, { cat: 'Groceries' });
});

scenario('charges after today are ignored', ['2026-09-10', '2026-10-16'], (b) => {
  b.spendOn(['2026-07-05', '2026-08-05', '2026-09-05', '2026-10-05'], 'Later Charges', 14);
});

scenario('merchant names that differ only in case and spaces are one merchant', ['2026-10-16'], (b) => {
  b.spend('2026-08-05', 'Mama Z Club', 10);
  b.spend('2026-09-05', 'mama z club ', 10);
  b.spend('2026-10-05', ' MAMA Z CLUB', 10);
});

scenario('a category that is not listed falls back to Other', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-08-05', 3), 'Mystery Bill', 33, { cat: 'Mystery' });
});

scenario('equal monthly costs keep the order they were found in', ['2026-10-16'], (b) => {
  b.spendOn(everyMonth('2026-08-03', 3), 'First Equal', 10);
  b.spendOn(everyMonth('2026-08-04', 3), 'Second Equal', 10);
  b.spendOn(everyMonth('2026-08-06', 3), 'Bigger One', 50);
});

scenario('no transactions at all', ['2026-10-16'], () => {});

scenario('a single transaction', ['2026-10-16'], (b) => {
  b.spend('2026-10-10', 'One Shot', 12);
});

// --- Income and the forecast ------------------------------------------------

scenario('monthly family transfer and a monthly bill, with everyday spending', ['2026-09-20', '2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 11, { bigDay: '2026-08-14' });
  b.depositOn(everyMonth('2026-07-03', 4), 'Mom (monthly transfer)', 1200);
  b.spendOn(everyMonth('2026-07-06', 4), 'Phone Co', 25);
  b.spendOn(everyMonth('2026-07-01', 4), 'Rent Co', 650, { cat: 'Housing' });
});

scenario('weekly paycheck', ['2026-09-30', '2026-10-16'], (b) => {
  b.everyday('2026-08-01', '2026-10-16', 5);
  b.depositOn(everyNDays('2026-08-07', 7, 11), 'Campus Job', [310.5, 305, 312, 300, 311, 309, 308, 310, 307, 312, 309], { kind: 'income', cat: 'Other Income' });
});

scenario('paycheck every 2 weeks', ['2026-10-02', '2026-10-16'], (b) => {
  b.everyday('2026-07-15', '2026-10-16', 8);
  b.depositOn(everyNDays('2026-07-17', 14, 7), 'Lab Stipend', 640, { kind: 'income', cat: 'Other Income' });
});

scenario('month-end paycheck shows the true pay day', ['2026-03-05', '2026-03-31', '2026-04-10'], (b) => {
  b.everyday('2026-01-01', '2026-04-10', 3);
  b.depositOn(['2026-01-31', '2026-02-28', '2026-03-31'], 'Month End Pay', 2000, { kind: 'income', cat: 'Other Income' });
});

scenario('semi-monthly pay is not recognized', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 4);
  b.depositOn(['2026-08-01', '2026-08-15', '2026-09-01', '2026-09-15', '2026-10-01', '2026-10-15'], 'Twice A Month', 900, { kind: 'income', cat: 'Other Income' });
});

scenario('income that is late but not lapsed, and income that stopped', ['2026-10-10', '2026-10-16', '2026-10-25', '2026-11-30'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 9);
  b.depositOn(['2026-07-03', '2026-08-03', '2026-09-03'], 'Late Payer', 500);
  b.depositOn(['2026-04-03', '2026-05-03', '2026-06-03'], 'Stopped Payer', 400);
});

scenario('deposits too small, uneven, reversed or from two sources', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 21);
  b.depositOn(everyMonth('2026-07-10', 4), 'Bank Interest', 1.25, { kind: 'income', cat: 'Interest' });
  b.depositOn(everyMonth('2026-07-11', 4), 'Uneven Payer', [100, 300, 90, 520], { kind: 'income', cat: 'Other Income' });
  b.depositOn(everyMonth('2026-07-12', 3), 'Reversed Payer', 250, { status: 'reversed' });
  b.depositOn(everyMonth('2026-07-13', 4), 'Raise Payer', [200, 200, 260, 270], { kind: 'income', cat: 'Other Income' });
  b.depositOn(everyMonth('2026-07-20', 4), 'Roommate Rent', 400, { kind: 'income', cat: 'Paybacks' });
  b.depositOn(everyMonth('2026-07-21', 4), 'Mom', 300);
  b.deposit('2026-10-02', 'One Time Bonus', 500, { kind: 'income', cat: 'Bonuses & Rewards' });
});

scenario('split deposit counts only its income part', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 2);
  b.depositOn(everyMonth('2026-07-08', 4), 'Wire From Home', 3000, { split: [{ kind: 'tuition', cat: 'Tuition', amt: 2500 }, { kind: 'family', cat: 'Family Support', amt: 500 }] });
});

scenario('two deposits in one month are not a monthly income', ['2026-10-30'], (b) => {
  b.everyday('2026-09-01', '2026-10-30', 6);
  b.depositOn(['2026-10-01', '2026-10-27'], 'Odd Pair', 700);
});

scenario('bills push spendable below zero', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 13);
  b.spendOn(everyMonth('2026-07-20', 4), 'Tuition Fee Plan', 700, { cat: 'Education' });
}, { checking: 600, savings: 0, cardOwed: 50 });

scenario('spendable is already below zero', ['2026-10-16'], (b) => {
  b.everyday('2026-08-01', '2026-10-16', 17);
}, { checking: 40, savings: 0, cardOwed: 300 });

scenario('tight: dips under the cushion but stays above zero', ['2026-10-16', '2026-10-30', '2026-11-05'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 29);
  b.spendOn(everyMonth('2026-07-25', 4), 'Insurance Co', 300);
}, { checking: 800, savings: 0, cardOwed: 0 });

scenario('tight only at the low end of the range', ['2026-10-16', '2026-10-28', '2026-11-06', '2026-11-20'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 31);
  // Ten big days: the typical day stays modest but days swing a lot, so the likely range is wide.
  b.spendOn(everyNDays('2026-07-12', 9, 10), 'Weekend Trip', 350, { cat: 'Travel' });
}, { checking: 1600, savings: 0, cardOwed: 0 });

scenario('already running low, with money due in a week', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 61);
  b.depositOn(everyMonth('2026-07-17', 3), 'Mom', 1200);
}, { checking: 90, savings: 0, cardOwed: 0 });

scenario('money gets tight in a few days, then a deposit arrives', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 61);
  b.depositOn(everyMonth('2026-07-23', 3), 'Mom', 1200);
}, { checking: 150, savings: 0, cardOwed: 0 });

scenario('history only just started', ['2026-10-16'], (b) => {
  b.everyday('2026-10-13', '2026-10-16', 7);
});

scenario('first transaction is today', ['2026-10-16'], (b) => {
  b.spend('2026-10-16', 'Corner Cafe', 7, { cat: 'Dining Out' });
});

scenario('only refunds make some days negative', ['2026-10-16'], (b) => {
  b.everyday('2026-09-01', '2026-10-16', 41);
  b.refund('2026-09-10', 'Fresh Mart', 500, { cat: 'Groceries' });
});

scenario('every kind of bill in one forecast window', ['2026-10-16'], (b) => {
  b.everyday('2026-07-01', '2026-10-16', 51);
  b.spendOn(everyNDays('2026-08-28', 7, 8), 'Laundry Card', 6, { cat: 'Personal Care' });
  b.spendOn(everyNDays('2026-08-14', 14, 5), 'Cleaner Visit', 55, { cat: 'Other' });
  b.spendOn(everyMonth('2026-07-31', 4), 'Rent Co', 800, { cat: 'Housing' });
  b.spendOn(['2025-10-20', '2026-10-21'], 'Annual Pass', 99, { cat: 'Entertainment' });
  b.spendOn(everyMonth('2026-06-05', 5), 'StreamBox', [12.99, 12.99, 14.99, 14.99, 14.99]);
  b.spendOn(['2026-07-04', '2026-08-04', '2026-09-04'], 'Late Gym', 30, { cat: 'Health & Fitness' });
  b.depositOn(everyNDays('2026-07-10', 14, 7), 'Lab Stipend', 640, { kind: 'income', cat: 'Other Income' });
});

/** All the scenarios, each { name, todays, input }. */
export const SCENARIOS = scenarios;
