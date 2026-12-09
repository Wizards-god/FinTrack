// Tests for the "housing set apart" logic (rent that is shown beside regular spending, not inside it).
// Run with: node --test housing.test.js (no browser needed).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { buildDatabase } from '../../public/js/data/records.js';
import { cleanSettings, mergeSettings } from '../../public/js/data/settings.js';
import { cardCoverage } from '../../public/js/finance/card.js';
import { findRecurring } from '../../public/js/finance/recurring.js';
import { housingPaymentDates, housingPayments } from '../../public/js/finance/rent.js';
import { housingIn, spendingIn } from '../../public/js/finance/spending.js';
import { yearInReview } from '../../public/js/finance/year.js';

const TODAY = '2026-12-08';

const meta = {
  updated: '2026-12-08T02:55:00-06:00',
  owner: 'T',
  months: ['2026-09', '2026-10', '2026-11', '2026-12'],
  accounts: [
    { id: 'chk', name: 'Checking', type: 'checking', bal: 4000, as_of: TODAY },
    { id: 'card', name: 'Card', type: 'credit', bal: -900, as_of: TODAY },
  ],
  categories: [
    { name: 'Groceries', kind: 'spend', group: 'Food' },
    { name: 'Housing', kind: 'spend', group: 'Living' },
    { name: 'Pay', kind: 'income', group: 'Income' },
    { name: 'Card payment', kind: 'card_payment', group: 'Moves' },
  ],
  card: { acct: 'card', limit: 5000, opening_owed: 0, itemized_since: '2026-09-01', snapshots: [], gaps: [] },
};

let counter = 0;
const txn = (fields) => ({ id: `t${++counter}`, kind: 'spend', cat: 'Groceries', acct: 'chk', ...fields });
const rent = (date, extra = {}) => txn({ date, amt: -1200, merchant: 'Maple Apartments', cat: 'Housing', ...extra });
const MONTHLY_RENT = ['2026-09-01', '2026-10-01', '2026-11-01', '2026-12-01'].map((date) => rent(date));

const build = (txns, options) => buildDatabase({ meta, txns, source: 'demo', fetchedAt: '2026-12-08T08:00:00Z' }, options);

test('housing set apart is a housing part; counted as regular it is plain spending', () => {
  const apart = build(MONTHLY_RENT).transactions[0];
  assert.equal(housingIn(apart), 1200);
  assert.equal(spendingIn(apart), 0);

  const regular = build(MONTHLY_RENT, { housingIsRegular: true }).transactions[0];
  assert.equal(housingIn(regular), 0);
  assert.equal(spendingIn(regular), 1200);
});

test('a housing refund and a split with a Housing part are set apart too', () => {
  const database = build([
    rent('2026-12-02', { amt: 500, kind: 'refund' }),
    txn({ date: '2026-12-03', amt: -300, merchant: 'Split Co', split: [{ kind: 'spend', cat: 'Housing', amt: 100 }, { kind: 'spend', cat: 'Groceries', amt: 200 }] }),
  ]);
  const refund = database.transactions.find((transaction) => transaction.kind === 'refund');
  const split = database.transactions.find((transaction) => transaction.merchant === 'Split Co');
  assert.equal(housingIn(refund), -500); // money back, so it lowers the housing total
  assert.equal(housingIn(split), 100);
  assert.equal(spendingIn(split), 200);
});

test('the card check counts a housing charge as itemized, not as another credit', () => {
  const charged = build([rent('2026-12-04', { amt: -150, acct: 'card' })]);
  const regular = build([rent('2026-12-04', { amt: -150, acct: 'card' })], { housingIsRegular: true });
  const apartCoverage = cardCoverage(charged);
  assert.equal(apartCoverage.itemized, 150);
  assert.equal(apartCoverage.otherCredits, 0);
  assert.deepEqual(apartCoverage, cardCoverage(regular));
});

test('the year in review counts rent as paid, whichever way housing is shown', () => {
  const paidIn = (options) => yearInReview(build(MONTHLY_RENT, options), '2026').subscriptions.paidInYear;
  assert.equal(paidIn({}), 4800);
  assert.equal(paidIn({ housingIsRegular: true }), 4800);
});

test('a switch missing from the newer settings copy keeps the older value', () => {
  const older = cleanSettings({ housingIsRegular: true });
  assert.equal(mergeSettings(older, cleanSettings({ budgets: { total: 100, categories: {} } })).housingIsRegular, true);
  assert.equal(mergeSettings(older, cleanSettings({ housingIsRegular: false })).housingIsRegular, false);
  assert.equal(mergeSettings(cleanSettings({}), cleanSettings({})).housingIsRegular, undefined);
});

test('monthly rent is expected on its due day, and not at all when housing counts as regular', () => {
  const apart = build(MONTHLY_RENT);
  const [payment] = housingPayments(apart, { today: TODAY });
  assert.equal(payment.nextDate, '2027-01-01');
  assert.equal(payment.amount, 1200);
  assert.deepEqual(housingPaymentDates(payment, TODAY, '2027-01-31'), ['2027-01-01']);
  assert.deepEqual(housingPayments(build(MONTHLY_RENT, { housingIsRegular: true }), { today: TODAY }), []);
});

test('a first rent payment is still expected next to an unrelated recurring Housing charge', () => {
  const laundry = [];
  for (let weeksAgo = 0; weeksAgo < 10; weeksAgo++) {
    const date = new Date(Date.UTC(2026, 11, 7 - weeksAgo * 7)).toISOString().slice(0, 10);
    laundry.push(txn({ date, amt: -6, merchant: 'Laundry Card', cat: 'Housing' }));
  }
  const database = build([...laundry, rent('2026-12-01')]);
  assert.equal(findRecurring(database, { today: TODAY }).filter((item) => item.category === 'Housing').length, 1); // only the laundry card
  const payments = housingPayments(database, { today: TODAY });
  assert.deepEqual(payments.map((payment) => [payment.merchant, payment.isGuess]).sort(), [['Laundry Card', false], ['Maple Apartments', true]]);
});

test('a lone rent payment is guessed to repeat monthly', () => {
  const [payment] = housingPayments(build([rent('2026-12-01')]), { today: TODAY });
  assert.equal(payment.isGuess, true);
  assert.equal(payment.nextDate, '2027-01-01');
});

test('a weekly payment six days late lands once, tomorrow', () => {
  const late = { cadence: 'weekly', nextDate: '2026-12-02', dueDay: 2, amount: 6 };
  assert.deepEqual(housingPaymentDates(late, TODAY, '2026-12-20'), ['2026-12-09', '2026-12-16']);
});
