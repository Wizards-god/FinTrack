// Answers for finance/budgets.js: budget progress, typical months, suggested budgets, alerts and typed-in amounts.
// Checked by BudgetsAnswersTest.kt.
//
// Everything is run on the demo (with the demo's own budgets from public/demo/app-settings.json) and on small
// made-up databases, with several sets of budgets (including limits that must be ignored and ties),
// for several "today"s and for the months around each one.

import { importWebModule, readDemoJson, save } from '../lib.mjs';
import { budgetSets, loadDatasets, monthsToCheck, pairsOf } from '../finance-scenarios.mjs';

/** What people might type into the edit sheet for a budget: good, blank, and bad. */
const TYPED_AMOUNTS = [
  '150', '$1,200', '49.99', '', ' ', '0', '0.00', '000', '$0', '12.345', '-5', '+5', '1e3', '.5', '5.', '5.5', '5.55', '5,5',
  'abc', '12abc', '1 200', '$ 1,2 00.5', '\u00a0150', '150\u00a0', '\t75\n', '12\u0085', '\ufeff30', '\u200b30', '１５０',
  '1,000,000.99', '99999999999999999999', '$$5', '5$', '0.5', '0.01', '0.001', '  $  ', ',', null,
];

export default async function exportBudgets() {
  const budgets = await importWebModule('finance/budgets.js');
  const datasets = await loadDatasets();
  const sets = budgetSets();

  const answers = [];
  for (const { name, input, database, today, todays } of datasets) {
    const progress = [];
    const alerts = [];
    for (const [index, progressDay] of todays.entries()) {
      for (const set of sets) {
        for (const month of await monthsToCheck(database, progressDay, index === 0)) {
          progress.push({
            today: progressDay,
            budgetSet: set.name,
            month,
            result: budgets.budgetProgress(database, set.budgets, month, { today: progressDay }),
          });
        }
        alerts.push({ today: progressDay, budgetSet: set.name, result: budgets.budgetAlerts(database, set.budgets, { today: progressDay }) });
      }
    }

    // Without a `today` the website uses referenceDate(database).
    const defaultTodayProgress = sets.map((set) => ({
      budgetSet: set.name,
      month: today.slice(0, 7),
      result: budgets.budgetProgress(database, set.budgets, today.slice(0, 7)),
      alerts: budgets.budgetAlerts(database, set.budgets),
    }));

    const typicalMonths = todays.map((typicalDay) => {
      const typical = budgets.typicalMonthlySpending(database, { today: typicalDay });
      return {
        today: typicalDay,
        typical: { ...typical, byCategory: pairsOf(typical.byCategory) },
        suggested: budgets.suggestedBudgets(database, { today: typicalDay }),
      };
    });
    const defaultTypical = budgets.typicalMonthlySpending(database);

    answers.push({
      name,
      input,
      today,
      progress,
      alerts,
      defaultTodayProgress,
      typicalMonths,
      defaultTypical: { ...defaultTypical, byCategory: pairsOf(defaultTypical.byCategory) },
      defaultSuggested: budgets.suggestedBudgets(database),
    });
  }

  save('budgets.json', {
    demoBudgets: readDemoJson('app-settings.json').budgets,
    budgetSets: sets,
    summaries: [0, 1, 2, 3, 5, 12].map((count) => ({ count, text: budgets.budgetAlertsSummary(count) })),
    typedAmounts: TYPED_AMOUNTS.map((typed) => ({ typed, result: budgets.parseBudgetAmount(typed) })),
    datasets: answers,
  });
}
