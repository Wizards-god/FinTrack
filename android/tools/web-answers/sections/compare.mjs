// Answers for the Compare page: how periods are written and read, and comparePeriods for the demo
// (months, semesters and ranges, today inside and outside a period) and for small made-up databases.
// Checked by CompareAnswersTest.kt.

import { importWebModule, loadDemoDatabase, pairs, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/** Texts that are periods, almost periods, and not periods at all. null stands for "no text". */
const PERIOD_TEXTS = [
  '2026-09', '2026-10', '2026-01', '2025-12', '2024-02', '1000-01', '9999-12',
  '2026-09-01..2026-09-15', '2026-10-01..2026-10-15', '2026-09-15..2026-09-01', '2026-09-01..2026-09-01',
  '2026-02-28..2026-03-01', '2024-02-29..2024-03-01', '2025-12-25..2026-01-05', '2025-12-31..2026-12-31',
  '2026-10-16..2026-10-16', '1999-12-31..2000-01-02',
  // Not periods.
  null, '', ' ', 'abc', 'September', '2026', '2026-1', '2026-9', '2026-13', '2026-00', '2026-123', '12026-10',
  '2026-10-01', '2026-10-1', '2026-10-01..', '..2026-10-01', '2026-10-01..2026-10', '2026-10-01.2026-10-15',
  '2026-10-01...2026-10-15', '2026-10-01 .. 2026-10-15', ' 2026-10', '2026-10 ', '2026-10\n', '2026-10-01..2026-10-15\n',
  '2026-02-30..2026-03-01', '2026-02-29..2026-03-01', '2026-04-31..2026-05-01', '2026-01-01..2026-13-01', '2026-01-00..2026-02-01',
  '2026-01-32..2026-02-01', '1900-02-29..1900-03-01', '2000-02-29..2000-03-01',
  // Years before 1000 are not real days on the website.
  '0999-12', '0050-05', '0000-01', '0999-01-01..0999-02-01', '0050-01-01..2026-01-01', '2026-01-01..0050-01-01',
  // Not plain digits.
  '２０２６-１０', '2026-1٠',
  // Semesters, written as their keys.
  'fall-2026', 'spring-2027', 'summer-2026', 'spring-2026', 'fall-1000', 'summer-9999',
  // Almost semesters: not periods.
  'Fall-2026', 'FALL-2026', 'fall-26', 'fall-02026', 'winter-2026', 'autumn-2026', 'fall 2026', 'fall2026', 'fall_2026',
  'fall-0999', 'spring-0001', ' fall-2026', 'fall-2026 ', 'fall-2026\n', 'fall-٢٠٢٦', '٢٠٢٦', 'fall-２０２６', 'fall-', '-2026',
  'fall', 'fall-2026..spring-2027', 'fall-2026-08', '2026-fall',
];

/** The totals of a period as plain data (a Map can't be written as JSON). */
function describeTotals(totals) {
  return {
    ...totals,
    spentByCategory: pairs(totals.spentByCategory),
    spentByGroup: pairs(totals.spentByGroup),
    moneyInByCategory: pairs(totals.moneyInByCategory),
  };
}

/** A comparison as plain data. */
function describeComparison(comparison) {
  const describePeriod = (period) => ({ ...period, totals: describeTotals(period.totals) });
  return { ...comparison, a: describePeriod(comparison.a), b: describePeriod(comparison.b) };
}

/** A period given as text → the website's answer for it: the period, or null. */
function describeText(compare, text) {
  return { text, period: compare.periodFromText(text) };
}

/** Compares every pair of the given period texts that are real periods. */
function comparisonsFor(compare, database, texts, pairsToCompare) {
  const rows = [];
  for (const [textA, textB] of pairsToCompare ?? texts.flatMap((a) => texts.map((b) => [a, b]))) {
    const periodA = compare.periodFromText(textA);
    const periodB = compare.periodFromText(textB);
    if (!periodA || !periodB) continue;
    rows.push({ a: textA, b: textB, comparison: describeComparison(compare.comparePeriods(database, periodA, periodB)) });
  }
  return rows;
}

/** A database with plenty to compare: refunds, spellings, a place that only one period has, ties and 12+ changing places. */
function scenarioTransactions() {
  const transactions = [];
  let next = 1;
  const id = () => `c-${String(next++).padStart(3, '0')}`;

  // Both periods: September 1-15 (A) and September 16-30 / October (B).
  transactions.push(purchase(id(), '2026-09-02', 'Steady Cafe', 10, 'Coffee & Snacks'));
  transactions.push(purchase(id(), '2026-10-02', 'Steady Cafe', 10, 'Coffee & Snacks')); // same in both: not a change
  transactions.push(purchase(id(), '2026-09-03', 'Grow Grill', 200, 'Dining Out'));
  transactions.push(purchase(id(), '2026-10-03', 'Grow Grill', 201, 'Dining Out')); // +0.5% rounds up to 1
  transactions.push(purchase(id(), '2026-09-04', 'Shrink Shop', 200, 'Shopping'));
  transactions.push(purchase(id(), '2026-10-04', 'Shrink Shop', 199, 'Shopping')); // -0.5% rounds to 0
  transactions.push(purchase(id(), '2026-09-05', 'Only September', 45.5, 'Entertainment'));
  transactions.push(purchase(id(), '2026-10-05', 'Only October', 60, 'Entertainment'));

  // A spelling that changes between periods: B's spelling wins.
  transactions.push(purchase(id(), '2026-09-06', 'MAMA Z', 20, 'Dining Out'));
  transactions.push(purchase(id(), '2026-10-06', 'Mama Z', 35, 'Dining Out'));

  // A purchase and its refund inside one period leave nothing: not new, not gone.
  transactions.push(purchase(id(), '2026-10-07', 'Returned Store', 80, 'Clothing'));
  transactions.push(refund(id(), '2026-10-08', 'Returned Store', 80, 'Clothing'));
  // A refund in B for a purchase that was made before both periods: B's total there is negative, so it's not new.
  transactions.push(purchase(id(), '2026-08-01', 'Old Purchase', 90, 'Clothing'));
  transactions.push(refund(id(), '2026-10-09', 'Old Purchase', 40, 'Clothing'));
  // Spending in A, then fully refunded within A: not gone.
  transactions.push(purchase(id(), '2026-09-09', 'Refunded In A', 25, 'Shopping'));
  transactions.push(refund(id(), '2026-09-10', 'Refunded In A', 25, 'Shopping'));

  // Dust: a few cents either side, under half a cent apart.
  transactions.push(purchase(id(), '2026-09-11', 'Dust Store', 0.004, 'Shopping'));
  transactions.push(purchase(id(), '2026-10-11', 'Dust Store', 0.002, 'Shopping'));

  // Ties in the size of a change: they keep the order they were first seen in.
  for (const [index, name] of ['Tie One', 'Tie Two', 'Tie Three'].entries()) {
    transactions.push(purchase(id(), `2026-09-1${index}`, name, 10, 'Gifts'));
    transactions.push(purchase(id(), `2026-10-1${index}`, name, 30, 'Gifts'));
  }

  // Many places that only change a little, to pass the top ten cut.
  for (let place = 1; place <= 14; place++) {
    const name = `Place ${String(place).padStart(2, '0')}`;
    transactions.push(purchase(id(), '2026-09-12', name, 5 + place, 'Groceries'));
    transactions.push(purchase(id(), '2026-10-12', name, 5 + place * 3, 'Groceries'));
  }

  // A category in the database without a group is "Other"; a category the database doesn't list too.
  transactions.push(purchase(id(), '2026-09-13', 'Mystery Shop', 17, 'Not A Category'));
  transactions.push(purchase(id(), '2026-10-13', 'Mystery Shop', 12, 'Not A Category'));

  // Money in and moves don't count as spending.
  transactions.push(moneyIn(id(), '2026-09-14', 'Paying Friend', 40));
  transactions.push(moneyIn(id(), '2026-10-14', 'Mom', 1200, 'Family Support', 'family'));
  transactions.push(otherTransaction(id(), '2026-10-14', 'To Demo Savings', -100, 'transfer', 'Transfer', { cp: 'demo-savings' }));

  // A split transaction counted part by part.
  transactions.push(otherTransaction(id(), '2026-10-15', 'Wire Shop', -50, 'spend', 'Groceries', {
    split: [{ kind: 'spend', cat: 'Groceries', amt: 40 }, { kind: 'tuition', cat: 'Tuition', amt: 10 }],
  }));

  // The history starts in the middle of August, so August has days before the first transaction.
  transactions.push(purchase(id(), '2026-08-15', 'First Day Store', 3, 'Shopping'));

  return transactions;
}

export default async function exportCompare() {
  const database = await loadDemoDatabase();
  const compare = await importWebModule('finance/compare.js');
  const spending = await importWebModule('finance/spending.js');

  const today = spending.referenceDate(database);

  // The demo: every pair of months, and ranges that cross the edges (today, the start of the history, other years).
  const months = database.months;
  const rangeTexts = [
    '2026-09-01..2026-09-15', '2026-10-01..2026-10-15', '2026-10-15..2026-10-01', '2026-10-10..2026-10-31',
    '2026-07-01..2026-07-19', '2026-07-20..2026-07-31', '2026-06-01..2026-06-30', '2026-06-15..2026-07-25',
    '2026-11-01..2026-11-30', '2026-10-16..2026-10-16', '2026-10-17..2026-10-20', '2025-12-01..2026-01-15',
    '2026-02-28..2026-03-01', '2026-01-01..2026-12-31',
  ];
  const demoTexts = [...months, '2026-06', '2026-11', '2025-12', ...rangeTexts];
  const demoPairs = [
    ...months.flatMap((a) => months.map((b) => [a, b])),
    ...rangeTexts.flatMap((range) => ['2026-10', '2026-09', '2026-07', '2026-11'].flatMap((month) => [[range, month], [month, range]])),
    ['2026-09-01..2026-09-15', '2026-10-01..2026-10-15'],
    ['2026-09-01..2026-09-15', '2026-09-16..2026-09-30'],
    ['2026-10-01..2026-10-15', '2026-09-01..2026-09-15'],
    ['2026-06', '2026-11'],
    ['2026-11', '2026-06'],
    ['2026-11', '2026-11'],
    ['2026-10-16..2026-10-16', '2026-10-15..2026-10-15'],
    // Semesters: the demo has Summer and Fall 2026; Spring 2026 and Spring 2027 have no data.
    ['summer-2026', 'fall-2026'],
    ['fall-2026', 'summer-2026'],
    ['spring-2026', 'fall-2026'],
    ['fall-2026', 'spring-2027'],
    ['fall-2026', 'fall-2026'],
    ['2026-10', 'fall-2026'],
    ['summer-2026', '2026-07'],
    ['fall-2026', '2026-08-01..2026-08-31'],
  ];

  // Small made-up databases.
  const madeUp = [];
  for (const [name, transactions, today, texts, extraPairs] of [
    ['scenarios', scenarioTransactions(), '2026-10-16',
      ['2026-08', '2026-09', '2026-10', '2026-09-01..2026-09-15', '2026-10-01..2026-10-15', '2026-09-16..2026-10-15', '2026-07', '2026-11'],
      [['2026-09-01..2026-09-30', '2026-10-01..2026-10-31']]],
    // The same data seen from a different "today": October only half over, then a month later.
    ['scenarios on October 8', scenarioTransactions(), '2026-10-08', ['2026-08', '2026-09', '2026-10', '2026-09-01..2026-09-15', '2026-10-01..2026-10-15'], []],
    ['scenarios in December', scenarioTransactions(), '2026-12-31', ['2026-08', '2026-09', '2026-10', '2026-11', '2026-09-01..2026-09-15', '2026-10-01..2026-10-15'], []],
    ['one purchase', [purchase('p-1', '2026-10-01', 'Only Store', 12.34, 'Shopping')], '2026-10-16', ['2026-09', '2026-10', '2026-10-01..2026-10-01', '2026-10-02..2026-10-02'], []],
    ['only a refund', [refund('r-1', '2026-10-01', 'Return Desk', 20, 'Clothing')], '2026-10-16', ['2026-09', '2026-10'], []],
    ['nothing at all', [], '2026-10-16', ['2026-09', '2026-10', '2026-10-01..2026-10-15'], []],
    ['across a year', [
      purchase('y-1', '2025-12-30', 'New Year Store', 40, 'Shopping'),
      purchase('y-2', '2026-01-02', 'New Year Store', 60, 'Shopping'),
      purchase('y-3', '2026-01-03', 'January Cafe', 15, 'Dining Out'),
      purchase('y-4', '2024-02-29', 'Leap Day Cafe', 9, 'Dining Out'),
    ], '2026-02-10', ['2025-12', '2026-01', '2024-02', '2025-12-25..2026-01-05', '2024-02-29..2024-03-01', '2026-02', 'fall-2025', 'spring-2026', 'spring-2024'], []],
    // Semesters of the scenarios: Summer 2026 (nothing), Fall 2026 under way on the 16th of October.
    ['scenarios by semester', scenarioTransactions(), '2026-10-16', ['summer-2026', 'fall-2026', 'spring-2026', '2026-09', '2026-08-01..2026-10-16'], []],
  ]) {
    const made = await madeUpDatabase(name, transactions, { today });
    const rows = comparisonsFor(compare, made.database, texts, [...texts.flatMap((a) => texts.map((b) => [a, b])), ...extraPairs]);
    madeUp.push({ input: madeUpInput(made), comparisons: rows });
  }

  // percentChange at the places it can go wrong: the half-cent edge, ties at .5 both ways, tiny and huge numbers.
  const percentInputs = [
    [80, 20], [200, 1], [200, -1], [200, 3], [200, -3], [100, 0], [100, 100], [100, -100], [100, -150], [3, 1], [3, -1],
    [0.005, 1], [0.0049, 1], [0, 5], [-5, 5], [-0.01, 3], [1234.56, 78.9], [1234.56, -78.9], [0.01, 0.01], [7, 0.07], [7, -0.07],
    [40, 5], [40, -5], [8, 1], [8, -1], [1e9, 5e8],
  ];

  save('compare.json', {
    today,
    hrefs: [['2026-09', '2026-10'], ['2026-09-01..2026-09-15', '2026-10-01..2026-10-15'], ['spring-2026', 'fall-2026'], ['a b', 'c&d=e'], ['', '']]
      .map(([a, b]) => ({ a, b, href: compare.compareHref(a, b) })),
    rangeTexts: [['2026-09-01', '2026-09-15'], ['2026-10-16', '2026-10-16'], ['2025-12-31', '2026-01-01']]
      .map(([from, to]) => ({ from, to, text: compare.rangeText(from, to) })),
    periods: PERIOD_TEXTS.map((text) => describeText(compare, text)),
    percentChanges: percentInputs.map(([startingAmount, change]) => ({ startingAmount, change, percent: compare.percentChange(startingAmount, change) })),
    demo: comparisonsFor(compare, database, demoTexts, demoPairs),
    madeUp,
  });
}
