// Answers for finance/comparisons.js: "what could that have been?" (comparisonFor, parseComparisonRow,
// comparisonListFromRows, isCompareCategory, comparisonWindow and comparisonSubjects).
// Checked by ComparisonsAnswersTest.kt.
//
// comparisonFor picks from its candidates with a hash of the seed and an offset, not at random, so every
// seed and offset can be reproduced: many seeds (empty, accents, emoji, a lone surrogate...) and many offsets
// are tried on many amounts and many lists. Entries that Kotlin's types cannot hold (a missing name, a price
// written as text, a non-whole offset) are recorded separately, with the equivalent input Kotlin can be given.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { loadDatasets } from '../finance-scenarios.mjs';
import { madeUpDatabase, madeUpInput, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/* -------------------------------------------------------------------------- */
/* comparisonFor                                                              */
/* -------------------------------------------------------------------------- */

/** Amounts: under the smallest, on the edges of the count range, a rounding case, huge, and the numbers that are not amounts. */
const AMOUNTS = [
  0, 5, 9.99, 10, 11, 29.99, 30, 44.999999, 45, 100, 150, 412.33, 900, 1000, 1650, 2000, 5000, 20000, 54000, 66000, 66000.01,
  1e9, 0.1 + 0.2, 30.0000001, 29.9999999, 14.999999, 14.9999999, 3300, 990, -50,
];

/** Amounts that are not finite numbers: written as text, because JSON cannot hold them. */
const SPECIAL_AMOUNTS = ['Infinity', '-Infinity', 'NaN'];

const SEEDS = ['', 'Dining Out', 'Travel', "Mama Z's", 'Ünï ☕ 日本語 😀', '\ud83d', 'x'.repeat(100), '\u0000'];

/** Offsets Kotlin can be given (whole numbers): zero, small, large, and negative (which count as zero). */
const OFFSETS = [0, 1, 2, 3, 7, 1000, 2147483647, -1];

/** Offsets that are not whole numbers: the website treats them as zero. */
const ODD_OFFSETS = [1.5, Number.NaN];

/** The lists of things to compare with. */
const LISTS = [
  { name: 'default', list: null },
  { name: 'empty', list: [] },
  { name: 'one thing', list: [{ name: 'coffees', price: 5 }] },
  { name: 'two things that tie on the preferred range', list: [{ name: 'tens', price: 10 }, { name: 'twenties', price: 20 }] },
  { name: 'only counts above the preferred maximum', list: [{ name: 'cheap things', price: 1.5 }, { name: 'cheaper things', price: 2 }, { name: 'tiny things', price: 3 }] },
  { name: 'counts of exactly 2, 30, 31 and 60', list: [{ name: 'a', price: 500 }, { name: 'b', price: 33.4 }, { name: 'c', price: 32.25 }, { name: 'd', price: 16.7 }] },
  { name: 'blank and junk names and prices are skipped', list: [
    { name: '', price: 10 }, { name: '   ', price: 10 }, { name: '  ﻿', price: 10 }, { name: 'zero price', price: 0 },
    { name: 'negative price', price: -3 }, { name: '  padded  ', price: 7.5 }, { name: 'ok', price: 20 }, { name: '\t\n tabs \r\n', price: 12 },
  ] },
  { name: 'whitespace only JavaScript counts', list: [
    { name: ' ', price: 10 }, { name: ' ', price: 10 }, { name: '\u0085', price: 10 }, { name: '᠎', price: 10 }, { name: '​', price: 10 },
    { name: '\u001c', price: 10 }, { name: '\u000b\u000c', price: 10 }, { name: '  　', price: 10 }, { name: 'x ', price: 10 },
  ] },
  { name: 'fractional prices that need the rounding allowance', list: [{ name: 'dimes', price: 0.1 }, { name: 'thirds', price: 0.3 }, { name: 'sevenths', price: 7 / 3 }, { name: 'cents', price: 0.01 }] },
  { name: 'duplicate names and a huge price', list: [{ name: 'same', price: 15 }, { name: 'same', price: 15 }, { name: 'rich', price: 1e12 }, { name: 'tiny', price: 1e-300 }] },
  { name: 'many things', list: Array.from({ length: 17 }, (_, index) => ({ name: `thing ${index + 1}`, price: 5 + index * 7.25 })) },
];

/** Lists with entries that Kotlin's types cannot hold, each with the clean list that must give the same answers. */
function junkCases() {
  return [
    { description: 'null and non-object entries', input: [null, undefined, 5, 'text', { name: 'ok', price: 10 }], clean: [{ name: 'ok', price: 10 }] },
    { description: 'a name that is not text', input: [{ name: 5, price: 10 }, { name: null, price: 10 }, { price: 10 }, { name: 'ok', price: 12 }], clean: [{ name: 'ok', price: 12 }] },
    { description: 'prices written as text', input: [{ name: 'text price', price: '15' }, { name: 'bad text', price: 'abc' }, { name: 'empty text', price: '' }, { name: 'null price', price: null }, { name: 'missing price' }], clean: [{ name: 'text price', price: 15 }] },
    { description: 'not a list', input: null, clean: [] },
    { description: 'an object instead of a list', input: { name: 'ok', price: 10 }, clean: [] },
    { description: 'text instead of a list', input: 'movie tickets', clean: [] },
  ];
}

/* -------------------------------------------------------------------------- */
/* parseComparisonRow and comparisonListFromRows                              */
/* -------------------------------------------------------------------------- */

/** [name, price] as the "Your comparisons" sheet could hold them. null stands for "no text at all". */
const ROW_TEXTS = [
  ['', ''], [' ', ' '], ['\n', '\t'], ['flights home', '$1,100'], ['flights home', '1100'], ['flights home', ''], ['flights home', '   '], ['', '5'], ['  ', '5'],
  ['  padded name  ', '12.5'], ['name', '12.50'], ['name', '12.555'], ['name', '12.5.5'], ['name', '0'], ['name', '0.00'], ['name', '0.01'], ['name', '.5'], ['name', '5.'],
  ['name', '-5'], ['name', '+5'], ['name', '1e3'], ['name', 'abc'], ['name', '$'], ['name', '$ 1 0'], ['name', '1,0,0'], ['name', '1 000'], ['name', '$$5'], ['name', ',5'],
  ['name', ' 1 '], ['name', ' 1'], ['name', '1 000'], ['name', '﻿12'], ['name', '1​2'], ['name', '᠎5'], ['name', '\u00855'],
  ['name', '１２'], ['name', '١٢٣'], ['name', '1_000'], ['name', '007'], ['name', '0.10'], ['name', '$.99'], ['name', '99999999999999999999'], ['name', '1.234'],
  ['name', '12\n'], ['name', '12\n3'], ['  name　', '5'], ['​name', '5'], ['᠎name﻿', '5'], ['name', '€5'], ['name', '5 dollars'],
  ['name', '1,100.00'], ['name', '$1,100.5'], ['name', '$ 1 , 100 . 50'], ['name', '1.0'], ['name', '1.00'], ['name', '1.000'],
  [null, null], [null, '5'], ['name', null], [null, ''], ['', null],
];

/** Rows given to comparisonListFromRows: { name, price }, as parseComparisonRow made them (price null stands for "no price"). */
const ROW_SETS = [
  { name: 'none', rows: [] },
  { name: 'one', rows: [{ name: 'flights home', price: 1100 }] },
  { name: 'same name twice, the last wins', rows: [{ name: 'Burritos', price: 11 }, { name: 'Tacos', price: 3 }, { name: 'burritos', price: 12 }] },
  { name: 'case folding', rows: [{ name: 'ΣΑΣ', price: 5 }, { name: 'σας', price: 6 }, { name: 'İstanbul trips', price: 700 }, { name: 'i̇stanbul trips', price: 800 }, { name: 'Straße', price: 4 }, { name: 'STRASSE', price: 9 }, { name: 'ǅ', price: 2 }, { name: 'ǆ', price: 3 }] },
  { name: 'prices that round', rows: [{ name: 'a', price: 1.005 }, { name: 'b', price: 2.675 }, { name: 'c', price: 0.125 }, { name: 'd', price: 0.135 }, { name: 'e', price: 1.115 }, { name: 'f', price: 99.995 }, { name: 'g', price: 0.004 }, { name: 'h', price: 0.005 }] },
  { name: 'no price at all', rows: [{ name: 'free?', price: null }, { name: 'second', price: 4 }] },
  { name: 'spaces kept as given', rows: [{ name: ' a ', price: 1 }, { name: 'a', price: 2 }] },
  { name: 'many rows in order', rows: Array.from({ length: 12 }, (_, index) => ({ name: `Thing ${index % 8}`, price: index + 0.5 })) },
];

/* -------------------------------------------------------------------------- */
/* isCompareCategory                                                          */
/* -------------------------------------------------------------------------- */

const CATEGORY_NAMES = ['Travel', 'travel', 'Groceries', 'groceries', 'Dining Out', 'Coffee & Snacks', 'Shopping', 'Entertainment', 'Housing', 'Other', 'Transport', 'Clothing', 'Gifts', ''];
const GROUP_NAMES = ['Food', 'food', 'Fun', 'Shopping', 'Living', 'Getting Around', 'Health', 'Other', 'Money In', 'Excluded', 'Education', 'Fees', ''];

/* -------------------------------------------------------------------------- */
/* The windows and subjects                                                   */
/* -------------------------------------------------------------------------- */

/** Days the window is asked for: either side of March 1, year ends, a leap day, and the days a year back lands on. */
const WINDOW_TODAYS = [
  '2026-10-16', '2026-10-01', '2026-07-20', '2026-07-19', '2026-07-21', '2026-03-01', '2026-02-28', '2026-02-27', '2026-01-01', '2026-01-31',
  '2026-12-31', '2027-01-01', '2027-02-28', '2027-03-01', '2028-02-28', '2028-02-29', '2028-03-01', '2025-03-01', '2025-02-28', '2025-12-31',
  '2024-02-29', '2024-03-01', '2023-12-31',
];

/** The limits comparisonSubjects is asked for (null leaves the website's default of 3). */
const LIMITS = [null, 1, 2, 3, 5, 10, 0];

/**
 * A history built to reach every way a subject can be chosen: a merchant that is exactly 80% of its category,
 * one that is just under, two merchants that split a category, a merchant spread over two categories, a merchant that
 * is dominant in two categories (shown once), refunds that leave less than $20, tied categories, spellings of one
 * merchant, names that need care in a link, categories that are not compared, a split purchase, and spending
 * before and after the window.
 */
function subjectHistory() {
  let next = 1;
  const id = () => `cmp-${String(next++).padStart(3, '0')}`;
  const txns = [];
  const buy = (date, merchant, dollars, category, extra = {}) => txns.push(purchase(id(), date, merchant, dollars, category, extra));
  const give = (date, merchant, dollars, category) => txns.push(refund(id(), date, merchant, dollars, category));

  // Before the window (2025) and after "today": never counted.
  buy('2025-06-01', 'Ancient Diner', 900, 'Dining Out');
  buy('2026-12-20', 'Future Diner', 900, 'Dining Out');

  // Exactly 80% of Dining Out: dominant (80 >= 100 * 0.8).
  buy('2026-02-03', 'Pizza Palace', 50, 'Dining Out');
  buy('2026-04-03', 'pizza palace', 30, 'Dining Out'); // another spelling of the same merchant
  buy('2026-05-03', 'Taco Spot', 20, 'Dining Out');
  // Just under 80% of Entertainment: the category stands.
  buy('2026-02-10', 'Cinema One', 79.99, 'Entertainment');
  buy('2026-02-11', 'Arcade', 20.01, 'Entertainment');
  // Shopping split between two: neither is dominant.
  buy('2026-03-05', 'Book Nook', 60, 'Shopping');
  buy('2026-03-06', 'Thread Hub', 50, 'Shopping');
  // Travel is a single merchant.
  buy('2026-06-10', 'Air Fares', 400, 'Travel');
  // Clothing: two merchants that tie at 60 each, and a return store whose refund leaves $10 (under $20).
  buy('2026-04-01', 'Clothes A', 60, 'Clothing');
  buy('2026-04-02', 'Clothes B', 60, 'Clothing');
  buy('2026-07-02', 'Return Store', 100, 'Clothing');
  give('2026-07-03', 'Return Store', 90, 'Clothing');
  // A merchant in two choice categories (Personal Care is its main one), and a category that is not a choice.
  buy('2026-05-10', 'Wellness Hub', 90, 'Personal Care');
  buy('2026-05-12', 'Wellness Hub', 20, 'Shopping');
  buy('2026-05-11', 'Wellness Hub', 30, 'Health & Fitness'); // Health isn't a choice category: not counted
  buy('2026-07-01', 'Spa Day', 100, 'Personal Care');
  give('2026-07-05', 'Spa Day', 15, 'Personal Care');
  // Dominant in two categories at once: shown once.
  buy('2026-06-20', 'Combo Place', 90, 'Coffee & Snacks');
  buy('2026-06-23', 'Small Cafe', 10, 'Coffee & Snacks');
  buy('2026-06-21', 'Combo Place', 85, 'Gifts');
  buy('2026-06-22', 'Gift Box', 15, 'Gifts');
  // Names that need care when written into a link.
  buy('2026-08-01', "Joe's Café & Bar", 140, 'Dining Out');
  buy('2026-08-02', 'Ünï 😀 Place', 30, 'Dining Out');
  buy('2026-08-03', '100% Juice "Bar" (a+b)', 25, 'Dining Out');
  // Not compared: groceries, housing, unknown category.
  buy('2026-08-04', 'Fresh Mart', 500, 'Groceries');
  buy('2026-08-05', 'Landlord', 900, 'Housing');
  buy('2026-08-06', 'Mystery Vendor', 700, 'Mystery');
  // A split purchase counts part by part.
  buy('2026-08-07', 'Big Store', 100, 'Groceries', { split: [{ kind: 'spend', cat: 'Groceries', amt: 70 }, { kind: 'spend', cat: 'Shopping', amt: 30 }] });
  // Reversed and pending charges, and money in.
  buy('2026-08-08', 'Cancelled Cafe', 300, 'Dining Out', { status: 'reversed' });
  buy('2026-08-09', 'Pending Cafe', 22, 'Dining Out', { status: 'pending' });
  txns.push(otherTransaction(id(), '2026-08-10', 'Moved', -250, 'transfer', 'Transfer'));
  return txns;
}

/** A history whose categories all tie, from merchants that tie too, so the order they came in decides. */
function tieHistory() {
  let next = 1;
  const id = () => `tie-${String(next++).padStart(3, '0')}`;
  const txns = [];
  for (const [category, first, second] of [['Dining Out', 'Diner A', 'Diner B'], ['Entertainment', 'Fun A', 'Fun B'], ['Shopping', 'Shop A', 'Shop B'], ['Clothing', 'Wear A', 'Wear B'], ['Gifts', 'Gift A', 'Gift B']]) {
    txns.push(purchase(id(), '2026-09-01', first, 50, category));
    txns.push(purchase(id(), '2026-09-02', second, 50, category));
  }
  // One merchant that is dominant in every category with the same amount.
  for (const category of ['Dining Out', 'Entertainment', 'Shopping']) txns.push(purchase(id(), '2026-09-03', 'Everywhere', 400, category));
  return txns;
}

/** One merchant that is all of its category, for each of several names that need care when written into a link. */
function linkNameHistory() {
  const names = [
    ['Dining Out', "Joe's Café & Bar", 140], ['Entertainment', 'Ünï 😀 Arcade', 60], ['Shopping', '100% Juice "Bar" (a+b)', 50],
    ['Travel', 'Zürich ~ Tours *1*!', 300], ['Clothing', 'Sp ace/Slash?x=1#h', 40], ['Gifts', '日本 <gifts> [x] {y} | \\ ^ `', 35], ['Coffee & Snacks', 'a@b:c;d,e$f=g', 25],
  ];
  return names.map(([category, merchant, dollars], index) => purchase(`link-${index + 1}`, `2026-08-${String(index + 1).padStart(2, '0')}`, merchant, dollars, category));
}

/** A few more histories that start at other times of the year, so the window label and window start differ. */
function windowHistories() {
  const everyDay = (first, last, merchant, category, dollars) => {
    const txns = [];
    let count = 1;
    for (let date = new Date(`${first}T00:00:00Z`); date <= new Date(`${last}T00:00:00Z`); date.setUTCDate(date.getUTCDate() + 1)) {
      txns.push(purchase(`w-${merchant}-${count++}`, date.toISOString().slice(0, 10), merchant, dollars, category));
    }
    return txns;
  };
  return [
    { name: 'history from January 1', txns: everyDay('2026-01-01', '2026-10-16', 'Daily Cafe', 'Coffee & Snacks', 4) },
    { name: 'history from last December', txns: everyDay('2025-12-20', '2026-02-20', 'Winter Cafe', 'Dining Out', 9) },
    { name: 'history from over a year ago', txns: everyDay('2025-01-01', '2026-02-10', 'Long Cafe', 'Dining Out', 9) },
    { name: 'history from exactly 365 days back', txns: everyDay('2025-02-21', '2026-02-20', 'Year Cafe', 'Dining Out', 5) },
  ];
}

/** The days comparisonSubjects is asked about for a database whose own days are `own`. */
function subjectTodays(own) {
  return [...new Set([...own, '2026-10-16', '2026-02-20', '2026-03-01', '2026-02-28', '2026-12-31', '2027-02-10'])].sort();
}

/* -------------------------------------------------------------------------- */
/* Writing the answers                                                        */
/* -------------------------------------------------------------------------- */

export default async function exportComparisons() {
  const comparisons = await importWebModule('finance/comparisons.js');

  /* comparisonFor */
  const amountsAndLists = [];
  for (const { name, list } of LISTS) {
    const used = list ?? comparisons.DEFAULT_COMPARISONS;
    for (const amount of AMOUNTS) {
      amountsAndLists.push({
        list: name,
        amount,
        seeds: SEEDS.map((seed) => ({
          seed,
          picks: OFFSETS.map((offset) => ({ offset, result: comparisons.comparisonFor(amount, used, { seed, offset }) })),
          oddOffsets: ODD_OFFSETS.map((offset) => ({ offsetText: String(offset), result: comparisons.comparisonFor(amount, used, { seed, offset }) })),
          withoutOffset: comparisons.comparisonFor(amount, used, { seed }),
        })),
        withoutOptions: comparisons.comparisonFor(amount, used),
      });
    }
  }

  // One amount all the way along a list's candidates: every offset from 0 to 40, for a few seeds.
  const walks = [];
  for (const { name, list } of LISTS) {
    const used = list ?? comparisons.DEFAULT_COMPARISONS;
    for (const amount of [150, 412.33, 3300]) {
      for (const seed of ['Dining Out', 'Travel', '']) {
        walks.push({
          list: name,
          amount,
          seed,
          results: Array.from({ length: 41 }, (_, offset) => comparisons.comparisonFor(amount, used, { seed, offset })),
        });
      }
    }
  }

  const specialAmounts = SPECIAL_AMOUNTS.map((text) => ({
    text,
    result: comparisons.comparisonFor(Number(text), comparisons.DEFAULT_COMPARISONS, { seed: 'Dining Out' }),
  }));

  const junk = junkCases().map(({ description, input, clean }) => ({
    description,
    clean,
    runs: [15.5, 100, 412.33, 1000].flatMap((amount) => ['', 'Dining Out', 'x'].map((seed) => ({
      amount,
      seed,
      result: comparisons.comparisonFor(amount, input, { seed }),
    }))),
  }));

  /* parseComparisonRow and comparisonListFromRows */
  const rows = ROW_TEXTS.map(([nameText, priceText]) => ({ nameText, priceText, result: comparisons.parseComparisonRow(nameText, priceText) }));
  const rowLists = ROW_SETS.map(({ name, rows: given }) => ({ name, rows: given, result: comparisons.comparisonListFromRows(given) }));

  /* isCompareCategory */
  const categories = [];
  for (const categoryName of CATEGORY_NAMES) {
    for (const group of GROUP_NAMES) categories.push({ categoryName, group, result: comparisons.isCompareCategory(categoryName, group) });
  }

  /* comparisonWindow and comparisonSubjects, on the demo and on made-up databases */
  const databases = [];
  const addDatabase = (name, kind, input, database, own) => databases.push({ name, kind, input, database, todays: subjectTodays(own) });

  addDatabase('demo', 'demo', null, await loadDemoDatabase(), ['2026-10-16', '2026-07-20', '2026-09-30', '2026-10-31']);
  for (const dataset of await loadDatasets()) {
    if (dataset.name === 'demo') continue;
    addDatabase(dataset.name, 'drive', dataset.input, dataset.database, dataset.todays);
  }
  const made = [{ name: 'every way to choose a subject', txns: subjectHistory() }, { name: 'tied categories and merchants', txns: tieHistory() }, { name: 'merchant names that need care in a link', txns: linkNameHistory() }, ...windowHistories()];
  for (const history of made) {
    const built = await madeUpDatabase(history.name, history.txns, { today: '2026-10-16' });
    addDatabase(history.name, 'made-up', madeUpInput(built), built.database, ['2026-10-16']);
  }

  const windows = [];
  const subjects = [];
  for (const { name, kind, input, database, todays } of databases) {
    windows.push({
      name,
      kind,
      input,
      runs: [...new Set([...todays, ...WINDOW_TODAYS])].sort().map((today) => ({ today, result: comparisons.comparisonWindow(database, today) })),
    });
    subjects.push({
      name,
      kind,
      input,
      runs: todays.flatMap((today) => LIMITS.map((limit) => ({
        today,
        limit,
        result: limit === null ? comparisons.comparisonSubjects(database, { today }) : comparisons.comparisonSubjects(database, { today, limit }),
      }))),
    });
  }

  save('comparisons.json', {
    defaultComparisons: comparisons.DEFAULT_COMPARISONS,
    minimumCount: comparisons.MINIMUM_COUNT,
    maximumCount: comparisons.MAXIMUM_COUNT,
    lists: LISTS.map(({ name, list }) => ({ name, list })),
    amountsAndLists,
    walks,
    specialAmounts,
    junk,
    rows,
    rowLists,
    categories,
    windows,
    subjects,
  });
}
