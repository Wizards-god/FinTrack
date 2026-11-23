// Answers for finance/patterns.js: spending by weekday and time of day, and day by day.
// Checked by PatternsAnswersTest.kt.
//
// Every function is run on the demo and on the small made-up databases from finance-scenarios.mjs
// (an empty one, one transaction, a leap year…), with several sets of transactions and several ranges.

import { importWebModule, save } from '../lib.mjs';
import { loadDatasets } from '../finance-scenarios.mjs';

/** Days worth checking the weekday of: a week around a daylight-saving change, a year end, a leap day… */
const WEEKDAY_DATES = [
  '2026-10-10', '2026-10-11', '2026-10-12', '2026-10-13', '2026-10-14', '2026-10-15', '2026-10-16',
  '2026-03-07', '2026-03-08', '2026-03-09', '2026-11-01', '2026-11-02', '2026-12-31', '2027-01-01',
  '2028-02-28', '2028-02-29', '2028-03-01', '2024-02-29', '2000-01-01',
];

/** A call's options, leaving out the ones that aren't given (the website treats "missing" and undefined alike). */
function optionsOf(from, to) {
  const options = {};
  if (from) options.from = from;
  if (to) options.to = to;
  return options;
}

export default async function exportPatterns() {
  const patterns = await importWebModule('finance/patterns.js');
  const spending = await importWebModule('finance/spending.js');
  const { addDays } = await importWebModule('core/format.js');
  const datasets = await loadDatasets();

  const answers = [];
  for (const { name, input, database, today } of datasets) {
    const firstDay = spending.firstTransactionDate(database);
    const lastDay = database.transactions.length ? database.transactions[0].date : null;

    // Sets of transactions to run the weekday patterns on.
    const subsets = [{ name: 'all', transactions: database.transactions }];
    for (const month of database.months) {
      subsets.push({ name: `month ${month}`, transactions: database.transactions.filter((transaction) => transaction.month === month) });
    }
    subsets.push({ name: 'newest five', transactions: database.transactions.slice(0, 5) });
    subsets.push({ name: 'purchases only', transactions: database.transactions.filter((transaction) => spending.spendingIn(transaction) > 0) });
    subsets.push({ name: 'none', transactions: [] });

    // Ranges for the weekday averages: [from, to], either of which may be absent.
    const weekdayRanges = [[null, null]];
    if (firstDay) {
      weekdayRanges.push(
        [firstDay, null], [null, lastDay], [firstDay, lastDay],
        [addDays(firstDay, -10), addDays(lastDay, 10)], // wider than the data
        [lastDay, firstDay], // backwards: no days at all
        [firstDay, firstDay], // a single day
        [addDays(firstDay, 3), addDays(firstDay, 20)],
      );
    } else {
      weekdayRanges.push(['2026-10-01', '2026-10-31'], ['2026-10-01', null]);
    }

    // Ranges for dailySpending: [from, to]. `to` absent means "up to referenceDate".
    const dailyRanges = [[null, null], [null, today]];
    if (firstDay) {
      dailyRanges.push(
        [firstDay, null], [firstDay, lastDay], [addDays(firstDay, -5), addDays(firstDay, 5)],
        [lastDay, lastDay], [lastDay, firstDay], // a single day, and backwards (empty)
        [addDays(today, -30), today], [addDays(today, -89), addDays(today, -1)],
        [addDays(firstDay, 0), addDays(lastDay, 40)], // past the data
      );
    } else {
      dailyRanges.push(['2026-10-10', '2026-10-16'], ['2026-10-16', null]);
    }
    // Across daylight-saving changes (Central time: 2026-03-08 and 2026-11-01) the days must still be one each.
    dailyRanges.push(['2026-03-01', '2026-03-20'], ['2026-10-25', '2026-11-08']);

    answers.push({
      name,
      input,
      today,
      // Each set of transactions is written once, by id; the results below refer to it by name.
      subsets: subsets.map((subset) => ({ name: subset.name, transactionIds: subset.transactions.map((transaction) => transaction.id) })),
      weekdayAndTime: subsets.map((subset) => ({
        subset: subset.name,
        result: patterns.spendingByWeekdayAndTime(database, subset.transactions),
      })),
      weekday: subsets.flatMap((subset) => weekdayRanges.map(([from, to]) => ({
        subset: subset.name,
        from,
        to,
        result: patterns.spendingByWeekday(database, subset.transactions, optionsOf(from, to)),
      }))),
      daily: dailyRanges.map(([from, to]) => ({
        from,
        to,
        result: patterns.dailySpending(database, optionsOf(from, to)),
      })),
    });
  }

  save('patterns.json', {
    timeBands: patterns.TIME_BANDS,
    weekdayNames: patterns.WEEKDAY_NAMES,
    weekdayIndexes: WEEKDAY_DATES.map((date) => ({ date, index: patterns.weekdayIndex(date) })),
    datasets: answers,
  });
}
