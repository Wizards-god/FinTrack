// Answers for finance/forecast.js: the 30-day forecast of spendable money and its notification, for the
// demo (on many days, with several window lengths) and for made-up histories. Checked by ForecastAnswersTest.kt.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { SCENARIOS, shiftDays } from '../recurring-scenarios.mjs';

/** The window lengths tried. 30 is the default; 0 and 1 are the smallest windows. */
const WINDOW_DAYS = [30, 0, 1, 7, 60];

/** Every 6th day of the demo's history from 2026-07-25, plus its last day. */
function demoDays() {
  const days = [];
  for (let day = '2026-07-25'; day < '2026-10-16'; day = shiftDays(day, 6)) days.push(day);
  days.push('2026-10-16');
  return days;
}

export default async function exportForecast() {
  const forecast = await importWebModule('finance/forecast.js');
  const records = await importWebModule('data/records.js');
  const demo = await loadDemoDatabase();

  /** The forecast for each window length, plus the notification (which always uses the default window). */
  const answersFor = (database, today) => ({
    today,
    forecasts: WINDOW_DAYS.map((days) => ({ days, forecast: forecast.forecastSpendable(database, { today, days }) })),
    alert: forecast.forecastAlert(database, { today }),
  });

  const scenarios = SCENARIOS.map((scenario) => {
    const database = records.buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    return {
      name: scenario.name,
      input: scenario.input,
      runs: scenario.todays.map((today) => answersFor(database, today)),
    };
  });

  save('forecast.json', {
    demoRuns: demoDays().map((today) => answersFor(demo, today)),
    scenarios,
  });
}
