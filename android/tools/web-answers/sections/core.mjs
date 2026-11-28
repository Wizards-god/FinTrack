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

  save('core.json', {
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
