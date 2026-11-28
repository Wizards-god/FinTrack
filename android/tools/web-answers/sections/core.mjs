// Answers for the database itself and the core sums: totals, spending, spendable and the card.
// Checked by CoreAnswersTest.kt.

import { importWebModule, loadDemoDatabase, pairs, readDemoJson, save } from '../lib.mjs';
import { madeUpDatabase, madeUpInput, oneTimePurchase, otherTransaction, purchase, refund } from '../made-up-databases.mjs';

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
 * frozen on 2026-11-24, so the window is 2026-10-26 to 2026-11-24, and one-time card charges are looked at from
 * 2026-09-21 (35 days before the window). Each history is one way the one-time money can sit.
 * A card payment reduced by one-time money only uses up one-time charges made before it (or that day) on the card it
 * paid, and not already used up by an earlier payment.
 */
function burnRateHistories() {
  const onCard = { acct: 'demo-card' };
  const onSecondCard = { acct: 'made-card-2' };
  const cardPayment = (id, date, dollars, card = 'demo-card') => otherTransaction(id, date, 'Card Payment', -dollars, 'card_payment', 'Card Payment', { cp: card });
  const unnamedCardPayment = (id, date, dollars) => otherTransaction(id, date, 'Card Payment', -dollars, 'card_payment', 'Card Payment');
  return [
    // A one-time purchase from the bank, one on the card paid in the window, one on the card paid in the window but
    // charged before it, and one not yet paid: the payments are reduced by the 500 they paid off (300 and 200), and
    // the 120 charged after the last payment is still owed, so it takes nothing off.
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
    // A one-time card charge from before the 35 days is too old to have been paid in the window.
    {
      name: 'card one-time too old to count',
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
    // The payment paid regular charges; the one-time charge came after it and isn't paid yet, so nothing is taken off.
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
    // Two cards: a payment to one card doesn't pay the other card's one-time charge, and a payment that doesn't
    // say which card it paid can pay either. A charge and a payment on the same day: the payment can include it.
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
    // A refund timed after its charge on the same day still cancels it, so the next payment paid regular charges;
    // and a refund of a charge from before the 35 days finds nothing owed, so it can't cancel a later charge.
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
    const made = await madeUpDatabase(history.name, history.txns, history.accounts ? { accounts: withSecondCard } : {});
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
