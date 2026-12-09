// Answers for the Flow page's two sums: the money-flow diagram (finance/flow.js) and the moves between
// your own accounts (finance/moves.js), for every month of the demo and for all time.
// Checked by FlowAndMovesAnswersTest.kt.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';

export default async function exportFlowAndMoves() {
  const database = await loadDemoDatabase();
  const flow = await importWebModule('finance/flow.js');
  const moves = await importWebModule('finance/moves.js');

  // Each period: its name ('all' or a month) and its transactions.
  const periods = [['all', database.transactions]];
  for (const month of database.months) {
    periods.push([month, database.transactions.filter((transaction) => transaction.month === month)]);
  }

  save('flow-and-moves.json', {
    periods: periods.map(([period, transactions]) => {
      const diagram = flow.moneyFlow(database, transactions);
      return {
        period,
        // The website's node colors are CSS; the test only checks which nodes there are, in what order, and their sizes.
        flow: {
          total: diagram.total,
          spent: diagram.spent,
          oneTime: diagram.oneTime,
          housing: diagram.housing,
          sources: diagram.sources.map((node) => ({ label: node.label, value: node.value, muted: Boolean(node.muted) })),
          uses: diagram.uses.map((node) => ({ label: node.label, value: node.value, muted: Boolean(node.muted), kept: Boolean(node.kept), hatched: Boolean(node.hatched) })),
        },
        moves: moves.movesBetweenAccounts(database, transactions),
      };
    }),
  });
}
