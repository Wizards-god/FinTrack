// Answers for the merchant page: merchantHref and merchantDetail, for every merchant of the demo and
// for small made-up databases. Checked by MerchantsAnswersTest.kt.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/** A merchant's detail as plain data: the transactions become their ids, in the order they come. */
function describeDetail(detail) {
  if (!detail) return null;
  return {
    ...detail,
    largest: detail.largest ? detail.largest.id : null,
    transactions: detail.transactions.map((transaction) => transaction.id),
  };
}

/** Names that exercise the way a link is written: spaces, an apostrophe, capitals, symbols, accents, emoji, nothing. */
const HREF_NAMES = [
  "Mama Z's",
  '  mama z\'s  ',
  'MAMA Z\'S',
  'Campus Burrito',
  '7-Eleven',
  'A&B Café',
  '100% Juice / More?',
  'a+b=c#d;e,f:g@h$i',
  'Ünïcode ☕ 日本語 😀',
  'Tom (and Jerry) *Pizza* ~ !wow!',
  '"Quoted" <name> [x] {y} |z| \\ ^ `',
  '',
  '   ',
];

/** One many-sided made-up database: refunds, ties, odd spellings, splits and visits close together. */
function scenarioTransactions() {
  const transactions = [];
  let next = 1;
  const id = () => `m-${String(next++).padStart(3, '0')}`;

  // The same place written three ways: one merchant, the first spelling seen (newest first) is the name.
  transactions.push(purchase(id(), '2026-09-02', "  Mama Z's ", 12.5, 'Dining Out', { time: '12:00' }));
  transactions.push(purchase(id(), '2026-09-09', "mama z's", 30.1, 'Dining Out', { time: '19:30' }));
  transactions.push(purchase(id(), '2026-09-20', "MAMA Z'S", 8.25, 'Dining Out'));

  // Visits spread so the average gap needs rounding: 3 visits over 4 days (2 days apart),
  // and 4 visits over 4 days (1.3 days apart, 1.333… rounded).
  for (const day of ['01', '03', '05']) transactions.push(purchase(id(), `2026-08-${day}`, 'Two Day Cafe', 4, 'Coffee & Snacks'));
  for (const day of ['01', '02', '03', '05']) transactions.push(purchase(id(), `2026-08-${day}`, 'Third Gap Deli', 7, 'Dining Out'));

  // 21 visits over one day: 1 day over 20 gaps is 0.05, which rounds half up to 0.1.
  for (let visit = 0; visit < 20; visit++) transactions.push(purchase(id(), '2026-07-10', 'Half Cent Cafe', 3, 'Coffee & Snacks', { time: `08:${String(visit).padStart(2, '0')}` }));
  transactions.push(purchase(id(), '2026-07-11', 'Half Cent Cafe', 3, 'Coffee & Snacks'));

  // Two visits on the same day: 0 days apart (not null).
  transactions.push(purchase(id(), '2026-09-15', 'Same Day Shop', 10, 'Shopping', { time: '09:00' }));
  transactions.push(purchase(id(), '2026-09-15', 'Same Day Shop', 15, 'Shopping', { time: '17:00' }));

  // One visit only: no average gap.
  transactions.push(purchase(id(), '2026-06-30', 'Single Visit Store', 99.99, 'Clothing'));

  // A purchase that was fully refunded: the total is 0.
  transactions.push(purchase(id(), '2026-09-01', 'Zero Net Store', 30, 'Shopping'));
  transactions.push(refund(id(), '2026-09-05', 'Zero Net Store', 30, 'Shopping'));

  // More refunded than bought: the total is below zero, so the share is 0, not negative.
  transactions.push(purchase(id(), '2026-09-01', 'Net Negative Store', 10, 'Shopping'));
  transactions.push(refund(id(), '2026-09-12', 'Net Negative Store', 25, 'Shopping'));

  // Only a refund on record (the purchase is from before the history): no visits, dates come from the refund.
  transactions.push(refund(id(), '2026-08-20', 'Return Desk', 20, 'Clothing'));
  transactions.push(refund(id(), '2026-09-25', 'Return Desk', 5.5, 'Clothing'));

  // Three places with exactly the same total: their rank follows the order they were found in.
  transactions.push(purchase(id(), '2026-09-18', 'Tie Alpha', 50, 'Entertainment'));
  transactions.push(purchase(id(), '2026-09-17', 'Tie Beta', 50, 'Entertainment'));
  transactions.push(purchase(id(), '2026-09-16', 'Tie Gamma', 50, 'Entertainment'));

  // Equal tickets: the biggest purchase is the earliest of them. Even count: the median is the middle two.
  transactions.push(purchase(id(), '2026-07-04', 'Equal Tickets', 20, 'Dining Out'));
  transactions.push(purchase(id(), '2026-07-14', 'Equal Tickets', 20, 'Dining Out'));
  transactions.push(purchase(id(), '2026-07-24', 'Equal Tickets', 10.1, 'Dining Out'));
  transactions.push(purchase(id(), '2026-08-24', 'Equal Tickets', 30.3, 'Dining Out'));

  // Averages that need rounding to the cent.
  transactions.push(purchase(id(), '2026-07-02', 'Rounding Bakery', 10.01, 'Coffee & Snacks'));
  transactions.push(purchase(id(), '2026-07-03', 'Rounding Bakery', 10.02, 'Coffee & Snacks'));
  transactions.push(purchase(id(), '2026-07-04', 'Rounding Bakery', 10.02, 'Coffee & Snacks'));

  // Equal spending in two categories: the first found (the newer one) is the merchant's category.
  transactions.push(purchase(id(), '2026-09-22', 'Two Hats Store', 20, 'Shopping'));
  transactions.push(purchase(id(), '2026-09-21', 'Two Hats Store', 20, 'Dining Out'));

  // A category the database doesn't list: the group is "Other".
  transactions.push(purchase(id(), '2026-09-14', 'Mystery Shop', 17, 'Not A Category'));

  // A split transaction: only its spending part counts (40 of the 50).
  transactions.push(otherTransaction(id(), '2026-09-13', 'Wire Shop', -50, 'spend', 'Groceries', {
    split: [{ kind: 'spend', cat: 'Groceries', amt: 40 }, { kind: 'tuition', cat: 'Tuition', amt: 10 }],
  }));

  // A charge that was cancelled still shows in the merchant's list.
  transactions.push(purchase(id(), '2026-09-12', 'Cancelled Cafe', 6, 'Coffee & Snacks', { status: 'reversed' }));
  transactions.push(purchase(id(), '2026-09-12', 'Cancelled Cafe', 6, 'Coffee & Snacks'));

  // A merchant with only cancelled-out void entries is no merchant at all, and neither is money in.
  transactions.push(otherTransaction(id(), '2026-09-10', 'Void Place', -3, 'void', 'Void'));
  transactions.push(moneyIn(id(), '2026-09-03', 'Paying Friend', 40));

  // Names with characters that need care in a link.
  transactions.push(purchase(id(), '2026-09-19', 'Café Ünïcode ☕', 9.5, 'Coffee & Snacks'));
  transactions.push(purchase(id(), '2026-09-19', '100% Juice / More?', 4.5, 'Coffee & Snacks'));

  // One-time purchases: a place with only those has no regular spending (rank 0), a refund of one takes it off
  // the one-time total, and a place with both keeps them apart.
  transactions.push(oneTimePurchase(id(), '2026-09-06', 'Plane Only Airlines', 300, 'Travel'));
  transactions.push(oneTimePurchase(id(), '2026-09-27', 'Plane Only Airlines', 120, 'Travel'));
  transactions.push(otherTransaction(id(), '2026-09-29', 'Plane Only Airlines', 50, 'one_off', 'One-time', { was: 'Travel' }));
  transactions.push(purchase(id(), '2026-09-08', 'Mixed Store', 25, 'Shopping'));
  transactions.push(oneTimePurchase(id(), '2026-09-09', 'Mixed Store', 700, 'Shopping'));
  transactions.push(otherTransaction(id(), '2026-09-11', 'Split Airlines', -150, 'spend', 'Travel', {
    split: [{ kind: 'one_off', cat: 'One-time', amt: 100 }, { kind: 'spend', cat: 'Travel', amt: 50 }],
  }));

  // An early month with nothing from most places: a month with no visits at a merchant still shows, as 0.
  transactions.push(purchase(id(), '2026-05-05', 'Spring Store', 35, 'Shopping'));

  return transactions;
}

export default async function exportMerchants() {
  const database = await loadDemoDatabase();
  const merchants = await importWebModule('finance/merchants.js');
  const spending = await importWebModule('finance/spending.js');

  /** Every merchant key of a database, plus keys that should find nothing. */
  const keysFor = (db, extraKeys = []) => [...spending.spendingByMerchant(db, db.transactions).map((merchant) => merchant.key), ...extraKeys, 'not a merchant', '', 'Campus Burrito'];

  const answersFor = (db, keys) => keys.map((key) => ({ key, detail: describeDetail(merchants.merchantDetail(db, key)) }));

  // The demo: every merchant, plus the spelled-differently, voided and absent ones.
  const demoKeys = keysFor(database, ['target.com', 'campus burrito ', 'CAMPUS BURRITO', 'skyline airlines']);

  // Small made-up databases.
  const madeUp = [];
  for (const [name, transactions, extraKeys] of [
    ['scenarios', scenarioTransactions(), ['void place', 'paying friend', 'mama z\'s', 'plane only airlines', 'mixed store', 'split airlines']],
    ['single purchase', [purchase('s-1', '2026-10-01', 'Only Store', 12.34, 'Shopping')], []],
    ['only a refund', [refund('r-1', '2026-10-01', 'Return Desk', 20, 'Clothing')], []],
    ['only money in', [moneyIn('i-1', '2026-10-01', 'Paying Friend', 40)], ['paying friend']],
    ['nothing at all', [], []],
  ]) {
    const made = await madeUpDatabase(name, transactions);
    madeUp.push({ input: madeUpInput(made), answers: answersFor(made.database, keysFor(made.database, extraKeys)) });
  }

  save('merchants.json', {
    hrefs: HREF_NAMES.map((name) => ({ name, href: merchants.merchantHref(name) })),
    demo: answersFor(database, demoKeys),
    madeUp,
  });
}
