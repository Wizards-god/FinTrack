// Answers for the Activity search language (public/js/data/search-query.js): what parseSearch makes of
// each query (terms, usesDates, problems), which transactions matchesSearch finds, and what
// describeSearch says. Checked by SearchQueryAnswersTest.kt.
//
// The same queries run on two databases: the demo, and a small made-up one that has what the demo
// lacks (a pending charge, a split, huge and tiny amounts, a category with no group, an outside account...).
// The made-up database is written into the answers as JSON so the Kotlin test builds the same one.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';

/** Queries run on both databases. Each one tries a different corner of the language. */
const SHARED_QUERIES = [
  // Nothing to search for
  '', ' ', '   \t  ', '-', '-$', '-$ coffee', '- coffee', '""', '"   "', 'cat:""', 'cat:"  "',
  // Plain words and phrases
  'coffee', 'COFFEE', 'Brew Lab', 'campus burrito', '"campus burrito"', '"gas station"', '-coffee', '-"campus burrito"',
  'amazon', 'whey', 'ZELLE', 'demo checking', '"demo checking"', '"cat:food"', '"re:"', '"-coffee"', '"12.50"', '"  padded  "',
  'coffee"', 'foo"bar baz"', '"unterminated phrase', 'cat:"dining out', '"burrito" "campus"', 'burrito campus', '-7eleven', '-7',
  // Words made of digits also find amounts
  '12.5', '12.50', '1200', '$1,200', '19.99', '.42', '42', '+19', '\u221219', '$', ',', '.', '...', '1.2.3', '8.48', '0.00',
  // Amount comparisons and ranges
  '>50', '>=50', '<20', '<=20', '=12.50', '=1200', '>0', '<0', '<=0', '>$1,000', '>abc', '>', '>=', '=', '<$', '>1e3', '>5 <10',
  '10..50', '50..', '..50', '..', '50..10', '1..2..3', '$10..$50', '1,000..', '.5..2', '...5', '10...', '....', 'a..b', '5..x',
  '-12.50', '-$12.50', '-12.50x', '-.5', '-5.', '-1,000', '-$', '-7eleven', '--5',
  // Filters
  'cat:food', 'CAT:FOOD', 'Cat:Food', 'category:dining', 'cat:"dining out"', 'cat:"money in"', 'cat:excluded', 'cat:shopping',
  'cat:tuition', 'cat:family', '-cat:food', 'cat:food -cat:dining', 'cat:', 'cat: food', 'cat:  food', 'category:',
  'merchant:target', 'm:burrito', 'merchant:"main street"', 'm:', 'acct:card', 'account:demo-checking', 'acct:DEMO-SAVINGS',
  'acct:demo', 'acct:"demo card"', '-acct:card',
  'type:spend', 'type:refund', 'type:refunds', 'type:Transfers', 'type:ins', 'type:in', 'type:family', 'type:income', 'type:transfer',
  'type:card', 'kind:card', 'type:tuition', 'type:invest', 'type:void', 'type:spend -type:refund', 'type:constructor', 'type:toString',
  'type:', 'type:bogus', 'type:s',
  // One-time purchases: the category by name, the type in a few spellings, and the "was" text
  'cat:one-time', 'cat:"one-time"', 'cat:one', 'type:onetime', 'type:one-time', 'type:one_time', 'type:One time', 'type:onetimes', 'type:one-times',
  '-type:onetime', 'type:spend type:onetime', 'type:onetime >100', 'was', 'travel', 'skyline', 'is:out type:onetime',
  'is:flagged', 'is:pending', 'is:excluded', 'is:in', 'is:out', '-is:pending', '-is:in', 'is:foo', 'is:', 'is:IN', 'is:constructor',
  'has:receipt', 'has:note', 'has:time', '-has:receipt', '-has:note', '-has:time', 'has:foo', 'has:', 'has:out',
  'on:2026-10-05', 'on:2026-10', 'on:2026-9-5', 'on:2026-9', 'on:2026-02-30', 'on:2026-13', 'on:2026-00', 'on:2026-10-00',
  'on:2026-10-32', 'on:2024-02-29', 'on:2026-02-29', 'on:abc', 'on:', 'on:2026', 'on:26-10-05', 'on:2026/10/05', 'on:2026-10-5x',
  'from:2026-09', 'to:2026-09', 'from:2026-09-15', 'to:2026-08-15', 'from:2026-10-10', 'from:2026-09 to:2026-09',
  'from:2026-10-01 to:2026-09-01', '-from:2026-10-01 to:2026-09-01', 'from:2026-10-01 -to:2026-09-01', 'on:2026-10-05 on:2026-10-06',
  'month:2026-09', 'month:2026-02', 'month:2024-02', 'month:2026-09-05', 'month:2026-13', 'month:', '-on:2026-10-05', '-month:2026-09',
  'from:2026-12-31 to:2027-01-01', 'to:2025-12',
  'day:mon', 'day:Monday', 'day:mondays', 'day:MON', 'day:tue', 'day:tues', 'day:tuesday', 'day:thu', 'day:thurs', 'day:fun', 'day:mo',
  'day:', 'day:sat day:sun', 'day:wed', 'day:fri', '-day:sun', 'day:sundays', 'day:sunday', 'day:saturdays',
  // Unknown filters, and text that only looks like one
  'colour:red', 'cat:food colour:red', 're:', '12:30', '12:30pm', 'a:b:c', 'http://example.com', ':', ':x', 'm:m:m',
  // Mixed queries
  'coffee >5 -starbucks month:2026-09', 'cat:food >20 -starbucks month:2026-09', 'cat:food 10..30 -is:pending type:spend',
  'm:target has:receipt', 'is:out type:spend -type:refund >100', 'acct:card is:flagged', 'cat:food on:2026-10 day:fri',
  'type:in is:in >=100', '>5 <10 cat:food', 'cat:food cat:"dining out"', 'cat:food -cat:food', 'coffee cat:food merchant:brew',
  'from:2026-08 to:2026-09 type:spend >30 day:mon', 'cat:foo\u00e9 type:xyz >abc on:2026-02-30',
  // Odd spacing and casing
  '  coffee   >5  ', '\tcoffee\t>5\t', 'coffee\u00a0>5', 'coffee\u3000>5', 'coffee\n>5', '  CAT:Food   -Is:PENDING ', 'cat:"Dining   Out"',
  'cat:"a\nb"', '"a\nb"', 'cat:Food\u00a0', '\u00a0cat:food',
];

/** Extra queries for the made-up database, aimed at the things only it has. */
const MADE_UP_QUERIES = [
  'type:spend', 'type:refund', 'type:in', 'type:family', 'type:tuition', 'type:invest', 'cat:tuition', 'cat:family', 'cat:"money in"',
  'cat:odd', 'cat:other', 'cat:excluded', 'cat:mystery', 'cat:food', 'cat:dining', 'cat:shopping', '-cat:food',
  'is:pending', 'is:flagged', 'is:excluded', 'is:in', 'is:out', 'has:receipt', 'has:note', 'has:time', '-has:time',
  'acct:brk', 'acct:BRK', 'acct:brokerage', 'acct:main', 'acct:visa', 'acct:"main checking"', 'acct:zzz', '-acct:main',
  'm:\u00e9clair', 'merchant:\u00c9CLAIR', 'm:7-eleven', '-7eleven', '7-eleven', '"7-eleven"',
  '21', '7', '1e', '0.00', '0.0', '1.5', '1234.5', '1234.50', '1,234.5', '$1,234.50', '30', '30.00', '33.3', '33.30', '0.1', '0.10',
  '.1', '100', '1200', '1200.00', '1,200', '+12', '\u221212', '12.5', '12.50', '999999999999', '1000000000000000000000',
  '>1000', '>=1200', '<1', '<=0.01', '>0.0000001', '=0', '=0.10', '=33.30', '=33.3', '1..13', '0..0.5', '1000..', '..0.01', '>1e21', '>999999999999',
  'on:2024-02-29', 'on:2024-02', 'month:2024-02', 'on:2026-03-02', 'day:mon', 'day:sun', 'day:wed', 'day:sat', 'day:thu', 'day:tue', 'day:fri',
  'from:2026-03-02 to:2026-03-02', 'from:2026-03-03', 'to:2026-03-02', 'month:2026-12', 'on:2027-01-01', 'to:2026-12-31',
  'latte', '"morning latte"', 'sneakers', 'receipt', 'visa', 'main checking', '"main checking"', 'quarterly', 'bonus', '100%', '$5',
  'is:out type:spend >5 -has:note', 'cat:food is:pending', 'type:in -type:refund', 'is:in -type:in',
];

/** A small database with what the demo doesn't have. Raw, in the files' own short keys. */
function buildMadeUpRawFiles() {
  const meta = {
    schema: 1,
    updated: '2027-01-02T03:00:00-06:00',
    owner: 'Test',
    accounts: [
      { id: 'chk', name: 'Main Checking', inst: 'Bank', type: 'checking', mask: '1111', bal: 100, as_of: '2027-01-02' },
      { id: 'crd', name: 'Visa Card', inst: 'Bank', type: 'credit', mask: '2222', bal: -50, as_of: '2027-01-02' },
    ],
    external: { brk: 'Brokerage' },
    months: ['2024-02', '2026-03', '2026-12', '2027-01'],
    categories: [
      { name: 'Dining Out', kind: 'spend', group: 'Food' },
      { name: 'Shopping', kind: 'spend', group: 'Shopping' },
      { name: 'Odd', kind: 'spend', group: '' }, // a category whose group is empty: the transaction's own group is used
      { name: 'Paycheck', kind: 'income', group: 'Money In' },
      { name: 'Family Support', kind: 'family', group: 'Money In' },
      { name: 'Tuition', kind: 'tuition', group: 'Excluded' },
    ],
  };

  const txns = [
    { id: 'm01', acct: 'chk', date: '2026-03-02', time: '08:15', amt: -12.5, merchant: 'Caf\u00e9 Ol\u00e9', desc: 'POS CAFE OLE 1234', kind: 'spend', cat: 'Dining Out', note: 'morning latte' },
    { id: 'm02', acct: 'chk', date: '2026-03-02', amt: -12.5, merchant: '\u00c9CLAIR Bakery', kind: 'spend', cat: 'Dining Out' },
    { id: 'm03', acct: 'crd', date: '2026-03-03', time: '19:40', amt: -45.87, merchant: 'Amazon', kind: 'spend', cat: 'Shopping', status: 'pending', flag: { type: 'needs_receipt', msg: 'Upload the receipt' } },
    { id: 'm04', acct: 'crd', date: '2026-03-04', amt: 30, merchant: 'Sneaker Store', kind: 'refund', cat: 'Shopping', receipt: { file: 'f1', name: 'sneakers.png', summary: 'Returned sneakers' } },
    { id: 'm05', acct: 'chk', date: '2026-12-31', amt: 1200, merchant: 'Paycheck', kind: 'income', cat: 'Paycheck', note: 'Quarterly bonus $5,000 and 100% done' },
    { id: 'm06', acct: 'chk', date: '2027-01-01', amt: 20000, merchant: 'Wire from home', kind: 'tuition', cat: 'Tuition', split: [{ kind: 'tuition', cat: 'Tuition', amt: 19250 }, { kind: 'family', cat: 'Family Support', amt: 750 }] },
    { id: 'm07', acct: 'brk', date: '2027-01-01', time: '10:00', amt: -500, merchant: 'Brokerage', kind: 'invest', cat: 'Investing', cp: 'chk' },
    { id: 'm08', acct: 'chk', date: '2024-02-29', amt: -33.3, merchant: '7-Eleven', kind: 'spend', cat: 'Odd' },
    { id: 'm09', acct: 'chk', date: '2026-12-31', amt: -1234.5, merchant: 'Big Sale', kind: 'spend', cat: 'Mystery' },
    { id: 'm10', acct: 'chk', date: '2026-03-05', amt: -1e21, merchant: 'Absurd', kind: 'spend', cat: 'Shopping' },
    { id: 'm11', acct: 'chk', date: '2026-03-06', amt: -1.5e-7, merchant: 'Dust', kind: 'spend', cat: 'Shopping' },
    { id: 'm12', acct: 'chk', date: '2026-03-07', amt: 0, merchant: 'Zero', kind: 'spend', cat: 'Shopping' },
    { id: 'm13', acct: 'crd', date: '2026-03-08', amt: -0.1, merchant: 'Gumball', kind: 'spend', cat: 'Shopping' },
    { id: 'm14', acct: 'crd', date: '2026-03-09', amt: -999999999999, merchant: 'Yacht', kind: 'spend', cat: 'Shopping' },
    { id: 'm15', acct: 'chk', date: '2026-03-10', amt: -100, merchant: 'Reversal test', kind: 'void', cat: 'Void', status: 'reversed' },
    { id: 'm16', acct: 'chk', date: '2026-03-11', amt: -12.5, merchant: 'Same Day A', kind: 'spend', cat: 'Dining Out' },
    { id: 'm17', acct: 'chk', date: '2026-03-12', amt: 5, merchant: 'Odd Credit', kind: 'income', cat: 'Odd', flag: { type: 'unclear', msg: 'What is this?' } },
    // One-time purchases: one that remembers its category, a refund of one, and a split with a one-time part.
    { id: 'm18', acct: 'crd', date: '2026-03-13', time: '21:40', amt: -389, merchant: 'SkyLine Airlines', kind: 'one_off', cat: 'One-time', was: 'Travel', note: 'Flight home' },
    { id: 'm19', acct: 'crd', date: '2026-03-14', amt: 89, merchant: 'SkyLine Airlines', kind: 'one_off', cat: 'One-time' },
    { id: 'm20', acct: 'chk', date: '2026-03-15', amt: -150, merchant: 'Split Airlines', kind: 'spend', cat: 'Shopping', split: [{ kind: 'one_off', cat: 'One-time', amt: 100 }, { kind: 'spend', cat: 'Shopping', amt: 50 }] },
  ];
  return { meta, txns };
}

/** The part of the answers for one database: for each query, what it parsed into and what it found. */
function answersFor(search, database, queries) {
  return queries.map((query) => {
    const parsed = search.parseSearch(query);
    return {
      query,
      terms: parsed.terms, // Infinity becomes null in JSON; the test reads null as "no upper limit"
      usesDates: parsed.usesDates,
      problems: parsed.problems,
      matchingIds: database.transactions.filter((transaction) => search.matchesSearch(transaction, parsed, database)).map((transaction) => transaction.id),
      description: search.describeSearch(parsed),
    };
  });
}

export default async function exportSearchQuery() {
  const search = await importWebModule('data/search-query.js');
  const { buildDatabase } = await importWebModule('data/records.js');

  const demo = await loadDemoDatabase();

  const madeUpFiles = buildMadeUpRawFiles();
  const madeUp = buildDatabase({ meta: madeUpFiles.meta, txns: madeUpFiles.txns, source: 'demo', fetchedAt: '2027-01-02T09:00:00Z' });

  save('search-query.json', {
    demo: { cases: answersFor(search, demo, SHARED_QUERIES) },
    madeUp: {
      meta: madeUpFiles.meta,
      txns: madeUpFiles.txns,
      transactionIdsNewestFirst: madeUp.transactions.map((transaction) => transaction.id),
      cases: answersFor(search, madeUp, [...SHARED_QUERIES, ...MADE_UP_QUERIES]),
    },
  });
}
