// The databases and questions the "Ask your money" section (sections/ask.mjs) runs the website's code on:
// the demo, a rich made-up database full of tricky merchant names, and some tiny ones for the edges.
//
// This is a helper, not a section (it lives next to lib.mjs, not in sections/). The made-up databases are built by
// the website's own buildDatabase through made-up-databases.mjs, and their raw input is saved with the answers so
// the Kotlin test can build the same data (see MadeUpDatabase.kt in android/core/src/test).
// Everything here is deterministic: the "random" days come from a small seeded generator.

import { housingDatabases } from './housing-scenarios.mjs';
import { madeUpDatabase, purchase, refund, moneyIn, oneTimePurchase, otherTransaction } from './made-up-databases.mjs';
import { loadDemoDatabase } from './lib.mjs';

/* -------------------------------------------------------------------------- */
/* A seeded random generator and small helpers                                */
/* -------------------------------------------------------------------------- */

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

/** "2026-10-16" plus some days, worked out in UTC so a daylight-saving change can't throw it. */
function plusDays(isoDate, count) {
  const date = new Date(`${isoDate}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
}

/* -------------------------------------------------------------------------- */
/* The rich made-up database                                                  */
/* -------------------------------------------------------------------------- */

// [merchant, category, smallest amount, biggest amount, how often (a weight)].
// Many names are chosen to trip a question reader: a month, a weekday or a question word inside a name, a name that
// is also an everyday word, one that is a single question word, digits, an apostrophe, an accent and an ampersand.
const SHOPS = [
  ['Uber', 'Transport', 8, 35, 6],
  ['Uber Eats', 'Dining Out', 12, 40, 5],
  ['Lyft', 'Transport', 7, 30, 3],
  ['Coffee', 'Coffee & Snacks', 3, 7, 5], // a café really called "Coffee"
  ['May’s Bakery', 'Coffee & Snacks', 4, 12, 4],
  ['Top Shop', 'Shopping', 10, 80, 3],
  ['Total', 'Shopping', 5, 60, 2], // a one-word merchant that is a question word
  ['Last Call Bar', 'Entertainment', 10, 45, 3],
  ['7-Eleven', 'Coffee & Snacks', 2, 15, 4],
  ['Café Rio', 'Dining Out', 9, 25, 3],
  ['Forever 21', 'Clothing', 15, 90, 2],
  ['March Madness Pizza', 'Dining Out', 10, 30, 3],
  ['Trader Joe’s', 'Groceries', 15, 90, 5],
  ['Whole Foods', 'Groceries', 20, 120, 4],
  ['Campus Bookstore', 'Education', 10, 150, 2],
  ['Pharmacy Plus', 'Health & Fitness', 5, 40, 3],
  ['Sunday Brunch Club', 'Dining Out', 15, 45, 2],
  ['Best Buy', 'Shopping', 20, 300, 1],
  ['Delta Airlines', 'Travel', 120, 600, 1],
  ['Müller Drogerie', 'Personal Care', 5, 30, 2],
  ['Ben & Jerry’s', 'Coffee & Snacks', 4, 10, 2],
  ['Shell', 'Transport', 25, 55, 2],
];

/** Bits of text that go on some purchases, so questions can search notes, bank text and receipts. */
const NOTES = ['whey protein powder', 'birthday gift for sam', 'team lunch', 'textbook rental'];

/** A year and a half of days, with the odd refund, reversal, split, pending charge, money in, transfer and investment. */
function richTransactions() {
  const random = makeRandom(20261016);
  const txns = [];
  let nextId = 1;
  const nextCode = () => `ask-${String(nextId++).padStart(4, '0')}`;
  const totalWeight = SHOPS.reduce((sum, shop) => sum + shop[4], 0);

  const pickShop = () => {
    let roll = random() * totalWeight;
    for (const shop of SHOPS) {
      roll -= shop[4];
      if (roll < 0) return shop;
    }
    return SHOPS[0];
  };

  for (let date = '2025-02-10'; date <= '2026-10-16'; date = plusDays(date, 1)) {
    const count = Math.floor(random() * 2.6);
    for (let index = 0; index < count; index++) {
      const [merchant, category, least, most] = pickShop();
      const amount = toCents(least + random() * (most - least));
      const extra = {};
      if (random() < 0.5) extra.time = `${twoDigits(Math.floor(random() * 24))}:${twoDigits(Math.floor(random() * 60))}`;
      if (random() < 0.07) extra.note = NOTES[Math.floor(random() * NOTES.length)];
      if (random() < 0.05) extra.desc = `POS DEBIT ${merchant.toUpperCase()} ${Math.floor(random() * 9000)}`;
      if (random() < 0.03) extra.receipt = { file: 'f1', name: 'receipt.png', summary: `Wireless mouse and batteries · $${amount}` };
      const roll = random();
      const id = nextCode();
      if (roll < 0.06) txns.push(refund(id, date, merchant, amount, category, extra));
      else if (roll < 0.08) txns.push(purchase(id, date, merchant, amount, category, { ...extra, status: 'reversed' }));
      else if (roll < 0.1) txns.push(purchase(id, date, merchant, amount, category, { ...extra, status: 'pending' }));
      else if (roll < 0.13) {
        // One purchase counted as two parts (a split's amounts are plain sizes, with no sign).
        const first = toCents(amount * 0.6);
        const second = toCents(amount * 0.4);
        txns.push(purchase(id, date, merchant, toCents(first + second), 'Groceries', {
          ...extra, split: [{ kind: 'spend', cat: 'Groceries', amt: first }, { kind: 'spend', cat: 'Shopping', amt: second }],
        }));
      } else txns.push(purchase(id, date, merchant, amount, category, extra));
    }

    // Money in and out that isn't spending.
    if (date.endsWith('-01')) txns.push(moneyIn(nextCode(), date, 'Mom', 600, 'Family Support', 'family'));
    if (date.endsWith('-15')) txns.push(moneyIn(nextCode(), date, 'Campus Job', 420.5, 'Paybacks', 'income'));
    if (date.endsWith('-28')) txns.push(moneyIn(nextCode(), date, 'Bank interest', 0.84, 'Interest', 'income'));
    if (date.endsWith('-20')) txns.push(otherTransaction(nextCode(), date, 'Brokerage', -100, 'invest', 'Investing', { cp: 'brokerage' }));
    if (date.endsWith('-07')) txns.push(otherTransaction(nextCode(), date, 'To Demo Savings', -50, 'transfer', 'Transfer'));
  }

  // A subscription that bills on the 5th every month and one that stopped months ago.
  for (let month = '2025-03'; month <= '2026-10'; month = nextMonth(month)) {
    txns.push(purchase(nextCode(), `${month}-05`, 'StreamBox', 14.99, 'Bills & Subscriptions', { time: '06:00' }));
    txns.push(purchase(nextCode(), `${month}-12`, 'Phone plan', 35, 'Bills & Subscriptions'));
    if (month <= '2026-03') txns.push(purchase(nextCode(), `${month}-21`, 'Meal Box', 29, 'Groceries'));
  }

  // Two purchases of the very same amount at the very same moment (a tie for "biggest").
  txns.push(purchase(nextCode(), '2026-09-20', 'Best Buy', 999, 'Shopping'));
  txns.push(purchase(nextCode(), '2026-09-20', 'Delta Airlines', 999, 'Travel'));
  // One purchase that is far bigger than anything else, with a refund of part of it.
  txns.push(purchase(nextCode(), '2026-06-02', 'Delta Airlines', 1450, 'Travel', { time: '09:30' }));
  txns.push(refund(nextCode(), '2026-06-09', 'Delta Airlines', 250, 'Travel'));
  // One-time purchases (kept out of regular spending): a few with the category they came from, a refund of one, one
  // that was cancelled, one with no memory of its category, and enough in 2025 that a list of them has to be cut.
  txns.push(oneTimePurchase(nextCode(), '2026-09-12', 'SkyLine Airlines', 389, 'Travel', { time: '21:40' }));
  txns.push(oneTimePurchase(nextCode(), '2026-10-03', 'Hotel Harbor', 640, 'Travel'));
  txns.push(otherTransaction(nextCode(), '2026-10-05', 'Hotel Harbor', 140, 'one_off', 'One-time', { was: 'Travel' }));
  txns.push(oneTimePurchase(nextCode(), '2026-05-20', 'Laptop Store', 1200, 'Shopping'));
  txns.push(oneTimePurchase(nextCode(), '2026-09-02', 'Cancelled Flights', 800, 'Travel', { status: 'reversed' }));
  txns.push(oneTimePurchase(nextCode(), '2026-09-25', 'Mystery Seller', 75, ''));
  for (let index = 0; index < 12; index++) txns.push(oneTimePurchase(nextCode(), plusDays('2025-03-01', index * 9), `Gadget Shop ${index + 1}`, 30 + index * 11, 'Shopping'));
  // Today's spending and a purchase yesterday, so "today" and "yesterday" have something to say.
  txns.push(purchase(nextCode(), '2026-10-16', 'Coffee', 4.25, 'Coffee & Snacks', { time: '08:10' }));
  txns.push(purchase(nextCode(), '2026-10-15', 'Uber', 18.4, 'Transport', { time: '23:50' }));
  // A one-time purchase in February 2025, before the history's first whole month, so "average per month in 2025"
  // shows whether its one-time sentence uses the whole months or the whole year; and a refund of a one-time
  // purchase in August 2026 with none bought that month, so "october vs august" can't show a negative one-time.
  txns.push(oneTimePurchase('rich-ot-feb', '2025-02-15', 'Gadget Shop', 45, 'Shopping'));
  txns.push(otherTransaction('rich-ot-aug', '2026-08-10', 'Hotel Harbor', 200, 'one_off', 'One-time', { was: 'Travel' }));
  return txns;
}

function nextMonth(month) {
  const [year, number] = month.split('-').map(Number);
  return number === 12 ? `${year + 1}-01` : `${year}-${twoDigits(number + 1)}`;
}

/* -------------------------------------------------------------------------- */
/* The small made-up databases                                                */
/* -------------------------------------------------------------------------- */

/** A month where refunds outweigh purchases, so a total comes out below zero. */
function refundHeavy() {
  return [
    purchase('rh-1', '2026-10-01', 'Shoe Shop', 20, 'Shopping', { time: '09:30' }),
    refund('rh-2', '2026-10-02', 'Shoe Shop', 200, 'Shopping', { time: '10:15' }),
    purchase('rh-3', '2026-10-03', 'Cafe', 4.5, 'Coffee & Snacks'),
    refund('rh-4', '2026-10-04', 'Cafe', 4.5, 'Coffee & Snacks'),
    moneyIn('rh-5', '2026-10-05', 'Mom', 50, 'Family Support', 'family'),
  ];
}

/** Two merchants one letter apart and a category-sounding merchant, for "did you mean" and for ties. */
function lookalikes() {
  const txns = [];
  let id = 1;
  const add = (date, merchant, dollars, category) => txns.push(purchase(`la-${id++}`, date, merchant, dollars, category));
  for (const date of ['2026-08-03', '2026-08-17', '2026-09-02', '2026-09-30', '2026-10-09']) {
    add(date, 'Uber', 12, 'Transport');
    add(date, 'Uber Eats', 12, 'Dining Out');
    add(date, 'Ubar', 12, 'Dining Out');
    add(date, 'Cuber', 12, 'Shopping');
    add(date, 'Tuber', 12, 'Groceries');
    add(date, 'Café', 5, 'Coffee & Snacks');
    add(date, 'Cafe Nero', 5, 'Coffee & Snacks');
    add(date, 'Groceries', 20, 'Groceries'); // a merchant with a category's name
    add(date, 'Rent Co', 9, 'Housing');
    add(date, 'Mixed Grill Bar', 9, 'Dining Out');
  }
  return txns;
}

/** A leap year with a purchase on Feb 29. */
function leapYear() {
  const random = makeRandom(29);
  const txns = [];
  let id = 1;
  for (let date = '2028-01-01'; date <= '2028-03-05'; date = plusDays(date, 1)) {
    const count = Math.floor(random() * 2.4);
    for (let index = 0; index < count; index++) {
      const shop = ['Corner Store', 'Bus Line', 'Pasta House'][Math.floor(random() * 3)];
      const category = { 'Corner Store': 'Groceries', 'Bus Line': 'Transport', 'Pasta House': 'Dining Out' }[shop];
      txns.push(purchase(`ly-${id++}`, date, shop, toCents(4 + random() * 30), category));
    }
  }
  txns.push(purchase(`ly-${id++}`, '2028-02-29', 'Leap Cafe', 7.77, 'Coffee & Snacks'));
  return txns;
}

/** History that starts partway through a month and runs across a year boundary. */
function acrossNewYear() {
  const random = makeRandom(2027);
  const txns = [];
  let id = 1;
  for (let date = '2026-11-18'; date <= '2027-02-10'; date = plusDays(date, 1)) {
    const count = Math.floor(random() * 2.4);
    for (let index = 0; index < count; index++) {
      const shop = ['Winter Market', 'Metro Card', 'Noodle Bar', 'Gym Club'][Math.floor(random() * 4)];
      const category = { 'Winter Market': 'Groceries', 'Metro Card': 'Transport', 'Noodle Bar': 'Dining Out', 'Gym Club': 'Health & Fitness' }[shop];
      txns.push(purchase(`ny-${id++}`, date, shop, toCents(5 + random() * 40), category, random() < 0.4 ? { time: '12:30' } : {}));
    }
  }
  return txns;
}

/* -------------------------------------------------------------------------- */
/* The datasets                                                               */
/* -------------------------------------------------------------------------- */

/**
 * Every database the section runs on:
 *   { name, made,      // made: null for the demo, otherwise what madeUpDatabase gave
 *     database, today, // the website's built database, and the day questions are asked on by default
 *     todays,          // other days to ask the questions that depend on today on
 *     kind,            // 'demo' | 'rich' | 'small': which merchants and categories the subject questions use
 *     size }           // 'full' | 'medium' | 'small': how many questions are asked
 */
export async function askDatasets() {
  const demo = await loadDemoDatabase();
  const rich = await madeUpDatabase('rich', richTransactions(), { today: '2026-10-16' });
  const richLater = await madeUpDatabase('rich, a year on', richTransactions(), { today: '2027-03-04' });
  const smalls = [
    await madeUpDatabase('empty', [], { today: '2026-10-16' }),
    await madeUpDatabase('single purchase', [purchase('sp-1', '2026-10-16', 'Lunch Place', 12.5, 'Dining Out', { time: '13:39' })], { today: '2026-10-16' }),
    await madeUpDatabase('refunds outweigh purchases', refundHeavy(), { today: '2026-10-10' }),
    await madeUpDatabase('lookalike names', lookalikes(), { today: '2026-10-16' }),
    await madeUpDatabase('leap year', leapYear(), { today: '2028-03-05' }),
    await madeUpDatabase('across the new year', acrossNewYear(), { today: '2027-02-10' }),
  ];

  // Housing set apart and counted as regular spending, on the histories with a landlord, a returned deposit and a split.
  const housing = (await housingDatabases()).filter(({ history }) => history.startsWith('rent on the 1st') || history.startsWith('rent paid by card'));

  return [
    { name: 'demo', kind: 'demo', size: 'full', made: null, database: demo, today: '2026-10-16', todays: ['2026-10-04', '2026-10-11', '2026-08-31', '2026-11-30', '2027-01-03', '2026-07-20', '2026-07-03', '2026-06-01', '2026-08-01'] },
    { name: 'rich', kind: 'rich', size: 'medium', made: rich, database: rich.database, today: '2026-10-16', todays: ['2026-10-04', '2026-01-01', '2026-03-31', '2026-12-31'] },
    { name: 'rich, a year on', kind: 'rich', size: 'small', made: richLater, database: richLater.database, today: '2027-03-04', todays: [] },
    ...smalls.map((made) => ({ name: made.name, kind: 'small', size: 'small', made, database: made.database, today: made.today, todays: [] })),
    ...housing.map(({ made }) => ({ name: made.name, kind: 'housing', size: 'medium', made, database: made.database, today: made.today, todays: ['2026-11-12', '2026-12-02'] })),
  ];
}

/* -------------------------------------------------------------------------- */
/* The questions                                                              */
/* -------------------------------------------------------------------------- */

/** Ways of saying when, every one of which the website reads somehow. */
const PERIOD_PHRASES = [
  'this month', 'last month', 'this year', 'last year', 'this week', 'last week', 'today', 'yesterday', 'this weekend', 'last weekend',
  'last saturday', 'this saturday', 'last monday', 'last 30 days', 'last 7 days', 'past two weeks', 'previous 3 months', 'past month',
  'past year', 'last 12 months', 'last 1 year', 'a week ago', '3 days ago', 'two months ago', 'a month ago', '2 weeks ago', 'a year ago',
  'in september', 'in sep', 'in october', 'in july', 'in august', 'in december', 'in march', 'last march', 'last september',
  'in september 2026', 'in sep 2026', 'in 2025', 'in 2026', 'in 2027', '2026-09', '2026-09-15', 'on 2026-09-15', 'on oct 5', 'on 5th oct',
  'oct 5, 2026', 'since sep 5', 'since september', 'since 2026-09-01', 'since 2025', 'since the beginning', 'between july and august',
  'between march and may', 'between sep 1 and sep 15', 'from aug 1 to aug 15', 'from december to march', 'from 2026-07-01 to 2026-09-30',
  'year to date', 'ytd', 'all time', 'ever', 'to date', 'in total', 'on feb 29', 'on 2026-02-31', 'in 2026-13', 'in 1850', 'in 2200',
  'on 2027-03-01', 'since 2027', 'in june', 'in jan 2026', 'in march 2025', 'in february', 'on dec 31', 'on jan 1', 'in march 0050',
  'since march 0050', 'between march 0050 and may 0060', 'on 0050-03-05', 'in 1999-12',
  'a day ago', 'last 5000 days', '0 days ago', 'last 2 years', 'the last 3 weeks', 'previous week', 'prior month', 'current month',
  'current year', 'this day', 'last day',
  // Semesters (Spring Jan–May, Summer Jun–Jul, Fall Aug–Dec), and words that only look like one.
  'this semester', 'last semester', 'past semester', 'current semester', 'previous semester', 'in fall 2026', 'fall 2026',
  'in spring 2026', 'in summer 2026', 'in fall 2025', 'in spring 2027', 'in fall 1850', 'in spring 2200', 'in the fall', 'this fall',
  // Seasons with no year, and "autumn" for fall. A bare "spring" or "autumn" is not a period.
  'autumn 2026', 'in autumn 2025', 'this spring', 'this summer', 'this autumn', 'current fall', 'last fall', 'last spring', 'last summer',
  'past fall', 'previous autumn', 'during the summer', 'over the summer', 'in the spring', 'in the autumn', 'in spring', 'autumn',
  'in fall', 'in summer', 'during autumn', 'fall semester', 'the fall semester', 'in the spring semester', 'last fall semester',
  'this summer semester', 'fall semester 2026', 'spring semester 2026', 'summer of 2026', 'in the summer of 2026', 'fall of 2025', 'semester',
];

/** Templates that take a period: {P} is replaced by each of the phrases. */
const PERIOD_TEMPLATES = [
  'how much did I spend {P}',
  'spending {P}',
  'how much did I spend on coffee {P}',
  'biggest purchase {P}',
  'how many purchases {P}',
  'where did my money go {P}',
  'average spend per day {P}',
  'how much money came in {P}',
  'top merchants {P}',
  'when did I last buy coffee {P}',
  'how much did I save {P}',
  'show me food {P}',
];

/** A shorter list of the periods, for the templates that only need a few. */
const SOME_PERIODS = ['this month', 'last month', 'this year', 'in september', 'last 30 days', 'since sep 5', 'between july and august', 'all time', 'in 2025', 'yesterday', 'this semester', 'in fall 2026'];

/**
 * Templates that take a subject: {S} is replaced by a merchant, a category, a group or a word in a note.
 * They are asked with no period and with a few.
 */
const SUBJECT_TEMPLATES = [
  'how much did I spend on {S}',
  '{S}',
  '{S} this month',
  'spent on {S} last month',
  'how many times did I go to {S}',
  'when did I last go to {S}',
  'when did I go to {S}',
  'biggest purchase at {S}',
  'average purchase at {S}',
  'typical {S} purchase',
  'average {S} per week',
  'average {S} per month',
  'what did I buy at {S}',
  'show {S} in september',
  '{S} per day',
  'where did I buy {S}',
  'top merchants for {S}',
  'how much on {S} on weekends',
  'how much on {S} last saturday',
];

/** Questions that compare two things; {A} and {B} are subjects. */
const COMPARE_TEMPLATES = [
  '{A} vs {B}',
  'compare {A} and {B}',
  '{A} versus {B} this year',
  'did I spend more on {A} or {B}',
  'did I spend less on {A} or {B}',
  'which is more {A} or {B} in september',
  '{A} and {B}',
  'how much on {A} and {B}',
  '{A} against {B} last month',
  'difference between {A} and {B}',
];

/** Questions with no subject and no period. */
const PLAIN_QUESTIONS = [
  'how much one-time this month', 'one-time purchases', 'how much on One-time', 'one time', 'one-time', 'how much one-time', 'one-time last month',
  'one-time purchases in september', 'one-time purchases this year', 'one-time in 2025', 'one-time all time', 'one-time between july and august',
  'how many one-time purchases', 'top one-time', 'one-time on weekends', 'one-time coffee', 'one time coffee', 'one-time vs regular spending',
  'how much did I spend on one-time', 'show me one-time purchases', 'one-time purchases in october', 'one-time purchases yesterday', 'one-time in march 0050',
  'one-time budget', 'biggest one-time purchase', 'when was my last one-time purchase', 'one-time purchases last week', 'one-time purchases today',
  'show my spending in october', 'show my spending in september', 'average per day in october', 'average per week in september', 'average per month in 2025',
  'compare september and october', 'september vs october', 'october vs august', 'spent more in september or october', 'show food in october',
  'how much can I spend', 'what can I afford', 'how much money do I have left to spend', 'balance', 'spendable', 'what can I spend',
  'what subscriptions do I have', 'recurring', 'my subscriptions', 'memberships', 'subscriptions last month', 'subscriptions in september',
  'how much did I spend on subscriptions in september vs october', 'subscriptions on weekends', 'subscriptions for coffee',
  'how much did I invest', 'invested this year', 'how much did I invest last month', 'investment total', 'invest in coffee',
  'did I spend more than I made', 'did I spend more than I earned this month', 'how much did I save', 'savings last month', 'net this month',
  'am I in the red this month', 'did I break even last month', 'overspent this year', 'how much did I save on coffee',
  'how much did I earn', 'income this year', 'how much did I get paid', 'when did I get paid', 'salary in september',
  'family support this year', 'how much family support in september', 'money in from mom', 'how much came in', 'deposits last month',
  'how much did I make last month', 'money in on weekends', 'interest this year', 'bonus last month', 'rewards',
  'am I over budget', 'am I over budget on groceries', 'budget', 'budget this month', 'budget last month', 'budget in september',
  'budget for groceries', 'budget for coffee', 'budget for food', 'budget for dining out and groceries', 'how much do I have left on groceries',
  'how much is left on my dining out budget', 'left on entertainment', 'remaining budget', 'am I on track', 'am I on track this month',
  'budget this year', 'budget between july and august', 'budget on weekends', 'over budget on fitness', 'budget for 7-eleven',
  'budget in 2025', 'budget a month ago', 'budget two months ago', 'budget next month', 'budget in december',
  'budget for campus burrito', 'budget in march 0050', 'what is my budget', 'budgets',
  'when was my biggest purchase', 'what was my biggest purchase this year', 'largest purchase', 'most expensive thing I bought',
  'priciest purchase last month', 'biggest purchase', 'biggest single purchase this month', 'highest purchase', 'costliest',
  'latest purchase', 'most recent purchase', 'last purchase', 'last thing I bought', 'when did I last spend', 'when did I last buy',
  'when did I spend', 'when did I invest', 'when did I save', 'when was it', 'when', 'where did I last buy coffee', 'when did I last go out',
  'where did my money go', 'where did my money go this year', 'where did all my money go last month', 'what do I spend the most on',
  'what do I spend most on', 'where do I spend the most', 'where do I shop most', 'where did I buy coffee', 'where did I spend', 'breakdown',
  'spending breakdown by category', 'breakdown by merchant', 'top categories', 'top merchants', 'top 3 merchants', 'top 20 categories',
  'top 0 merchants', 'top 07 places', 'top 8 stores last month', 'top spending', 'top', 'most money on', 'biggest categories', 'biggest merchants',
  'average spending', 'average per week', 'average per month', 'average per year', 'weekly spending', 'monthly average', 'daily spend',
  'average purchase', 'typical purchase', 'median purchase', 'usual spend', 'how much do I spend a day', 'how much do I spend per week on weekends',
  'how much do I spend on average', 'average', 'mean', 'on average', 'average per purchase', 'average per week this month',
  'average per month this year', 'average per month in 2025', 'average per month since sep 5', 'average per month last month',
  'average per month in september', 'average per year this year', 'average per week yesterday', 'average per day today',
  'how many purchases', 'how many times did I buy', 'how often do I shop', 'number of purchases', 'count of purchases last month',
  'how many', 'how often', 'how many weekends', 'how many times on weekends',
  'how much did I spend', 'how much have I spent', 'spending', 'what did I spend', 'total spending', 'total', 'everything', 'all', 'anything',
  'how much did I spend on everything', 'how much did I spend on all spending', 'how much on weekends', 'how much on weekdays last month',
  'how much on saturdays and sundays', 'spend on mondays', 'how much on weekends and weekdays', 'how much on saturdays this year',
  'on weekends', 'weekends', 'show me everything', 'list transactions', 'list my purchases in september', 'show', 'display purchases last week',
  'what did I buy', 'what did I buy last week', 'what have I purchased', 'what did I order',
  'how much did I spend more than $50', 'over $50', 'under 20', '>50', '5 percent', 'how much on 50%', 'spent $12.50', 'in 2026.5',
  'how much did I spend on 3', 'how much on 2026', 'how much on 1999', '1,200 dollars',
  'hello', 'hi', 'thanks', 'please', 'what', 'how', 'asdfgh', 'zzzz', 'qwerty uiop', '???', '', '   ', 'x', 'ab', 'a', 'the', 'ok thanks',
  'HOW MUCH DID I SPEND ON COFFEE???', 'How Much Did I Spend On Coffee This Month?!', 'cOfFeE LaSt MoNtH', '  how   much   did i    spend  on coffee  ',
  'how much did i spend on coffee, in september?', 'coffee, tea and snacks', 'coffee;groceries', 'coffee/groceries', 'how much (coffee)?', '"coffee"',
  'it’s “coffee” ‘time’', 'what’s my spending', 'whats my spending this month', 'what\'s the total', 'coffee & snacks', 'Coffee & Snacks vs Dining Out',
  'coffee and snacks', 'coffee snacks', 'coffee   and    snacks', 'cafe', 'café', 'CAFÉ', 'naïve', 'zürich', 'how much did I spend on 日本語', 'spent 💸 on coffee',
  'how much did I spend on coffee\n last month', 'coffee\tthis month', 'how much did I spend on coffee this month', 'coffee last month',
  'how much did I spend on coffee 　 in september', 'a'.repeat(250), `how much did I spend on coffee ${'very '.repeat(60)}often`,
  'may', 'may I spend', 'may I spend on coffee', 'how much may I spend', 'may spending', 'in may', 'last may', 'may 5', 'may 2026', 'since may',
  'mar', 'sept', 'sep', 'dec', 'jan', 'march', 'april', 'march vs april', 'sep vs oct', 'march vs april 2025', 'march 2025 vs april',
  'march 2025 vs april 2025', 'march vs march', 'sep vs oct vs nov', 'september and october', 'between sep and oct vs november',
  'coffee in march vs april', 'coffee last month vs this month', 'last month vs this month', 'this year vs last year', 'this week vs last week',
  'last weekend vs this weekend', 'yesterday vs today', 'in 2025 vs in 2026', 'july vs august vs september', 'sep 1 vs sep 2',
  'last month vs a month ago', 'this month vs this month', 'in september vs in september', 'from aug 1 to aug 15 vs from sep 1 to sep 15',
  'coffee vs coffee', 'coffee vs', 'vs coffee', 'vs', 'versus', 'compare', 'compare coffee', 'compare march', 'compare coffee and dining out and groceries',
  'compare this month and last month', 'compare coffee and dining out last month vs this month', 'more', 'less', 'more or less', 'did I spend more',
  'did I spend more on coffee', 'did I spend more this month or last month', 'did I spend less in september or august', 'more than last month',
  'fewer purchases in september or october', 'higher in september than october',
  'how much did I spend on coffee in the last month and a half', 'how much did I spend in the next week', 'how much will I spend next month',
  'what is the most I spent', 'most', 'least', 'recent', 'latest', 'next', 'first', 'last', 'first purchase', 'my first purchase ever',
  'how much did I spend on top', 'how much at top shop', 'how much at total', 'how much at last call bar', 'last call bar', 'last call bar last month',
  'when did I last go to last call bar', 'top shop vs last call bar', 'how much at march madness pizza in march', 'march madness', 'march madness pizza',
  'at sunday brunch club', 'sunday brunch club on sundays', 'sunday', 'sundays', 'how much on sundays', 'brunch', 'how much at 7-eleven', '7-eleven',
  '7 eleven', '7eleven', 'eleven', 'how much at forever 21', 'forever 21', 'forever', '21', 'how much at café rio', 'cafe rio', 'rio', 'at may’s bakery',
  'mays bakery', 'may’s bakery in may', 'bakery', 'bakeries', 'bakerys', 'how much at trader joe’s', 'trader joes', 'joe', 'whole foods',
  'foods', 'food', 'the food group', 'shopping', 'shop', 'shops', 'stores', 'places', 'merchants', 'categories', 'category', 'vendors',
  'by category', 'by merchant', 'by category last month', 'ben & jerry’s', 'ben and jerrys', 'ben jerry', 'müller', 'muller drogerie', 'drogerie',
  'uber', 'ubers', 'uber eats', 'ubereats', 'uber and lyft', 'uber vs uber eats', 'uber or lyft', 'uber and uber eats', 'ubr', 'lft', 'ubar', 'cuber', 'tuber',
  'coffe', 'cofee', 'coffeee', 'groceries', 'grocery', 'grocery bill', 'groceries bill', 'grocery bills', 'my grocery bill this month', 'electric bill',
  'phone bill', 'bills', 'bill', 'rent', 'rent this year', 'laundry', 'gas', 'fuel', 'transit', 'bus', 'rides', 'flights', 'flight', 'hotel',
  'trips', 'movies', 'games', 'concerts', 'clothes', 'shoes', 'books', 'school', 'gym', 'pharmacy', 'medicine', 'takeout', 'take out', 'fast food',
  'eating out', 'ate out', 'eat out', 'restaurants', 'restaurant', 'dining', 'dining out', 'snack', 'snacks', 'fitness', 'health', 'health and fitness',
  'health & fitness', 'subscription', 'whey', 'whey protein', 'protein', 'protein powder', 'birthday gift', 'gift', 'gifts', 'textbook', 'textbooks',
  'receipt', 'mouse', 'batteries', 'wireless mouse and batteries', 'pos debit', 'debit', 'team lunch', 'lunch', 'birthday', 'sam',
  'whey protein vs textbook', 'xyzzy', 'xyzzy and coffee', 'coffee and xyzzy', 'xyzzy vs coffee', 'coffee vs xyzzy last month', 'coffee xyzzy',
  'how much on xyzzy', 'when did I last go to xyzzy', 'how many xyzzy', 'average xyzzy per week', 'family support xyzzy', 'money in from xyzzy',
  'savings xyzzy', 'invested xyzzy', 'spendable xyzzy', 'subscriptions xyzzy', 'budget for xyzzy', 'biggest xyzzy', 'top xyzzy', 'show xyzzy',
  'average xyzzy per purchase', 'zq0zq', 'zq99999999999999999999zq', 'how much on zq1zq', 'zq0zq zq1zq',
  // Semesters, last so the small databases' share of this list stays the same.
  'fall 2026 vs summer 2026', 'summer 2026 vs fall 2026', 'spring 2026 vs fall 2026', 'coffee in fall 2026 vs summer 2026',
  'did I spend more in fall 2026 or summer 2026', 'this semester vs last semester', 'one-time purchases this semester', 'income this semester',
  // Compare links for a semester beside a month (and none beside a range or a year), seasons with no year,
  // and words that only look like a season.
  'fall 2026 vs october', 'october 2026 vs fall 2026', 'coffee this semester vs september', 'fall 2026 vs last 30 days', 'fall 2026 vs 2026',
  'this fall vs last fall', 'coffee this fall vs this summer', 'autumn 2026 vs spring 2026', 'in the fall vs in the summer',
  'did my spending fall this month', 'autumn-2026', 'fall-2026', 'how much did I spend in autumn',
  'coffee fall 2026 vs summer 2026', 'coffee fall 2026 vs fall 2025', 'coffee in summer vs this summer', 'coffee fall semester vs october',
  'fall semester 2026 vs summer of 2026', 'did my spending fall in fall', 'spring semester vs fall semester',
];

/** Merchant, category and note words of one database, for the templates. */
function subjectsOf(database, kind) {
  const merchants = new Map();
  for (const transaction of database.transactions) merchants.set(transaction.merchant, (merchants.get(transaction.merchant) || 0) + 1);
  const topMerchants = [...merchants.entries()].sort((a, b) => b[1] - a[1]).map(([name]) => name);
  const categories = [...database.categories.values()].filter((category) => category.kind === 'spend').map((category) => category.name);
  const groups = [...new Set(categories.map((name) => database.categories.get(name).group))];

  if (kind === 'demo') {
    return [
      'Campus Burrito', 'brew lab', 'burrito', 'Pizza Palace', 'target', 'Target.com', 'amazon', 'dining out', 'food', 'coffee', 'groceries',
      'fitness', 'rent', 'whey', 'eating out', 'Health & Fitness', 'campus', 'Bills & Subscriptions', 'subscriptions', 'Family Support', 'shopping',
    ];
  }
  if (kind === 'rich') {
    return [
      'Uber', 'uber eats', 'Coffee', 'coffee', 'may’s bakery', 'top shop', 'total', 'last call bar', '7-eleven', 'café rio', 'forever 21',
      'march madness pizza', 'trader joe’s', 'whole foods', 'sunday brunch club', 'delta', 'Müller Drogerie', 'ben & jerry’s', 'dining out',
      'food', 'groceries', 'travel', 'whey', 'wireless mouse', 'shopping', 'Family Support', 'interest', 'rent',
    ];
  }
  if (kind === 'housing') {
    // A landlord by name, the category in a few spellings, the word people use for it, and the group it sits in.
    return ['Maple Apartments', 'maple', 'rent', 'housing', 'Housing', 'landlord', 'Living', 'Groceries', 'Dining Out', 'food', 'County Grocer', 'shopping'];
  }
  return [...topMerchants.slice(0, 6), ...categories.slice(0, 4), ...groups.slice(0, 2)];
}

/**
 * Every question to ask of one dataset. Returns [{ text, today }]: the default day for all of them, and the other
 * days of `todays` for the questions that depend on today ("last weekend", "a week ago", "since sep 5"...).
 */
export function questionsFor(dataset) {
  const asked = new Map();
  const add = (text, today = dataset.today) => {
    const key = `${today}|${text}`;
    if (!asked.has(key)) asked.set(key, { text, today });
  };

  const subjects = subjectsOf(dataset.database, dataset.kind);
  const phrases = dataset.size === 'small' ? SOME_PERIODS : PERIOD_PHRASES;

  // Every period with every period template.
  const templates = dataset.size === 'small' ? PERIOD_TEMPLATES.slice(0, 4) : dataset.size === 'medium' ? PERIOD_TEMPLATES.slice(0, 5) : PERIOD_TEMPLATES;
  for (const template of templates) {
    for (const phrase of phrases) add(template.replace('{P}', phrase));
  }

  // The plain questions: the long list, for the demo and the rich database.
  const plain = dataset.size === 'small' ? PLAIN_QUESTIONS.slice(0, 130) : PLAIN_QUESTIONS;
  for (const question of plain) add(question);

  // Subjects with subject templates, and pairs with comparisons.
  const subjectTemplates = dataset.size === 'small' ? SUBJECT_TEMPLATES.slice(0, 8) : SUBJECT_TEMPLATES;
  for (const subject of subjects) {
    for (const template of subjectTemplates) add(template.replace('{S}', subject));
  }
  const pairs = subjects.slice(0, dataset.size === 'small' ? 4 : 12).flatMap((first, index) => [subjects[(index + 1) % subjects.length], subjects[(index + 5) % subjects.length]].map((second) => [first, second]));
  for (const [first, second] of pairs) {
    for (const template of COMPARE_TEMPLATES) add(template.replace('{A}', first).replace('{B}', second));
  }

  // Questions that depend on today, asked on other days too.
  const relative = [
    'how much did I spend last weekend', 'spent this weekend', 'last saturday', 'this saturday', 'last monday', 'this week', 'last week',
    'a week ago', '2 weeks ago', '3 days ago', 'yesterday', 'today', 'this month', 'last month', 'this year', 'last year', 'year to date',
    'last 30 days', 'past month', 'two months ago', 'a month ago', 'a year ago', 'in september', 'in march', 'since sep 5', 'on oct 5',
    'last march', 'between december and march', 'from december to march', 'budget this month', 'budget last month', 'am I over budget',
    'biggest purchase last month', 'where did my money go last week', 'how many purchases this week', 'average spend per week this month',
    'average per month this year', 'coffee last month vs this month', 'this month vs last month', 'last weekend vs this weekend',
    'when did I last buy coffee', 'how much did I save this month', 'how much came in this year', 'subscriptions', 'how much can I spend',
    'how much did I invest this year', 'top merchants this month', 'show me food last week', 'what did I buy yesterday', 'on feb 29', 'last 12 months',
    'how much did I spend this semester', 'last semester', 'this semester vs last semester', 'coffee this semester', 'average per day this semester',
    'this fall', 'last fall', 'this spring', 'last summer', 'in the summer', 'in the fall vs last spring', 'this semester vs this month',
    'in fall', 'in summer', 'fall semester', 'coffee this semester vs last summer', 'coffee in summer vs in spring',
  ];
  for (const today of dataset.todays) {
    for (const question of relative) add(question, today);
  }
  return [...asked.values()];
}

/** Words that mean a question is about budgets, so it is asked with every set of budgets. */
export function isBudgetQuestion(text) {
  return /budget|left on|remaining|on track/i.test(text);
}
