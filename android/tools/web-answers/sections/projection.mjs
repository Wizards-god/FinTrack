// Answers for finance/projection.js: the month-end forecast and its likely range.
// Checked by ProjectionAnswersTest.kt.
//
// projectMonthEnd is run on the demo and on small made-up databases (an empty one, one transaction,
// under 14 days of history, a month of net refunds, the last day of a month, a leap year…), for several
// "today"s, and for the months around each one (only the month containing "today" gets a forecast).

import { importWebModule, save } from '../lib.mjs';
import { loadDatasets, monthsToCheck } from '../finance-scenarios.mjs';

export default async function exportProjection() {
  const projection = await importWebModule('finance/projection.js');
  const datasets = await loadDatasets();

  const answers = [];
  for (const { name, input, database, today, todays } of datasets) {
    const forecasts = [];
    for (const [index, forecastDay] of todays.entries()) {
      for (const month of await monthsToCheck(database, forecastDay, index === 0)) {
        forecasts.push({ today: forecastDay, month, result: projection.projectMonthEnd(database, month, { today: forecastDay }) });
      }
    }

    // Without a `today` the website uses referenceDate(database); the Kotlin function is given it explicitly.
    const defaultTodayForecasts = [...database.months, today.slice(0, 7)].map((month) => ({
      month,
      result: projection.projectMonthEnd(database, month),
    }));

    answers.push({ name, input, today, forecasts, defaultTodayForecasts });
  }

  save('projection.json', { datasets: answers });
}
