// Answers for finance/subscriptions.js: the Subscription watch (items, totals, alerts, "still using it?" list,
// planned cancellations and savings) and the alert count. Checked by SubscriptionsAnswersTest.kt.
//
// The databases are the demo (on many days) and the made-up histories from recurring-scenarios.mjs (price
// rises, trials, new subscriptions, lapsed bills, reversed charges...). Each database is run on several
// "today" days, and for each day with many sets of "marks" (what you decided about each subscription: kept,
// planned to cancel, answered long ago, a merchant that is no longer in the data...) and with dismissed alerts.
// The marks are built from the recurring charges found on that day, so every branch of the rules is reached.

import { importWebModule, loadDemoDatabase, save } from '../lib.mjs';
import { SCENARIOS, shiftDays } from '../recurring-scenarios.mjs';

/** The demo days the watch is worked out for: its whole history, a few days at a time, plus days after it. */
function demoDays() {
  const days = [];
  for (let day = '2026-07-15'; day < '2026-10-16'; day = shiftDays(day, 7)) days.push(day);
  days.push('2026-10-16', '2026-10-30', '2026-12-01');
  return days;
}

/** How many days before today each "keep" answer was given: just now, on the edge of 180 days, over it, long ago. */
const KEEP_AGES = [5, 180, 181, 200];

export default async function exportSubscriptions() {
  const subscriptions = await importWebModule('finance/subscriptions.js');
  const recurring = await importWebModule('finance/recurring.js');
  const streaks = await importWebModule('finance/streaks.js');
  const records = await importWebModule('data/records.js');
  const demo = await loadDemoDatabase();

  /** One mark, as the settings keep it. */
  const mark = (status, at, item, extra = {}) => ({ status, at, merchant: item.merchant, yearlyCost: item.yearlyCost, price: item.latestAmount, ...extra });

  /**
   * The sets of marks to try for one day: [{ name, marks }]. `items` are the recurring charges found that day,
   * `known` is the last day the data is complete.
   */
  const markSetsFor = (items, today, known) => {
    const sets = [{ name: 'no marks', marks: {} }];

    const each = (build) => Object.fromEntries(items.map((item, index) => [item.key, build(item, index)]));

    sets.push({ name: 'kept just now', marks: each((item) => mark('keep', shiftDays(today, -5), item)) });
    sets.push({ name: 'kept at different ages', marks: each((item, index) => mark('keep', shiftDays(today, -KEEP_AGES[index % KEEP_AGES.length]), item)) });
    sets.push({ name: 'kept with no price or cost', marks: each((item) => mark('keep', shiftDays(today, -300), item, { yearlyCost: 0, price: 0 })) });

    // Cancelling on the day of the last charge: no charge since, so it is judged on whether it has stopped.
    sets.push({ name: 'cancelling on the last charge day', marks: each((item) => mark('cancelling', item.lastDate, item)) });
    sets.push({ name: 'cancelling long ago', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, -400), item, { yearlyCost: 0 })) });
    sets.push({ name: 'cancelling just after the last charge', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, 1), item, { merchant: '' })) });

    // Cancelling before the last charge: it charged again, so there is an alert (when the price fits).
    sets.push({ name: 'cancelling before the last charge', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, -1), item)) });
    sets.push({ name: 'cancelling before the last charge, no price', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, -1), item, { price: 0 })) });
    sets.push({ name: 'cancelling before the last charge, no merchant', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, -1), item, { merchant: '', price: 0 })) });

    // The price saved with the mark against what it charged: far off, and right on the 25% edges.
    sets.push({ name: 'price three times too high', marks: each((item) => mark('cancelling', shiftDays(item.lastDate, -1), item, { price: item.latestAmount * 3 })) });
    sets.push({ name: 'price on the 25% edges', marks: each((item, index) => mark('cancelling', shiftDays(item.lastDate, -1), item, { price: index % 2 ? item.latestAmount / 1.25 : item.latestAmount / 0.75 })) });
    sets.push({ name: 'price just outside the 25% edges', marks: each((item, index) => mark('cancelling', shiftDays(item.lastDate, -1), item, { price: index % 2 ? item.latestAmount / 1.2501 : item.latestAmount / 0.7499 })) });

    // A bit of everything at once, two ways round.
    const statusFor = (index) => ['keep', 'cancelling', 'cancelling', 'keep', 'cancelling'][index % 5];
    const atFor = (item, index) => [shiftDays(today, -181), item.lastDate, shiftDays(item.lastDate, -1), shiftDays(today, -3), shiftDays(item.lastDate, -400)][index % 5];
    sets.push({ name: 'a mix', marks: each((item, index) => mark(statusFor(index), atFor(item, index), item)) });
    sets.push({ name: 'a mix, the other way round', marks: each((item, index) => mark(statusFor(index + 2), atFor(item, index + 2), item, { price: index % 2 ? 0 : item.latestAmount })) });

    // Marks for merchants that are not in the data at all: judged on how old the mark is.
    const ghosts = {};
    const ghostAges = [
      ['ghost today -34', shiftDays(today, -34)], ['ghost today -35', shiftDays(today, -35)], ['ghost today -36', shiftDays(today, -36)],
      ['ghost known -35', shiftDays(known, -35)], ['ghost known -36', shiftDays(known, -36)], ['ghost recent', shiftDays(today, -2)],
      ['ghost old', shiftDays(today, -400)], ['ghost future', shiftDays(today, 10)],
    ];
    ghostAges.forEach(([key, at], index) => {
      ghosts[key] = { status: 'cancelling', at, merchant: index % 2 ? `Ghost ${index}` : '', yearlyCost: index % 3 === 0 ? 0 : 99.99 + index, price: index % 4 === 0 ? 0 : 9.99 };
    });
    ghosts['ghost kept'] = { status: 'keep', at: shiftDays(today, -300), merchant: 'Ghost Kept', yearlyCost: 50, price: 5 };
    ghosts['ghost bad day'] = { status: 'cancelling', at: 'soon', merchant: 'Ghost Bad Day', yearlyCost: 30, price: 0 };
    sets.push({ name: 'merchants not in the data', marks: ghosts });
    sets.push({ name: 'merchants not in the data, next to real marks', marks: { ...ghosts, ...each((item) => mark('cancelling', shiftDays(item.lastDate, -1), item)) } });

    // A mark whose day is not a day, on a real subscription.
    sets.push({ name: 'an unreadable day on real subscriptions', marks: each((item, index) => mark(index % 2 ? 'keep' : 'cancelling', 'soon', item)) });

    return sets;
  };

  /** What is saved of one answer: enough to check every part without repeating the recurring charges. */
  const compact = (watch) => ({
    items: watch.items.map((item) => ({ key: item.key, merchant: item.merchant, yearlyCost: item.yearlyCost, isLapsed: item.isLapsed, paidSoFar: item.paidSoFar, mark: item.mark ?? null })),
    totals: watch.totals,
    alerts: watch.alerts,
    alertCount: subscriptions.subscriptionAlertCount(watch),
    toReview: watch.toReview.map((item) => item.key),
    cancelling: watch.cancelling,
    cancelled: watch.cancelled,
    savedPerYear: watch.savedPerYear,
    lapsed: watch.lapsed.map((item) => item.key),
  });

  /** Everything the module answers for one database on one day. */
  const answersFor = (database, today) => {
    const items = recurring.findRecurring(database, { today });
    const known = streaks.lastCompleteDay(database, today);

    const watches = [];
    for (const { name, marks } of markSetsFor(items, today, known)) {
      // Without any dismissed alerts, then with every alert that came out dismissed, then with only the first
      // one and an id that matches nothing (a "still charging" alert can never be dismissed).
      const plain = subscriptions.subscriptionWatch(database, { today, marks });
      const ids = plain.alerts.map((alert) => alert.id);
      const dismissals = [[], ids, [ids[0] ?? 'sub:nothing', 'sub:no-such-alert']];
      dismissals.forEach((dismissed, index) => {
        if (index > 0 && !ids.length) return; // nothing to dismiss
        const watch = index === 0 ? plain : subscriptions.subscriptionWatch(database, { today, marks, dismissed });
        watches.push({ name: index === 0 ? name : `${name} (dismissed ${index})`, marks, dismissed, watch: compact(watch) });
      });
    }

    // Leaving marks and dismissed out altogether is the same as passing none.
    const defaults = compact(subscriptions.subscriptionWatch(database, { today }));
    return { today, knownThrough: known, recurringKeys: items.map((item) => item.key), defaults, watches };
  };

  const scenarios = SCENARIOS.map((scenario) => {
    const database = records.buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    return {
      name: scenario.name,
      input: scenario.input,
      runs: scenario.todays.map((today) => answersFor(database, today)),
    };
  });

  save('subscriptions.json', {
    demoRuns: demoDays().map((today) => answersFor(demo, today)),
    scenarios,
  });
}
