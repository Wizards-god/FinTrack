// Answers for the database itself and the core sums: totals, spending, spendable and the card.
// Checked by CoreAnswersTest.kt.

import { importWebModule, loadDemoDatabase, pairs, save } from '../lib.mjs';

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
    })),
    totalsAllTime: summarize(database.transactions),
    totalsByMonth: database.months.map((month) => ({
      month,
      totals: summarize(database.transactions.filter((transaction) => transaction.month === month)),
      runningSpendingByDay: totals.runningSpendingByDay(database, month),
      pace: totals.paceAgainstLastMonth(database, month),
    })),
    monthlyTotals: totals.monthlyTotals(database).map((row) => ({ ...row, spentByGroup: pairs(row.spentByGroup) })),
    spendable: { cash: money.cash, owed: money.owed, spendable: money.spendable },
    burnRate: spendable.recentBurnRate(database, 30),
    cardCoverage: card.cardCoverage(database),
    spendingByMerchant: spending.spendingByMerchant(database, database.transactions),
    purchaseIdsOldestFirst: spending.purchasesUpTo(database, today).map((purchase) => purchase.transaction.id),
    firstTransactionDate: spending.firstTransactionDate(database),
  });
}
