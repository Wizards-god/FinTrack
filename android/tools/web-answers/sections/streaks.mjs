// Answers for finance/streaks.js: the day-by-day history and streaks (all spending, and inside each category),
// the streak per category, the last day the app can be sure about, and the small helpers.
// Checked by StreaksAnswersTest.kt.
//
// Every answer is worked out for several "today" days, because which days are known depends on it. The demo
// is run on many days; the made-up histories from streaks-scenarios.mjs reach what the demo doesn't (a stale
// sync, card gaps, refund-only days, split purchases, a leap year, a year boundary, ties).

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { shiftDays } from '../recurring-scenarios.mjs';
import { STREAK_SCENARIOS } from '../streaks-scenarios.mjs';

/** Every `step`th day of the demo's history, plus its last day: 2026-07-03, 2026-07-05 ... 2026-10-16. */
function demoDays(step) {
  const days = [];
  for (let day = '2026-07-03'; day < '2026-10-16'; day = shiftDays(day, step)) days.push(day);
  days.push('2026-10-16');
  return days;
}

/** The demo days (a few before the history, a few after it) the per-category histories are worked out for. */
const DEMO_DAYS_WITH_CATEGORIES = ['2026-07-01', '2026-07-03', '2026-07-19', '2026-07-21', '2026-08-15', '2026-09-30', '2026-10-01', '2026-10-16', '2026-10-20', '2026-11-15'];

/** A category the database has never heard of, to see that it still gives a history. */
const UNKNOWN_CATEGORY = 'No Such Category';

export default async function exportStreaks() {
  const streaks = await importWebModule('finance/streaks.js');
  const demo = await loadDemoDatabase();

  /** The categories a database's transactions use (parts included), in the order first seen, plus one that doesn't exist. */
  const categoriesOf = (database) => {
    const names = new Set();
    for (const transaction of database.transactions) {
      for (const part of transaction.parts) names.add(part.category);
    }
    return [...names, UNKNOWN_CATEGORY];
  };

  /** The history of one category, with the helper's answer about it. */
  const historyAnswer = (database, today, category) => {
    const history = streaks.streakHistory(database, category ? { today, category } : { today });
    return { category, history, lastStreakDay: streaks.lastStreakDayIn(history) };
  };

  /** Everything the module answers for one database on one day. */
  const answersFor = (database, today, withCategories) => {
    const all = historyAnswer(database, today, '');
    return {
      today,
      lastCompleteDay: streaks.lastCompleteDay(database, today),
      all,
      perCategory: withCategories ? categoriesOf(database).map((category) => historyAnswer(database, today, category)) : [],
      categoryStreaks: streaks.categoryStreaks(database, { today }),
    };
  };

  const records = await importWebModule('data/records.js');
  const scenarioAnswers = STREAK_SCENARIOS.map((scenario) => {
    const database = records.buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    return {
      name: scenario.name,
      input: scenario.input,
      runs: scenario.todays.map((today) => answersFor(database, today, true)),
    };
  });

  const statuses = ['spent', 'no-spend', 'bills-only', 'unknown'];

  save('streaks.json', {
    isStreakDay: statuses.map((status) => ({ status, value: streaks.isStreakDay(status) })),
    demoRuns: demoDays(2).map((today) => answersFor(demo, today, DEMO_DAYS_WITH_CATEGORIES.includes(today))),
    // The days above that are not on the two-day grid, so the per-category answers exist for them too.
    demoExtraRuns: DEMO_DAYS_WITH_CATEGORIES.filter((day) => !demoDays(2).includes(day)).map((today) => answersFor(demo, today, true)),
    scenarios: scenarioAnswers,
  });
}
