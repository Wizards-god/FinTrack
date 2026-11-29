// Answers for spending by semester (finance/semesters.js): which semester a day is in, which texts are a
// semester's key, and semesterSummaries for the demo and for made-up histories that span several years,
// with one-time purchases, refunds, a semester with only one-time spending, a gap with no data, and
// "today" inside and outside a semester. Checked by SemestersAnswersTest.kt.

import { importWebModule, loadDemoDatabase, pairs, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/** Days at the edges of the semesters, and a leap day. */
const DATES = [
  '2026-07-31', '2026-08-01', '2026-12-31', '2027-01-01', '2026-05-31', '2026-06-01', '2026-01-01', '2026-06-30',
  '2026-07-01', '2026-11-24', '2024-02-29', '2028-02-29', '2025-08-15', '1000-01-01', '9999-12-31', '2026-03-15',
];

/** Texts that are a semester's key, nearly are, and aren't at all. null stands for "no text". */
const KEYS = [
  'fall-2026', 'spring-2027', 'summer-2026', 'spring-2026', 'fall-1000', 'summer-9999', 'spring-1000',
  // Not keys.
  null, '', ' ', 'fall', '2026', 'fall-', '-2026', 'Fall-2026', 'FALL-2026', 'Spring-2027', 'fall-26', 'fall-02026',
  'winter-2026', 'autumn-2026', 'fall_2026', 'fall 2026', 'fall2026', 'fall-0999', 'spring-0001', 'summer-0000',
  ' fall-2026', 'fall-2026 ', 'fall-2026\n', '\nfall-2026', 'fall-2026-01', 'fall-٢٠٢٦', 'fall-２０２６', 'fall--2026',
  'fall-+2026', 'fall-2026.5', '2026-fall', 'spring-2026..fall-2026',
];

/** The totals of a semester as plain data (a Map can't be written as JSON). */
function describeTotals(totals) {
  return {
    ...totals,
    spentByCategory: pairs(totals.spentByCategory),
    spentByGroup: pairs(totals.spentByGroup),
    moneyInByCategory: pairs(totals.moneyInByCategory),
  };
}

function describeSummaries(semesters, database) {
  return semesters.semesterSummaries(database).map((row) => ({ ...row, totals: describeTotals(row.totals) }));
}

/**
 * Several school years: a Fall, a Spring with a refund for a Fall purchase, a Summer with only a one-time
 * purchase, a whole Fall with no data at all (a gap), then a Spring and a Summer with a bit of everything.
 */
function severalYears() {
  return [
    // Fall 2024: the history starts partway through, on Aug 20.
    purchase('s-01', '2024-08-20', 'Bookstore', 120.5, 'Shopping'),
    purchase('s-02', '2024-09-05', 'Campus Burrito', 11.25, 'Dining Out'),
    oneTimePurchase('s-03', '2024-10-10', 'Airline', 420, 'Travel'),
    purchase('s-04', '2024-12-31', 'Late Night Pizza', 18, 'Dining Out'),
    moneyIn('s-05', '2024-09-01', 'Mom', 800, 'Family Support', 'family'),
    // Spring 2025: Jan 1 opens it; a refund for the Fall's books, and a transfer that isn't spending.
    purchase('s-06', '2025-01-01', 'New Year Cafe', 7.4, 'Coffee & Snacks'),
    refund('s-07', '2025-01-15', 'Bookstore', 40, 'Shopping'),
    purchase('s-08', '2025-05-31', 'Moving Truck', 89.99, 'Shopping'),
    otherTransaction('s-09', '2025-03-01', 'To Demo Savings', -200, 'transfer', 'Transfer', { cp: 'demo-savings' }),
    // Summer 2025: only a one-time purchase, and its partial refund.
    oneTimePurchase('s-10', '2025-06-01', 'Internship Flight', 310, 'Travel'),
    otherTransaction('s-11', '2025-07-31', 'Internship Flight', 25, 'one_off', 'One-time', { was: 'Travel' }),
    // Fall 2025: nothing at all.
    // Spring 2026: purchases, a same-semester refund, a split, and money in.
    purchase('s-12', '2026-02-14', 'Flower Shop', 35, 'Gifts'),
    purchase('s-13', '2026-03-03', 'Returned Store', 60, 'Clothing'),
    refund('s-14', '2026-03-09', 'Returned Store', 60, 'Clothing'),
    otherTransaction('s-15', '2026-04-15', 'Wire Shop', -50, 'spend', 'Groceries', {
      split: [{ kind: 'spend', cat: 'Groceries', amt: 40 }, { kind: 'tuition', cat: 'Tuition', amt: 10 }],
    }),
    moneyIn('s-16', '2026-05-01', 'Paying Friend', 22.5),
    // Summer 2026: a purchase on its first and last days.
    purchase('s-17', '2026-06-01', 'Summer Cafe', 4.5, 'Coffee & Snacks'),
    purchase('s-18', '2026-07-31', 'Summer Cafe', 5.5, 'Coffee & Snacks'),
  ];
}

export default async function exportSemesters() {
  const semesters = await importWebModule('finance/semesters.js');
  const spending = await importWebModule('finance/spending.js');
  const database = await loadDemoDatabase();

  const madeUp = [];
  for (const [name, transactions, today] of [
    // "today" in Fall 2026, after the newest semester with data: nothing is current.
    ['several years', severalYears(), '2026-10-16'],
    // "today" on the last day of Summer 2026: it is current, and per day runs to its very end.
    ['several years on Jul 31', severalYears(), '2026-07-31'],
    // "today" in Spring 2026: Summer 2026's purchases are still to come, so it counts no days.
    ['several years in April', severalYears(), '2026-04-20'],
    // "today" on the first day of Summer 2026: it is current, with one day so far.
    ['several years on Jun 1', severalYears(), '2026-06-01'],
    // "today" on the first day of Fall 2026, which has no transactions, so nothing is current.
    ['several years on Aug 1', severalYears(), '2026-08-01'],
    ['one purchase', [purchase('p-1', '2026-08-01', 'Only Store', 12.34, 'Shopping')], '2026-08-01'],
    ['only one-time', [oneTimePurchase('o-1', '2026-01-20', 'Airline', 500, 'Travel')], '2026-10-16'],
    ['a Spring after a Fall', [
      purchase('f-1', '2025-12-20', 'Gift Shop', 30, 'Gifts'),
      purchase('f-2', '2026-01-05', 'Bookstore', 200, 'Shopping'),
      purchase('f-3', '2026-08-02', 'Bookstore', 150, 'Shopping'),
    ], '2026-11-01'],
    // The "compare" link's fallback: a first Fall whose school year has no Spring sets it against the
    // Summer before it, and a Fall after a gap of a year against the Fall before the gap.
    ['a first Fall after a Summer', [
      purchase('u-1', '2026-07-10', 'Hometown Cafe', 6, 'Coffee & Snacks'),
      purchase('u-2', '2026-08-20', 'Bookstore', 180, 'Shopping'),
    ], '2026-10-16'],
    ['a Fall after a gap', [
      purchase('g-1', '2024-09-10', 'Bookstore', 90, 'Shopping'),
      purchase('g-2', '2026-09-10', 'Bookstore', 110, 'Shopping'),
    ], '2026-10-16'],
    ['nothing at all', [], '2026-10-16'],
  ]) {
    const made = await madeUpDatabase(name, transactions, { today });
    madeUp.push({
      input: madeUpInput(made),
      referenceDate: spending.referenceDate(made.database),
      summaries: describeSummaries(semesters, made.database),
    });
  }

  save('semesters.json', {
    semesterOf: DATES.map((date) => ({ date, semester: semesters.semesterOf(date) })),
    keys: KEYS.map((key) => ({ key, semester: semesters.semesterFromKey(key) })),
    demo: { referenceDate: spending.referenceDate(database), summaries: describeSummaries(semesters, database) },
    madeUp,
  });
}
