// Small made-up histories with housing (rent) in them, for the sections that check how Housing is set apart from
// regular spending, and counted again when the "count housing as regular spending" setting is on.
//
// This file is not a section: only the files inside ./sections are run by export-web-answers.mjs.
//
// Every history is built twice, once with housing set apart (the default) and once counted as regular spending, so
// each answer can be compared both ways. The clock is frozen on 2026-11-24 (see lib.mjs), the day all of them end on.

import { FROZEN_TODAY } from './lib.mjs';
import { madeUpDatabase, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from './made-up-databases.mjs';

const onCard = { acct: 'demo-card' };
const cardPayment = (id, date, dollars) => otherTransaction(id, date, 'Card Payment', -dollars, 'card_payment', 'Card Payment', { cp: 'demo-card' });

/** Everyday purchases at the grocer and a noodle shop over the last month, so the pace and the typical day have something to go on. */
function everydayPurchases(prefix) {
  const days = ['2026-10-27', '2026-10-30', '2026-11-02', '2026-11-04', '2026-11-07', '2026-11-09', '2026-11-12', '2026-11-14', '2026-11-17', '2026-11-19', '2026-11-21', '2026-11-23'];
  return days.map((date, index) => (index % 3 === 2
    ? purchase(`${prefix}-n${index}`, date, 'Main Street Noodles', 11.5 + index, 'Dining Out')
    : purchase(`${prefix}-g${index}`, date, 'County Grocer', 24 + index * 2.5, 'Groceries')));
}

/** Older months, so there is a history to compare this month with. */
function olderPurchases(prefix) {
  return ['2026-08-10', '2026-08-24', '2026-09-05', '2026-09-19', '2026-10-04', '2026-10-15'].map((date, index) => purchase(`${prefix}-o${index}`, date, 'County Grocer', 40 + index * 3, 'Groceries'));
}

const rentOnThe = (prefix, merchant, amount, dates) => dates.map((date, index) => purchase(`${prefix}-rent${index}`, date, merchant, amount, 'Housing'));

/** The histories: { name, txns, card? }. */
function histories() {
  return [
    // Rent on the 1st of each month, a returned deposit (a housing refund), a split with a Housing part, a one-time
    // purchase next to it, and pay on the 3rd.
    {
      name: 'rent on the 1st, a returned deposit, a split and a one-time purchase',
      txns: [
        ...rentOnThe('a', 'Maple Apartments', 1200, ['2026-08-01', '2026-09-01', '2026-10-01', '2026-11-01']),
        ...everydayPurchases('a'),
        ...olderPurchases('a'),
        refund('a-deposit', '2026-11-10', 'Maple Apartments', 300, 'Housing'),
        otherTransaction('a-split', '2026-11-12', 'Mover Co', -250, 'spend', 'Shopping', {
          split: [{ kind: 'spend', cat: 'Housing', amt: 100 }, { kind: 'spend', cat: 'Shopping', amt: 150 }],
        }),
        oneTimePurchase('a-trip', '2026-11-09', 'SkyLine Airlines', 389, 'Travel'),
        moneyIn('a-pay1', '2026-10-03', 'Employer', 1500, 'Paybacks'),
        moneyIn('a-pay2', '2026-11-03', 'Employer', 1500, 'Paybacks'),
      ],
    },
    // Rent charged to the card: a payment pays the card's oldest charges first, so it pays the October rent before
    // the November one; a returned part of the rent takes back the newest unpaid housing charge.
    {
      name: 'rent paid by card, oldest charges paid first',
      card: { acct: 'demo-card', limit: 3000, itemized_since: '2026-10-01', opening_owed: 0, snapshots: [], gaps: [] },
      txns: [
        ...rentOnThe('b', 'Maple Apartments', 1200, ['2026-08-01', '2026-09-01']),
        purchase('b-rent-oct', '2026-10-01', 'Maple Apartments', 1200, 'Housing', onCard),
        purchase('b-rent-nov', '2026-11-01', 'Maple Apartments', 1200, 'Housing', onCard),
        purchase('b-card-oct', '2026-10-04', 'County Grocer', 50, 'Groceries', onCard),
        purchase('b-card-1', '2026-11-02', 'County Grocer', 60, 'Groceries', onCard),
        purchase('b-card-2', '2026-11-05', 'Main Street Noodles', 45, 'Dining Out', onCard),
        refund('b-refund', '2026-11-08', 'Maple Apartments', 100, 'Housing', onCard),
        cardPayment('b-pay-1', '2026-10-15', 700),
        cardPayment('b-pay-2', '2026-11-10', 900),
        cardPayment('b-pay-3', '2026-11-20', 400),
        ...everydayPurchases('b'),
      ],
    },
    // One housing payment and nothing before it: findRecurring has no pattern, so the rent is guessed from it.
    {
      name: 'a first rent payment, nothing recurring yet',
      txns: [
        purchase('c-rent', '2026-11-03', 'Rental Co', 1450, 'Housing'),
        ...everydayPurchases('c'),
        ...olderPurchases('c'),
      ],
    },
    // Weekly laundry money is recurring Housing, and the first rent next to it is guessed on top.
    {
      name: 'weekly laundry card and a first rent',
      txns: [
        ...['2026-10-10', '2026-10-17', '2026-10-24', '2026-10-31', '2026-11-07', '2026-11-14', '2026-11-21'].map((date, index) => purchase(`d-laundry${index}`, date, 'Laundry Card', 6, 'Housing')),
        purchase('d-rent', '2026-11-03', 'Rental Co', 1450, 'Housing'),
        ...everydayPurchases('d'),
      ],
    },
    // Rent due on the 20th hasn't come this month, but not late enough to be given up on: it is expected tomorrow.
    {
      name: 'rent a few days late',
      txns: [
        ...rentOnThe('e', 'Maple Apartments', 1200, ['2026-08-20', '2026-09-20', '2026-10-20']),
        ...everydayPurchases('e'),
        ...olderPurchases('e'),
      ],
    },
    // Rent that stopped months ago is not expected, and not guessed back either.
    {
      name: 'rent that stopped',
      txns: [
        ...rentOnThe('f', 'Old Landlord', 1000, ['2026-05-01', '2026-06-01', '2026-07-01', '2026-08-01']),
        ...everydayPurchases('f'),
      ],
    },
    // Rent on the 31st lands on the last day of a short month, and the same-day charge twice is still a duplicate.
    {
      name: 'rent on the 31st, charged twice by mistake',
      txns: [
        ...rentOnThe('g', 'Maple Apartments', 900, ['2026-07-31', '2026-08-31', '2026-09-30', '2026-10-31']),
        purchase('g-twice', '2026-10-31', 'Maple Apartments', 900, 'Housing'),
        ...everydayPurchases('g'),
      ],
    },
  ];
}

/**
 * Every history, built with housing set apart and with housing counted as regular spending:
 * [{ name, made }], where `made` is what madeUpDatabase gave (name "<history>, set apart" or "<history>, regular").
 */
export async function housingDatabases() {
  const built = [];
  for (const history of histories()) {
    for (const housingIsRegular of [false, true]) {
      const name = `${history.name}, ${housingIsRegular ? 'counted as regular' : 'set apart'}`;
      const made = await madeUpDatabase(name, history.txns, { today: FROZEN_TODAY, housingIsRegular, ...(history.card ? { card: history.card } : {}) });
      built.push({ name, history: history.name, housingIsRegular, made });
    }
  }
  return built;
}
