// Answers for the database itself and the core sums: totals, spending, spendable and the card.
// Checked by CoreAnswersTest.kt.

import { importWebModule, loadDemoDatabase, pairs, readDemoJson, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, moneyIn, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

/**
 * A small made-up history with one-time purchases in every shape: a purchase, a refund of one, a split that holds a
 * one-time part, a cancelled one, and regular spending beside them. The days are in the clock's last 30 days, so the
 * burn rate (money that left your accounts) sees them.
 */
function oneTimeTransactions() {
  return [
    purchase('ot-1', '2026-11-03', 'Corner Shop', 20, 'Groceries'),
    oneTimePurchase('ot-2', '2026-11-05', 'SkyLine Airlines', 389, 'Travel', { time: '21:40' }),
    otherTransaction('ot-3', '2026-11-07', 'SkyLine Airlines', 89, 'one_off', 'One-time', { was: 'Travel', pair: 'ot-2' }),
    otherTransaction('ot-4', '2026-11-08', 'Split Airlines', -150, 'spend', 'Travel', {
      split: [{ kind: 'one_off', cat: 'One-time', amt: 100 }, { kind: 'spend', cat: 'Travel', amt: 50 }],
    }),
    oneTimePurchase('ot-5', '2026-11-09', 'Hotel Harbor', 220, 'Travel', { status: 'reversed' }),
    oneTimePurchase('ot-6', '2026-11-10', 'No Was Store', 60, '', { was: undefined }),
    refund('ot-7', '2026-11-11', 'Corner Shop', 5, 'Groceries'),
  ];
}

/**
 * Small histories for "how long it lasts" (the burn rate), which leaves one-time purchases out. The website's clock is
 * frozen on 2026-11-24, so the window is 2026-10-26 to 2026-11-24. Each history is one way the one-time money can sit.
 * A card payment pays the card's oldest unpaid charges first, regular and one-time alike, and is reduced by the
 * one-time money among them.
 */
function burnRateHistories() {
  const onCard = { acct: 'demo-card' };
  const onSecondCard = { acct: 'made-card-2' };
  const cardPayment = (id, date, dollars, card = 'demo-card', extra = {}) => otherTransaction(id, date, 'Card Payment', -dollars, 'card_payment', 'Card Payment', { cp: card, ...extra });
  const unnamedCardPayment = (id, date, dollars) => otherTransaction(id, date, 'Card Payment', -dollars, 'card_payment', 'Card Payment');
  // A payment as the card sees it: money into the card.
  const paymentOnCard = (id, date, dollars, extra = {}) => otherTransaction(id, date, 'Payment Thank You', dollars, 'card_payment', 'Card Payment', { ...onCard, ...extra });
  return [
    // A one-time purchase from the bank, and three on the card: the first payment pays last month's laptop and part of
    // the hotel, the second the rest of the hotel (500 taken off in all). The 120 charged after the last payment is
    // still owed, so it takes nothing off.
    {
      name: 'bank one-time, card one-time paid, card one-time from last month, card one-time not yet paid',
      txns: [
        purchase('br-1', '2026-11-20', 'Corner Shop', 50, 'Groceries'),
        oneTimePurchase('br-2', '2026-11-10', 'SkyLine Airlines', 1598, 'Travel'),
        oneTimePurchase('br-3', '2026-11-05', 'Hotel Harbor', 200, 'Travel', onCard),
        oneTimePurchase('br-4', '2026-10-20', 'Laptop Store', 300, 'Shopping', onCard),
        oneTimePurchase('br-5', '2026-11-23', 'Gadget Shop', 120, 'Shopping', onCard),
        cardPayment('br-6', '2026-11-12', 350),
        cardPayment('br-7', '2026-11-22', 300),
      ],
    },
    // More one-time card money than card payments: the reduction stops at the payments, so nothing goes below zero.
    {
      name: 'card one-time bigger than the card payments',
      txns: [
        purchase('bb-1', '2026-11-02', 'Corner Shop', 40, 'Groceries'),
        oneTimePurchase('bb-2', '2026-11-03', 'Hotel Harbor', 900, 'Travel', onCard),
        cardPayment('bb-3', '2026-11-15', 250),
      ],
    },
    // An old one-time card charge nothing has paid yet is still the oldest charge, so the payment pays it, however old.
    {
      name: 'card one-time from two months before, paid in the window',
      txns: [
        oneTimePurchase('bo-1', '2026-09-20', 'Laptop Store', 700, 'Shopping', onCard),
        cardPayment('bo-2', '2026-10-28', 400),
        purchase('bo-3', '2026-11-01', 'Corner Shop', 25, 'Groceries'),
      ],
    },
    // One-time card charges with no card payment at all, and a one-time purchase a day before the window (not in it).
    {
      name: 'card one-time with no card payment',
      txns: [
        oneTimePurchase('bn-1', '2026-11-08', 'Hotel Harbor', 300, 'Travel', onCard),
        oneTimePurchase('bn-2', '2026-10-25', 'SkyLine Airlines', 500, 'Travel'),
        purchase('bn-3', '2026-11-09', 'Corner Shop', 35, 'Groceries'),
      ],
    },
    // Nothing one-time: the pace is what it always was.
    {
      name: 'no one-time',
      txns: [
        purchase('bz-1', '2026-11-09', 'Corner Shop', 35, 'Groceries'),
        cardPayment('bz-2', '2026-11-14', 80),
      ],
    },
    // The one-time charge came after the payment and isn't paid yet, so nothing is taken off.
    {
      name: 'card one-time charged after the payment',
      txns: [
        cardPayment('ba-1', '2026-11-10', 300),
        oneTimePurchase('ba-2', '2026-11-15', 'Hotel Harbor', 400, 'Travel', onCard),
      ],
    },
    // A payment before the window already paid the one-time charge, so the payment in the window isn't reduced again.
    {
      name: 'card one-time paid before the window',
      txns: [
        oneTimePurchase('bp-1', '2026-10-01', 'Laptop Store', 300, 'Shopping', onCard),
        cardPayment('bp-2', '2026-10-15', 300),
        cardPayment('bp-3', '2026-11-10', 250),
      ],
    },
    // A refund of part of a one-time charge: only what is left of it can be paid off.
    {
      name: 'card one-time partly refunded',
      txns: [
        oneTimePurchase('bf-1', '2026-10-30', 'Hotel Harbor', 300, 'Travel', onCard),
        otherTransaction('bf-2', '2026-11-02', 'Hotel Harbor', 100, 'one_off', 'One-time', { ...onCard, was: 'Travel' }),
        cardPayment('bf-3', '2026-11-10', 250),
      ],
    },
    // Two cards: a payment to one card doesn't pay the other card's one-time charge, and a payment that doesn't say
    // which card it paid goes to the first card (there are no card details here), which owes nothing yet. A charge
    // and a payment on the same day: the payment can include it.
    {
      name: 'two cards, a payment that names no card, and a same-day charge',
      accounts: true,
      txns: [
        oneTimePurchase('bt-1', '2026-11-01', 'SkyLine Airlines', 200, 'Travel', onSecondCard),
        cardPayment('bt-2', '2026-11-03', 300),
        cardPayment('bt-3', '2026-11-05', 150, 'made-card-2'),
        oneTimePurchase('bt-4', '2026-11-12', 'Gadget Shop', 90, 'Shopping', onSecondCard),
        unnamedCardPayment('bt-5', '2026-11-14', 100),
        // Listed payment first, so only the same-day rule puts the charge before it.
        cardPayment('bt-7', '2026-11-18', 200),
        oneTimePurchase('bt-6', '2026-11-18', 'Hotel Harbor', 60, 'Travel', onCard),
      ],
    },
    // A refund timed after its charge on the same day still cancels it, so the next payment finds nothing owed;
    // and a refund with nothing owed before it can't cancel a later charge.
    {
      name: 'card one-time refunded the same day, and a refund with no charge before it',
      txns: [
        otherTransaction('bs-1', '2026-09-25', 'Laptop Store', 150, 'one_off', 'One-time', { ...onCard, was: 'Shopping' }),
        oneTimePurchase('bs-2', '2026-11-01', 'Gadget Shop', 120, 'Shopping', onCard),
        cardPayment('bs-3', '2026-11-04', 120),
        oneTimePurchase('bs-4', '2026-11-06', 'Hotel Harbor', 100, 'Travel', { ...onCard, time: '10:00' }),
        otherTransaction('bs-5', '2026-11-06', 'Hotel Harbor', 100, 'one_off', 'One-time', { ...onCard, was: 'Travel', time: '15:00' }),
        cardPayment('bs-6', '2026-11-10', 100),
      ],
    },
    // Paying last month's statement weeks later: the 300 paid on the 15th is October's groceries, not the flight, so
    // only the 500 of the next payment that reaches the flight is taken off.
    {
      name: 'a statement paid weeks later, with a one-time charge after it',
      txns: [
        purchase('bl-1', '2026-10-10', 'Corner Shop', 300, 'Groceries', onCard),
        oneTimePurchase('bl-2', '2026-11-01', 'SkyLine Airlines', 800, 'Travel', onCard),
        purchase('bl-3', '2026-11-05', 'Corner Shop', 100, 'Groceries', onCard),
        cardPayment('bl-4', '2026-11-15', 300),
        cardPayment('bl-5', '2026-11-22', 500),
      ],
    },
    // What was owed before the first itemized charge comes first: the first payment pays it, the second the laptop
    // and then charges the screenshots haven't shown. A payment from before the screenshots began was already taken
    // off what was owed then, so it pays nothing.
    {
      name: 'the card owed money before its first itemized charge',
      card: { acct: 'demo-card', limit: 2000, itemized_since: '2026-10-01', opening_owed: 400, snapshots: [] },
      txns: [
        cardPayment('bc-0', '2026-09-15', 400),
        oneTimePurchase('bc-1', '2026-10-05', 'Laptop Store', 250, 'Shopping', onCard),
        cardPayment('bc-2', '2026-10-30', 400),
        cardPayment('bc-3', '2026-11-20', 300),
      ],
    },
    // A payment the card shows but the bank doesn't still paid the laptop, so the bank's payment later pays the hotel
    // (not the laptop). A payment both sides show is counted once, from the bank's side. A cancelled charge is no
    // charge at all.
    {
      name: 'a payment only the card shows, one both sides show, and a cancelled charge',
      txns: [
        oneTimePurchase('bh-1', '2026-10-20', 'Laptop Store', 300, 'Shopping', onCard),
        oneTimePurchase('bh-2', '2026-10-25', 'Hotel Harbor', 500, 'Travel', { ...onCard, status: 'reversed' }),
        paymentOnCard('bh-3', '2026-10-28', 300),
        oneTimePurchase('bh-4', '2026-11-02', 'Hotel Harbor', 120, 'Travel', onCard),
        cardPayment('bh-5', '2026-11-10', 150, 'demo-card', { pair: 'bh-6' }),
        paymentOnCard('bh-6', '2026-11-10', 150, { pair: 'bh-5' }),
      ],
    },
    // A reward on the card pays its oldest charge as a payment would, a void line is no charge, and a cancelled payment
    // neither left the bank nor paid the card, so the one later payment pays the flight.
    {
      name: 'a reward on the card, a void line, and a cancelled payment',
      txns: [
        purchase('bw-1', '2026-10-28', 'Corner Shop', 100, 'Groceries', onCard),
        moneyIn('bw-2', '2026-10-29', 'Card Rewards', 100, 'Bonuses & Rewards', 'income', onCard),
        otherTransaction('bw-3', '2026-10-30', 'Corner Shop', -50, 'void', 'Void', onCard),
        oneTimePurchase('bw-4', '2026-11-01', 'SkyLine Airlines', 300, 'Travel', onCard),
        cardPayment('bw-5', '2026-11-05', 300, 'demo-card', { status: 'reversed' }),
        cardPayment('bw-6', '2026-11-20', 300),
      ],
    },
  ];
}

export default async function exportCore() {
  const database = await loadDemoDatabase();
  const totals = await importWebModule('finance/totals.js');
  const spending = await importWebModule('finance/spending.js');
  const spendable = await importWebModule('finance/spendable.js');
  const card = await importWebModule('finance/card.js');

  const today = spending.referenceDate(database);

  const summarize = (transactions) => {
    const sums = totals.summarizeTransactions(database, transactions);
    return {
      ...sums,
      spentByCategory: pairs(sums.spentByCategory),
      spentByGroup: pairs(sums.spentByGroup),
      moneyInByCategory: pairs(sums.moneyInByCategory),
    };
  };

  const money = spendable.spendableMoney(database);

  // The one-time made-up database: every sum that has to treat one-time purchases its own way.
  // Its meta has no One-time category (like the nightly sync's before it learns about them): the website adds it.
  const categoriesWithoutOneTime = readDemoJson('meta.json').categories.filter((category) => category.kind !== 'one_off');
  const oneTimeMade = await madeUpDatabase('one-time', oneTimeTransactions(), { categories: categoriesWithoutOneTime });
  const oneTimeDatabase = oneTimeMade.database;

  const burnRates = [];
  const secondCard = { id: 'made-card-2', name: 'Second Card', inst: 'Second Card Co', type: 'credit', limit: 1000, bal: -90, avail: 910, as_of: '2026-11-24T08:30' };
  const withSecondCard = [...readDemoJson('meta.json').accounts, secondCard];
  for (const history of burnRateHistories()) {
    const made = await madeUpDatabase(history.name, history.txns, { ...(history.accounts ? { accounts: withSecondCard } : {}), ...(history.card ? { card: history.card } : {}) });
    burnRates.push({ input: madeUpInput(made), burnRate: spendable.recentBurnRate(made.database, 30) });
  }

  save('core.json', {
    burnRates,
    today,
    transactionIdsNewestFirst: database.transactions.map((transaction) => transaction.id),
    months: database.months,
    transactions: database.transactions.map((transaction) => ({
      id: transaction.id,
      isExcluded: transaction.isExcluded,
      group: transaction.group,
      parts: transaction.parts,
      searchText: transaction.searchText,
      spendingIn: spending.spendingIn(transaction),
      oneTimeIn: spending.oneTimeIn(transaction),
      hasOneTimePart: spending.hasOneTimePart(transaction),
      kind: transaction.kind,
      wasCategory: transaction.wasCategory,
    })),
    categories: [...database.categories.values()],
    totalsAllTime: summarize(database.transactions),
    totalsByMonth: database.months.map((month) => ({
      month,
      totals: summarize(database.transactions.filter((transaction) => transaction.month === month)),
      runningSpendingByDay: totals.runningSpendingByDay(database, month),
      pace: totals.paceAgainstLastMonth(database, month),
    })),
    monthlyTotals: totals.monthlyTotals(database).map((row) => ({ ...row, spentByGroup: pairs(row.spentByGroup) })),
    // The note under a Net figure, without and with one-time purchases.
    netNotes: { withoutOneTime: totals.netNote(0), withOneTime: totals.netNote(12.5) },
    spendable: { cash: money.cash, owed: money.owed, spendable: money.spendable },
    burnRate: spendable.recentBurnRate(database, 30),
    cardCoverage: card.cardCoverage(database),
    spendingByMerchant: spending.spendingByMerchant(database, database.transactions),
    purchaseIdsOldestFirst: spending.purchasesUpTo(database, today).map((purchase) => purchase.transaction.id),
    purchaseIdsWithOneTimeOldestFirst: spending.purchasesUpTo(database, today, { includeOneTime: true }).map((purchase) => purchase.transaction.id),
    firstTransactionDate: spending.firstTransactionDate(database),
    oneTime: {
      input: madeUpInput(oneTimeMade),
      categories: [...oneTimeDatabase.categories.values()],
      totals: summarize(oneTimeDatabase.transactions),
      transactions: oneTimeDatabase.transactions.map((transaction) => ({
        id: transaction.id,
        kind: transaction.kind,
        wasCategory: transaction.wasCategory,
        isExcluded: transaction.isExcluded,
        group: transaction.group,
        searchText: transaction.searchText,
        spendingIn: spending.spendingIn(transaction),
        oneTimeIn: spending.oneTimeIn(transaction),
        hasOneTimePart: spending.hasOneTimePart(transaction),
      })),
      purchaseIdsRegular: spending.purchasesUpTo(oneTimeDatabase, '2026-12-31').map((purchase) => purchase.transaction.id),
      purchaseIdsWithOneTime: spending.purchasesUpTo(oneTimeDatabase, '2026-12-31', { includeOneTime: true }).map((purchase) => purchase.transaction.id),
      burnRate: spendable.recentBurnRate(oneTimeDatabase, 30),
    },
  });
}
