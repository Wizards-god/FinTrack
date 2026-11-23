// Answers for finance/recurring.js: the recurring charges found in the demo and in made-up histories, the
// upcoming ones, the trial charges and the "lapsed as of" rule. Checked by RecurringAnswersTest.kt.
//
// Every answer is worked out for several "today" days, because what is new, overdue or lapsed depends on it.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { SCENARIOS, shiftDays } from '../recurring-scenarios.mjs';

/** How many days ahead upcomingCharges is asked about. */
const UPCOMING_DAYS = [0, 1, 7, 14, 30, 60];

/** knownDay for isLapsedAsOf, as days before or after the run's today. */
const KNOWN_DAY_OFFSETS = [-30, -10, -3, 0, 5, 20];

/** Every 3rd day of the demo's history, plus its last day: 2026-07-15, 2026-07-18 ... 2026-10-16. */
function demoDays() {
  const days = [];
  for (let day = '2026-07-15'; day < '2026-10-16'; day = shiftDays(day, 3)) days.push(day);
  days.push('2026-10-16');
  return days;
}

export default async function exportRecurring() {
  const recurring = await importWebModule('finance/recurring.js');
  const spending = await importWebModule('finance/spending.js');
  const records = await importWebModule('data/records.js');
  const demo = await loadDemoDatabase();

  /** Everything the module answers for one database on one day. */
  const answersFor = (database, today) => {
    const list = recurring.findRecurring(database, { today });

    const upcoming = UPCOMING_DAYS.map((days) => ({
      days,
      items: recurring.upcomingCharges(list, { today, days }),
    }));

    const lapsedAsOf = [];
    for (const item of list) {
      for (const offset of KNOWN_DAY_OFFSETS) {
        const knownDay = shiftDays(today, offset);
        lapsedAsOf.push({ key: item.key, knownDay, value: recurring.isLapsedAsOf(item, knownDay) });
      }
    }

    // The trial charge each merchant starts with, for the merchants that have one.
    const purchasesByMerchant = new Map();
    for (const purchase of spending.purchasesUpTo(database, today)) {
      const key = spending.merchantKey(purchase.transaction.merchant);
      if (!purchasesByMerchant.has(key)) purchasesByMerchant.set(key, []);
      purchasesByMerchant.get(key).push(purchase);
    }
    const introCharges = [];
    for (const [key, charges] of purchasesByMerchant) {
      const intro = recurring.introChargeIn(charges, database);
      if (intro) introCharges.push({ key, transactionId: intro.transaction.id });
    }

    return { today, recurring: list, upcoming, lapsedAsOf, introCharges };
  };

  const scenarios = SCENARIOS.map((scenario) => {
    const database = records.buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    return {
      name: scenario.name,
      input: scenario.input,
      runs: scenario.todays.map((today) => answersFor(database, today)),
    };
  });

  save('recurring.json', {
    knownDayOffsets: KNOWN_DAY_OFFSETS,
    demoRuns: demoDays().map((today) => answersFor(demo, today)),
    scenarios,
  });
}
