// Answers for finance/year.js: the year in review (yearsWithData and yearInReview). Checked by YearAnswersTest.kt.
//
// Every database is asked about every year it has data for, and the year before and after (which must
// answer null). The databases are:
//   - the demo,
//   - the small made-up ones from finance-scenarios.mjs (empty, one purchase, a leap year, a year boundary...),
//   - the made-up histories from recurring-scenarios.mjs (they hold every kind of subscription),
//   - histories made here, which also choose "today": year.js works out everything for referenceDate(database),
//     so a history is built as a demo database that says it was last synced on the day wanted.
//
// Each answer records `today` (what the website's referenceDate said), because the Kotlin function takes it as a
// parameter instead of reading the clock.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { loadDatasets } from '../finance-scenarios.mjs';
import { SCENARIOS } from '../recurring-scenarios.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/* -------------------------------------------------------------------------- */
/* Building made-up histories                                                 */
/* -------------------------------------------------------------------------- */

/** "2026-10-16" plus some days, worked out in UTC so a daylight-saving change can't throw it. */
function plusDays(isoDate, count) {
  const date = new Date(`${isoDate}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
}

/** The same day of a later month (a day the month doesn't have moves back to the month's last day). */
function plusMonths(isoDate, count) {
  const [year, month, day] = isoDate.split('-').map(Number);
  const target = new Date(Date.UTC(year, month - 1 + count, 1));
  const lastDay = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  target.setUTCDate(Math.min(day, lastDay));
  return target.toISOString().slice(0, 10);
}

/** A small seeded random generator: the same seed always gives the same numbers in 0..1. */
function makeRandom(seed) {
  let state = seed >>> 0;
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 4294967296;
  };
}

/** Hands out ids for one history's transactions: 'y-001', 'y-002'... */
function idMaker(prefix) {
  let next = 1;
  return () => `${prefix}-${String(next++).padStart(4, '0')}`;
}

/** A purchase every `everyDays` days from `first`, `count` times (the same amount each time). */
function regularCharges(newId, merchant, dollars, first, everyDays, count, category = 'Bills & Subscriptions') {
  const charges = [];
  for (let index = 0; index < count; index++) {
    charges.push(purchase(newId(), plusDays(first, everyDays * index), merchant, dollars, category));
  }
  return charges;
}

/** A purchase once a month from `first`, `count` times. */
function monthlyCharges(newId, merchant, dollars, first, count, category = 'Bills & Subscriptions') {
  const charges = [];
  for (let index = 0; index < count; index++) {
    charges.push(purchase(newId(), plusMonths(first, index), merchant, dollars, category));
  }
  return charges;
}

const EVERYDAY_PLACES = [
  ['Corner Cafe', 'Coffee & Snacks'], ['Fresh Mart', 'Groceries'], ['Late Slice', 'Dining Out'], ['Bus Pass Kiosk', 'Transport'],
  ['Book Nook', 'Shopping'], ['Cinema One', 'Entertainment'], ['Gym Day Pass', 'Health & Fitness'], ['Gift Shop', 'Gifts'],
  ['Thread Co', 'Clothing'], ['Salon 9', 'Personal Care'], ['Air Fares', 'Travel'], ['Campus Store', 'Education'],
  ['Bank Fee', 'Fees & Taxes'], ['Odd Jobs', 'Other'],
];

/**
 * Everyday purchases (and now and then a refund, a reversed charge, a paycheck, a transfer or a split purchase)
 * on most days from `first` to `last`. The same seed always gives the same days.
 */
function everydayDays(newId, first, last, seed) {
  const random = makeRandom(seed);
  const txns = [];
  for (let date = first; date <= last; date = plusDays(date, 1)) {
    if (random() < 0.3) continue; // a quiet day
    const count = 1 + Math.floor(random() * 2);
    for (let index = 0; index < count; index++) {
      const [merchant, category] = EVERYDAY_PLACES[Math.floor(random() * EVERYDAY_PLACES.length)];
      const dollars = Math.round((2 + random() * random() * 90) * 100) / 100;
      const time = random() < 0.5 ? `${String(Math.floor(random() * 24)).padStart(2, '0')}:${String(Math.floor(random() * 60)).padStart(2, '0')}` : undefined;
      const roll = random();
      if (roll < 0.05) txns.push(refund(newId(), date, merchant, dollars, category, { time }));
      else if (roll < 0.08) txns.push(purchase(newId(), date, merchant, dollars, category, { time, status: 'reversed' }));
      else if (roll < 0.10) txns.push(purchase(newId(), date, merchant, dollars, category, { time, status: 'pending' }));
      else if (roll < 0.12) txns.push(moneyIn(newId(), date, 'Employer', Math.round(dollars * 30) / 100 * 10, 'Paybacks'));
      else if (roll < 0.14) txns.push(otherTransaction(newId(), date, 'Moved', -Math.round(dollars * 3), 'transfer', 'Transfer'));
      else if (roll < 0.17) {
        // One purchase counted as two parts (a split's amounts are plain sizes, with no sign).
        const groceries = Math.round(dollars * 60) / 100;
        const shopping = Math.round(dollars * 40) / 100;
        txns.push(purchase(newId(), date, 'Big Store', groceries + shopping, 'Groceries', {
          time,
          split: [{ kind: 'spend', cat: 'Groceries', amt: groceries }, { kind: 'spend', cat: 'Shopping', amt: shopping }],
        }));
      } else txns.push(purchase(newId(), date, merchant, dollars, category, { time }));
    }
  }
  return txns;
}

/* -------------------------------------------------------------------------- */
/* The made-up histories                                                      */
/* -------------------------------------------------------------------------- */

/** Each is { name, today, txns }. A history may be run on several days: see `withTodays`. */
function madeUpHistories() {
  const histories = [];
  const add = (name, today, txns) => histories.push({ name, today, txns });

  // Subscriptions of every kind across two years: one begun just after the data starts (not "new"),
  // one begun later (new), one cancelled, a weekly one, a yearly one and a price rise.
  {
    const newId = idMaker('sub');
    const txns = [
      purchase(newId(), '2025-01-10', 'Starter Cafe', 6.5, 'Coffee & Snacks'),
      ...monthlyCharges(newId, 'Stream Plus', 15.49, '2025-03-05', 16),
      ...monthlyCharges(newId, 'Old Gym', 30, '2025-01-20', 8, 'Health & Fitness'),
      ...regularCharges(newId, 'Cloud Notes', 3, '2025-06-02', 7, 22),
      ...monthlyCharges(newId, 'New Service', 9.99, '2026-02-10', 5),
      ...monthlyCharges(newId, 'Price Riser', 10, '2025-05-12', 7),
      ...monthlyCharges(newId, 'Price Riser', 12.5, '2025-12-12', 7),
      purchase(newId(), '2025-04-15', 'Yearly Antivirus', 59.99),
      purchase(newId(), '2026-04-15', 'Yearly Antivirus', 59.99),
      ...everydayDays(newId, '2025-01-11', '2026-06-20', 4001),
    ];
    for (const today of ['2026-06-20', '2025-12-31', '2025-08-01', '2027-02-10']) add(`subscriptions across two years, today ${today}`, today, txns);
  }

  // A full year whose best and worst months tie, and whose best purchases, places and weekdays tie.
  {
    const newId = idMaker('tie');
    const txns = [];
    for (let month = 1; month <= 12; month++) {
      const mm = String(month).padStart(2, '0');
      // March and July are the biggest (400), February and September the quietest (100); the rest are 200.
      const dollars = [3, 7].includes(month) ? 400 : [2, 9].includes(month) ? 100 : 200;
      txns.push(purchase(newId(), `2026-${mm}-10`, 'Tie Shop A', dollars / 2, 'Shopping'));
      txns.push(purchase(newId(), `2026-${mm}-17`, 'Tie Shop B', dollars / 2, 'Dining Out'));
    }
    txns.push(otherTransaction(newId(), '2026-05-05', 'Savings Move', -300, 'transfer', 'Transfer'));
    txns.push(moneyIn(newId(), '2026-06-01', 'Employer', 2500, 'Paybacks'));
    for (const today of ['2027-01-05', '2026-12-31', '2026-12-30']) add(`ties in months, places and purchases, today ${today}`, today, txns);
  }

  // Data that starts in July of the current year, with a shorter span of last year to compare with.
  {
    const newId = idMaker('mid');
    const txns = [
      ...everydayDays(newId, '2025-08-10', '2025-10-31', 11),
      ...everydayDays(newId, '2026-07-20', '2026-10-16', 12),
      ...monthlyCharges(newId, 'Music Plan', 11.99, '2026-07-22', 4),
    ];
    add('data starts mid-year, last year starts later too', '2026-10-16', txns);

    const sameSpan = [
      ...everydayDays(newId, '2025-07-01', '2025-12-31', 13),
      ...everydayDays(newId, '2026-07-20', '2026-10-16', 14),
    ];
    add('last year covers the same span', '2026-10-16', sameSpan);
  }

  // The year is February 29: today is the leap day, so last year's span ends on February 28.
  {
    const newId = idMaker('leap');
    add('today is a leap day', '2028-02-29', everydayDays(newId, '2027-01-01', '2028-02-29', 29));
    add('today is a leap day, data starts on it', '2028-02-29', [purchase(newId(), '2028-02-29', 'Leap Cafe', 12)]);
    add('data starts on a leap day and goes on', '2028-06-10', everydayDays(newId, '2028-02-29', '2028-06-10', 30));
    add('leap day inside a covered span', '2028-04-15', everydayDays(newId, '2027-02-10', '2028-04-15', 31));
  }

  // Last year had income and transfers but no spending: no percentage to show.
  {
    const newId = idMaker('nospend');
    const txns = [
      moneyIn(newId(), '2025-08-01', 'Employer', 1800, 'Paybacks'),
      otherTransaction(newId(), '2025-09-01', 'Savings Move', -200, 'transfer', 'Transfer'),
      ...everydayDays(newId, '2026-07-01', '2026-10-16', 41).filter((transaction) => transaction.amt < 0 || transaction.kind === 'refund'),
    ];
    add('last year had no spending', '2026-10-16', txns);
  }

  // A history that holds nothing but money in: the year exists but has no purchases at all.
  {
    const newId = idMaker('inonly');
    add('only money in', '2026-10-16', [
      moneyIn(newId(), '2026-03-03', 'Employer', 1500, 'Paybacks'),
      moneyIn(newId(), '2026-04-03', 'Home', 400, 'Family Support', 'family'),
      otherTransaction(newId(), '2026-05-03', 'Broker', -300, 'invest', 'Investing'),
      otherTransaction(newId(), '2026-06-03', 'School', -900, 'tuition', 'Tuition'),
    ]);
  }

  // Transactions that sit after "today": the year starts after the day the numbers are worked out for.
  {
    const newId = idMaker('future');
    const txns = [...everydayDays(newId, '2026-12-01', '2027-01-20', 51)];
    add('transactions after today (the next year is not started)', '2026-12-30', txns);
    add('transactions after today, within the year', '2026-12-10', txns);
  }

  // Around a year boundary.
  {
    const newId = idMaker('boundary');
    const txns = [
      purchase(newId(), '2025-12-28', 'Late Dec Cafe', 8.5),
      purchase(newId(), '2025-12-31', 'New Year Eve Bar', 64.2, 'Entertainment'),
      purchase(newId(), '2026-01-01', 'New Year Cafe', 5.75, 'Coffee & Snacks'),
      purchase(newId(), '2026-01-04', 'Winter Coat', 150, 'Clothing'),
    ];
    add('across the new year', '2026-01-04', txns);
    add('across the new year, a year later', '2027-01-01', txns);
  }

  // Refunds, a reversed charge, a category the database doesn't list, a category that nets out to nothing,
  // a purchase and refund on the same day, and a split purchase.
  {
    const newId = idMaker('refund');
    add('refunds, reversals and unknown categories', '2026-10-16', [
      purchase(newId(), '2026-08-02', 'Shoe Shop', 120, 'Shopping'),
      refund(newId(), '2026-08-09', 'Shoe Shop', 120, 'Shopping'),
      purchase(newId(), '2026-08-12', 'Mystery Vendor', 33.33, 'Mystery'),
      purchase(newId(), '2026-08-14', 'Cancelled Order', 999, 'Shopping', { status: 'reversed' }),
      purchase(newId(), '2026-08-20', 'Gift Place', 25, 'Gifts'),
      refund(newId(), '2026-08-22', 'Gift Place', 40, 'Gifts'),
      purchase(newId(), '2026-09-02', 'Same Day Shop', 18, 'Shopping', { time: '09:00' }),
      refund(newId(), '2026-09-02', 'Same Day Shop', 18, 'Shopping', { time: '17:00' }),
      purchase(newId(), '2026-09-05', 'Big Store', 100, 'Groceries', {
        split: [{ kind: 'spend', cat: 'Groceries', amt: 70 }, { kind: 'spend', cat: 'Shopping', amt: 30 }],
      }),
      purchase(newId(), '2026-09-10', 'Pending Place', 15, 'Dining Out', { status: 'pending' }),
      refund(newId(), '2026-10-01', 'Cafe Two', 4.5, 'Coffee & Snacks'),
      purchase(newId(), '2026-10-05', 'Cafe Two', 4.5, 'Coffee & Snacks'),
      purchase(newId(), '2026-10-12', 'Cafe Two', 4.5, 'Coffee & Snacks'),
      purchase(newId(), '2026-10-13', 'Cafe Two', 4.5, 'Coffee & Snacks'),
    ]);
  }

  // More than eight categories and ten places, with places that tie on visits and totals, and a place whose name is
  // written two ways.
  {
    const newId = idMaker('many');
    const txns = [];
    EVERYDAY_PLACES.forEach(([merchant, category], index) => {
      for (let visit = 0; visit <= index % 4; visit++) {
        txns.push(purchase(newId(), plusDays('2026-07-03', index * 5 + visit * 2), merchant, 20 + (index % 3) * 10, category));
      }
    });
    txns.push(purchase(newId(), '2026-09-20', '  corner cafe ', 20, 'Coffee & Snacks'));
    txns.push(purchase(newId(), '2026-09-21', 'CORNER CAFE', 20, 'Coffee & Snacks'));
    add('more than eight categories and ten places', '2026-10-16', txns);
  }

  // Three years of days, with bills, so a past year, the current one and last year's comparison all have data.
  {
    const newId = idMaker('long');
    const txns = [
      ...everydayDays(newId, '2024-01-01', '2026-10-16', 777),
      ...monthlyCharges(newId, 'Rent Portal', 650, '2024-01-03', 34, 'Housing'),
      ...monthlyCharges(newId, 'Phone Plan', 35, '2024-02-15', 33),
      ...monthlyCharges(newId, 'Streamer', 8.99, '2025-04-08', 18),
      ...regularCharges(newId, 'Weekly Box', 14, '2025-09-01', 7, 56, 'Groceries'),
    ];
    for (const today of ['2026-10-16', '2026-03-31', '2026-12-31', '2027-03-15', '2025-01-31']) add(`three years of days, today ${today}`, today, txns);
  }

  // One-time purchases: kept out of the year's spending, listed on their own (newest first), a refund of one takes
  // money off the one-time total but is not listed, a cancelled one is not listed, and a split holds a one-time part.
  {
    const newId = idMaker('onetime');
    const txns = [
      purchase(newId(), '2025-09-12', 'Corner Shop', 40, 'Groceries'),
      oneTimePurchase(newId(), '2025-10-02', 'Old Airlines', 310, 'Travel'),
      purchase(newId(), '2026-07-02', 'Corner Shop', 55, 'Groceries'),
      oneTimePurchase(newId(), '2026-07-10', 'SkyLine Airlines', 389, 'Travel', { time: '21:40' }),
      oneTimePurchase(newId(), '2026-08-03', 'Hotel Harbor', 220, 'Travel'),
      otherTransaction(newId(), '2026-08-05', 'Hotel Harbor', 70, 'one_off', 'One-time', { was: 'Travel' }),
      oneTimePurchase(newId(), '2026-08-20', 'Cancelled Air', 500, 'Travel', { status: 'reversed' }),
      oneTimePurchase(newId(), '2026-09-01', 'No Memory Store', 90, ''),
      otherTransaction(newId(), '2026-09-15', 'Split Airlines', -150, 'spend', 'Travel', {
        split: [{ kind: 'one_off', cat: 'One-time', amt: 100 }, { kind: 'spend', cat: 'Travel', amt: 50 }],
      }),
    ];
    add('one-time purchases', '2026-10-16', txns);
  }

  add('one purchase, today', '2026-10-16', [purchase('one-1', '2026-10-16', 'Lunch Place', 12.5, 'Dining Out')]);
  add('one purchase long ago', '2026-10-16', [purchase('one-2', '2024-05-05', 'Lunch Place', 12.5, 'Dining Out')]);
  return histories;
}

/* -------------------------------------------------------------------------- */
/* Describing the answers                                                     */
/* -------------------------------------------------------------------------- */

/** The years worth asking about: every year with a transaction, and the year before and after those. */
function yearsToAsk(database) {
  const years = new Set();
  for (const transaction of database.transactions) {
    const year = Number(transaction.date.slice(0, 4));
    years.add(year - 1);
    years.add(year);
    years.add(year + 1);
  }
  if (!years.size) years.add(2026);
  return [...years].sort();
}

/** A review as plain data: the biggest purchase becomes its id (a transaction is written once, by the others). */
function describeReview(review) {
  if (!review) return null;
  return { ...review, biggestPurchase: review.biggestPurchase ? review.biggestPurchase.id : null };
}

/** Everything the module answers for one database. */
async function answersFor(year, name, kind, input, database) {
  const spending = await importWebModule('finance/spending.js');
  return {
    name,
    kind,
    input,
    today: spending.referenceDate(database),
    yearsWithData: year.yearsWithData(database),
    years: yearsToAsk(database).map((value) => ({
      year: String(value),
      review: describeReview(year.yearInReview(database, String(value))),
    })),
  };
}

export default async function exportYear() {
  const year = await importWebModule('finance/year.js');
  const datasets = [];

  // The demo.
  datasets.push(await answersFor(year, 'demo', 'demo', null, await loadDemoDatabase()));

  // The small databases the other finance sections use (built as drive databases: "today" is the frozen clock).
  for (const dataset of await loadDatasets()) {
    if (dataset.name === 'demo') continue;
    datasets.push(await answersFor(year, dataset.name, 'drive', dataset.input, dataset.database));
  }

  // The histories that hold every kind of subscription (also drive databases).
  const { buildDatabase } = await importWebModule('data/records.js');
  for (const scenario of SCENARIOS) {
    const database = buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    datasets.push(await answersFor(year, `recurring: ${scenario.name}`, 'drive', { meta: scenario.input.meta, txns: scenario.input.txns }, database));
  }

  // The histories made here, each on the day it says it was last synced.
  for (const history of madeUpHistories()) {
    const made = await madeUpDatabase(history.name, history.txns, { today: history.today });
    datasets.push(await answersFor(year, history.name, 'made-up', madeUpInput(made), made.database));
  }

  save('year.json', { datasets });
}
