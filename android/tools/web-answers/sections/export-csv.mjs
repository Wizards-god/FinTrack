// Answers for the CSV export: the website's whole CSV text and file name, for the demo database (each
// month, a whole year, all time, a custom range across a month's end, an empty range) and for a small
// made-up database that reaches the awkward cases: a split, a one-time purchase with the category it
// came from, a note with a comma, quotes and line breaks, merchants that start like a formula, a note
// that is only a receipt's summary, pending and reversed transactions, a transfer, times, ties and
// non-English letters. Checked by ExportCsvAnswersTest.kt, which compares whole strings.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/** The periods to export for a database, as the website's period objects (the Kotlin test reads them back). */
function periodsFor(months) {
  const years = [...new Set(months.map((month) => month.slice(0, 4)))];
  return [
    ...months.map((month) => ({ mode: 'month', month })),
    ...years.map((year) => ({ mode: 'year', year })),
    { mode: 'all' },
  ];
}

/** Each period with the website's file name and CSV text for it. */
function exportsFor(csv, database, periods) {
  return periods.map((period) => ({ period, fileName: csv.csvFileName(period), csv: csv.transactionsCsv(database, period) }));
}

/** A small database with every awkward case the CSV has to get right. */
function awkwardTransactions() {
  return [
    // A split: a wire that was mostly tuition plus some Family Support, one row per part.
    otherTransaction('x-01', '2026-10-01', 'Family wire', 2000, 'tuition', 'Tuition', {
      acct: 'demo-savings',
      desc: 'WIRE IN, REF 123',
      split: [{ kind: 'tuition', cat: 'Tuition', amt: 1750 }, { kind: 'family', cat: 'Family Support', amt: 250 }],
    }),
    // A split purchase with an odd number of cents in each part.
    otherTransaction('x-02', '2026-10-02', 'Big Box', -60.1, 'spend', 'Groceries', {
      split: [{ kind: 'spend', cat: 'Groceries', amt: 40.05 }, { kind: 'one_off', cat: 'One-time', amt: 20.05 }],
    }),
    // A one-time purchase, with the category it came from, and a time.
    oneTimePurchase('x-03', '2026-10-03', 'SkyLine Airlines', 389, 'Travel', { acct: 'demo-card', time: '21:40', src: 'zolve_screenshot' }),
    // A note with a comma, quotes and line breaks of both kinds.
    purchase('x-04', '2026-10-04', 'Corner Cafe', 4.5, 'Coffee & Snacks', { note: 'Latte, "extra hot"\nwith a friend\r\nsplit later' }),
    // Merchants that start like a formula, and a bank description that does too.
    purchase('x-05', '2026-10-05', '=HYPERLINK("http://example.invalid","click")', 1, 'Shopping'),
    purchase('x-06', '2026-10-05', '-Minus Mart', 2, 'Shopping', { desc: '+1 555 0100 PHONE ORDER' }),
    purchase('x-07', '2026-10-05', '@Handle Store', 3, 'Shopping', { note: '\tTabbed note' }),
    purchase('x-08', '2026-10-05', '+Plus Shop', 4, 'Shopping', { desc: '=SUM(A1:A2)' }),
    // A note that is only the receipt's summary; and one with both (the note wins).
    purchase('x-09', '2026-10-06', 'Amazon', 45.87, 'Health & Fitness', { receipt: { file: 'r-1', name: 'receipt.jpg', summary: 'Whey protein powder, 2 lb' } }),
    purchase('x-10', '2026-10-06', 'Amazon', 12, 'Shopping', { note: 'Birthday gift', receipt: { file: 'r-2', name: 'receipt2.jpg', summary: 'Card game' } }),
    // Pending and reversed, with times on the same day: the timed ones come first, untimed at the day's end.
    purchase('x-11', '2026-10-07', 'Target.com', 8.48, 'Shopping', { acct: 'demo-card', time: '12:11', status: 'pending' }),
    otherTransaction('x-12', '2026-10-07', 'Target.com', 8.48, 'void', 'Void', { acct: 'demo-card', time: '16:16', status: 'reversed', note: 'Reversal of the 12:11 pm charge' }),
    otherTransaction('x-13', '2026-10-07', 'Target.com', -8.48, 'void', 'Void', { acct: 'demo-card', time: '09:05' }),
    // A transfer (both legs), a card payment and investing: all included, with their Type.
    otherTransaction('x-14', '2026-10-08', 'To Demo Savings', -100, 'transfer', 'Transfer', { cp: 'demo-savings' }),
    otherTransaction('x-15', '2026-10-08', 'From Demo Checking', 100, 'transfer', 'Transfer', { acct: 'demo-savings', cp: 'demo-checking' }),
    otherTransaction('x-16', '2026-10-08', 'Card payment', -250, 'card_payment', 'Card Payment', { cp: 'demo-card' }),
    otherTransaction('x-17', '2026-10-08', 'To Brokerage', -50, 'invest', 'Investing', { cp: 'brokerage' }),
    // An account that is only an outside place, and an id no account has.
    otherTransaction('x-18', '2026-10-09', 'Brokerage deposit', 50, 'invest', 'Investing', { acct: 'brokerage' }),
    purchase('x-19', '2026-10-09', 'Lost Account Shop', 7, 'Other', { acct: 'gone-account' }),
    // Money in, a refund, cents that need rounding, a big amount, and letters beyond English.
    moneyIn('x-20', '2026-10-10', 'Mom (monthly transfer)', 1200, 'Family Support', 'family'),
    refund('x-21', '2026-10-10', 'Café Crème', 3.1, 'Coffee & Snacks', { desc: 'CAFÉ CRÈME ₹ REFUND' }),
    purchase('x-22', '2026-10-11', 'Rounding Store', 0.1 + 0.2, 'Shopping'),
    purchase('x-23', '2026-10-11', 'Rent', 1598, 'Housing'),
    otherTransaction('x-24', '2026-10-11', 'Interest', 0.005, 'income', 'Interest'),
    purchase('x-30', '2026-10-11', 'Dust Store', 0.001, 'Shopping'), // rounds to 0.00: no minus sign
    // Ties: the same day and no time, kept in the database's order.
    purchase('x-25', '2026-10-12', 'Tie One', 1, 'Gifts'),
    purchase('x-26', '2026-10-12', 'Tie Two', 2, 'Gifts'),
    purchase('x-27', '2026-10-12', 'Tie Three', 3, 'Gifts'),
    // Across the month's end, for the custom range.
    purchase('x-28', '2026-09-30', 'Last Of September', 9.99, 'Dining Out', { time: '23:59' }),
    purchase('x-29', '2026-11-01', 'First Of November', 11, 'Dining Out', { time: '00:00' }),
  ];
}

export default async function exportCsv() {
  const csv = await importWebModule('export/transactions-csv.js');

  const demo = await loadDemoDatabase();
  const demoPeriods = [
    ...periodsFor(demo.months),
    // A custom range across a month's end, a single day, and a range with nothing in it.
    { mode: 'range', from: '2026-09-25', to: '2026-10-05' },
    { mode: 'range', from: '2026-10-07', to: '2026-10-07' },
    { mode: 'range', from: '2030-01-01', to: '2030-01-31' },
    // A year with no data at all.
    { mode: 'year', year: '2024' },
  ];

  const made = await madeUpDatabase('awkward', awkwardTransactions());
  const madeUpPeriods = [
    ...periodsFor(made.database.months),
    { mode: 'range', from: '2026-09-30', to: '2026-10-01' },
    { mode: 'range', from: '2026-10-31', to: '2026-11-01' },
  ];

  const nothing = await madeUpDatabase('nothing at all', []);

  save('export-csv.json', {
    demo: exportsFor(csv, demo, demoPeriods),
    madeUp: [
      { input: madeUpInput(made), exports: exportsFor(csv, made.database, madeUpPeriods) },
      { input: madeUpInput(nothing), exports: exportsFor(csv, nothing.database, [{ mode: 'all' }, { mode: 'month', month: '2026-10' }]) },
    ],
  });
}
