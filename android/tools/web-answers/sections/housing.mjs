// Answers for housing set apart from regular spending: the same small histories (rent on the 1st, a returned
// deposit, a split with a Housing part, rent paid by card, a first rent, rent a few days late, rent that stopped...)
// built with housing set apart (the default) and counted as regular spending, and everything that treats housing its
// own way worked out on each: totals, the pace and "how long it lasts" with rent dips, the 30-day forecast, budgets
// (with a Housing budget), the digest, a landlord's page, searches, the year, the money flow, recurring charges and
// unusual activity. Also the morning summary (the Python script, run on a folder with the housing setting in it).
// Checked by HousingAnswersTest.kt. Ask your money is checked with these histories in the ask section.

import { execFileSync } from 'node:child_process';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

import { FROZEN_TODAY, importWebModule, pairs, save } from '../lib.mjs';
import { housingDatabases } from '../housing-scenarios.mjs';

// The website's copy unpacked by Gradle (see lib.mjs): it holds sync/ and public/demo.
const REPO = process.env.FINTRACK_WEBSITE || join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', 'core', 'build', 'website');
const SCRIPT = join(REPO, 'sync', 'morning_notification.py');

/** The budgets tried: one on the Housing category itself, and a total that leaves housing out. */
const BUDGETS = { total: 900, categories: { Housing: 1300, Groceries: 250 } };
const BUDGETS_WITHOUT_HOUSING = { total: 600, categories: { Groceries: 250, 'Dining Out': 60 } };

/** spendable amounts for the runway: the real one, tiny, a few rent payments' worth, long enough to hit the 3-year cap, and none. */
const SPENDABLE_AMOUNTS = [null, 50, 2500, 9000, 400000, 0.01, -5];

/** Searches that tell housing from spending. */
const SEARCHES = ['type:housing', 'type:spend', 'cat:housing', 'type:housing -type:refund', 'type:spend -type:refund', 'type:onetime', 'merchant:maple', 'cat:living'];

/** Mornings for the morning summary: mid-month, the 1st (sums up the month that just ended), and the end of the month. */
const MORNINGS = ['2026-11-24', '2026-12-01', '2026-11-17', '2026-11-30'];

function describeDigest(digest) {
  return {
    ...digest,
    biggestPurchase: digest.biggestPurchase ? digest.biggestPurchase.id : null,
    upcoming: digest.upcoming.map((item) => ({ key: item.key, merchant: item.merchant, latestAmount: item.latestAmount, nextDate: item.nextDate, daysUntil: item.daysUntil })),
  };
}

export default async function exportHousing() {
  const totals = await importWebModule('finance/totals.js');
  const spending = await importWebModule('finance/spending.js');
  const spendable = await importWebModule('finance/spendable.js');
  const rent = await importWebModule('finance/rent.js');
  const forecast = await importWebModule('finance/forecast.js');
  const budgets = await importWebModule('finance/budgets.js');
  const digestModule = await importWebModule('finance/digest.js');
  const merchants = await importWebModule('finance/merchants.js');
  const search = await importWebModule('data/search-query.js');
  const year = await importWebModule('finance/year.js');
  const flow = await importWebModule('finance/flow.js');
  const recurring = await importWebModule('finance/recurring.js');
  const anomalies = await importWebModule('finance/anomalies.js');
  const card = await importWebModule('finance/card.js');
  const format = await importWebModule('core/format.js');

  const today = FROZEN_TODAY;
  const histories = [];

  for (const { name, history, housingIsRegular, made } of await housingDatabases()) {
    const database = made.database;
    const summarize = (transactions) => {
      const sums = totals.summarizeTransactions(database, transactions);
      return { ...sums, spentByCategory: pairs(sums.spentByCategory), spentByGroup: pairs(sums.spentByGroup), moneyInByCategory: pairs(sums.moneyInByCategory) };
    };

    const money = spendable.spendableMoney(database);
    const burnRate = spendable.recentBurnRate(database, 30);
    const payments = rent.housingPayments(database, { today });
    const merchantKeys = [...new Set(database.transactions.filter((transaction) => transaction.category === 'Housing' || transaction.parts.some((part) => part.category === 'Housing')).map((transaction) => spending.merchantKey(transaction.merchant)))];

    histories.push({
      name,
      history,
      housingIsRegular,
      input: { name: made.name, today: made.today, meta: made.meta, txns: made.txns, housingIsRegular },
      // What each transaction counts as, part by part: the kind in memory and the one that is saved.
      transactions: database.transactions.map((transaction) => ({
        id: transaction.id,
        kind: transaction.kind,
        parts: transaction.parts,
        spendingIn: spending.spendingIn(transaction),
        oneTimeIn: spending.oneTimeIn(transaction),
        housingIn: spending.housingIn(transaction),
        hasHousingPart: spending.hasHousingPart(transaction),
      })),
      totalsAllTime: summarize(database.transactions),
      totalsNovember: summarize(database.transactions.filter((transaction) => transaction.month === '2026-11')),
      monthlyTotals: totals.monthlyTotals(database).map((row) => ({ ...row, spentByGroup: pairs(row.spentByGroup) })),
      netNotes: [totals.netNote(0, 0), totals.netNote(5, 0), totals.netNote(0, 5), totals.netNote(5, 5)],
      purchaseIds: spending.purchasesUpTo(database, today).map((purchase) => purchase.transaction.id),
      purchaseIdsWithHousing: spending.purchasesUpTo(database, today, { includeHousing: true }).map((purchase) => purchase.transaction.id),
      purchaseIdsWithBoth: spending.purchasesUpTo(database, today, { includeOneTime: true, includeHousing: true }).map((purchase) => purchase.transaction.id),
      spendable: money.spendable,
      burnRate,
      cardCoverage: card.cardCoverage(database),
      rent: {
        payments,
        description: payments.length ? rent.describeHousingPayments(payments, format.formatMoney) : '',
        // The days each payment lands on over the next 40 days.
        dates: payments.map((payment) => rent.housingPaymentDates(payment, today, format.addDays(today, 40))),
      },
      runways: SPENDABLE_AMOUNTS.map((amount) => {
        const spendableAmount = amount ?? money.spendable;
        return { spendable: spendableAmount, runway: spendable.spendableRunway(database, spendableAmount, burnRate, { today }) };
      }),
      forecast: forecast.forecastSpendable(database, { today }),
      forecastAlert: forecast.forecastAlert(database, { today }),
      recurring: recurring.findRecurring(database, { today }).map((item) => ({
        key: item.key, merchant: item.merchant, category: item.category, cadence: item.cadence, latestAmount: item.latestAmount, nextDate: item.nextDate,
        lastDate: item.lastDate, isLapsed: item.isLapsed, isOverdue: item.isOverdue, transactionIds: item.transactionIds,
      })),
      budgets: [BUDGETS, BUDGETS_WITHOUT_HOUSING].flatMap((set) => ['2026-11', '2026-10'].map((month) => ({
        month,
        limits: set,
        progress: budgets.budgetProgress(database, set, month, { today }),
      }))),
      digests: ['2026-11-24', '2026-11-14', '2026-11-08'].map((digestDay) => ({ today: digestDay, digest: describeDigest(digestModule.weeklyDigest(database, { today: digestDay })) })),
      setApartSentences: [digestModule.setApartSentence({ oneTime: 0, housing: 0 }), digestModule.setApartSentence({ oneTime: 389, housing: 0 }), digestModule.setApartSentence({ oneTime: 0, housing: 1200 }), digestModule.setApartSentence({ oneTime: 389, housing: 1200 })],
      merchants: merchantKeys.map((key) => {
        const detail = merchants.merchantDetail(database, key);
        return detail && {
          key, merchant: detail.merchant, category: detail.category, total: detail.total, oneTime: detail.oneTime, housing: detail.housing, count: detail.count,
          averageTicket: detail.averageTicket, firstDate: detail.firstDate, lastDate: detail.lastDate, rank: detail.rank, merchantCount: detail.merchantCount,
          byMonth: detail.byMonth, transactionIds: detail.transactions.map((transaction) => transaction.id),
        };
      }),
      searches: SEARCHES.map((query) => {
        const parsed = search.parseSearch(query);
        return { query, ids: database.transactions.filter((transaction) => search.matchesSearch(transaction, parsed, database)).map((transaction) => transaction.id), problems: parsed.problems };
      }),
      year: yearAnswers(year.yearInReview(database, 2026)),
      flow: flow.moneyFlow(database, database.transactions),
      anomalies: anomalies.findAnomalies(database, { today }).map((item) => ({ id: item.id, type: item.type, amount: item.amount, message: item.message })),
    });
  }

  save('housing.json', { today, budgets: { with: BUDGETS, without: BUDGETS_WITHOUT_HOUSING }, searches: SEARCHES, histories, mornings: morningAnswers(await housingDatabases()) });
}

/** The parts of a year in review that housing changes. */
function yearAnswers(review) {
  return review && {
    spent: review.spent, moneyIn: review.moneyIn, net: review.net, oneTime: review.oneTime, housing: review.housing, purchaseCount: review.purchaseCount,
    months: review.months,
    subscriptionsPaidInYear: review.subscriptions.paidInYear,
    subscriptions: review.subscriptions.active.map((item) => ({ merchant: item.merchant, paidInYear: item.paidInYear })),
    topCategories: review.topCategories,
  };
}

/* -------------------------------------------------------------------------- */
/* The morning summary                                                        */
/* -------------------------------------------------------------------------- */

/** The folder the nightly sync writes, for one made-up database: meta.json, a month file for each month, and the app's settings. */
function writeFolder(made, housingSetting) {
  const folder = mkdtempSync(join(tmpdir(), 'fintrack-housing-'));
  const months = [...new Set(made.txns.map((transaction) => transaction.date.slice(0, 7)))].sort();
  writeFileSync(join(folder, 'meta.json'), JSON.stringify({ ...made.meta, months }));
  for (const month of months) {
    writeFileSync(join(folder, `txns-${month}.json`), JSON.stringify({ month, txns: made.txns.filter((transaction) => transaction.date.startsWith(month)) }));
  }
  const settings = { schema: 1, budgets: { total: 700, categories: { Housing: 1250, Groceries: 100 } } };
  if (housingSetting !== undefined) settings.housingIsRegular = housingSetting;
  writeFileSync(join(folder, 'app-settings.json'), JSON.stringify(settings));
  return folder;
}

/** What the script prints with --dry-run: "Would send …:", the title, then the body. */
function messageFor(folder, today, showAmounts) {
  const flags = ['--dry-run', `--today=${today}`];
  if (showAmounts) flags.push('--details');
  const printed = execFileSync('python', [SCRIPT, folder, 'unused-topic', ...flags], { encoding: 'utf8', env: { ...process.env, PYTHONUTF8: '1' } });
  const lines = printed.replace(/\r/g, '').trimEnd().split('\n');
  return { title: lines[1].trim(), body: lines[2].trim() };
}

/**
 * The morning messages of each history, with the setting written the way the app writes it: set apart (false or missing:
 * the same answer) and counted as regular (true). The script reads the setting from the folder, and the Kotlin is given the matching database.
 */
function morningAnswers(databases) {
  const answers = [];
  for (const { history, housingIsRegular, made } of databases) {
    // The database is built once per setting, so only the matching database is asked, plus "missing" for set apart.
    const settingsToWrite = housingIsRegular ? [true] : [false, undefined];
    for (const housingSetting of settingsToWrite) {
      const folder = writeFolder(made, housingSetting);
      try {
        answers.push({
          history,
          housingIsRegular,
          settingWritten: housingSetting === undefined ? 'missing' : String(housingSetting),
          budgets: { total: 700, categories: { Housing: 1250, Groceries: 100 } },
          mornings: MORNINGS.map((morning) => ({
            today: morning,
            discreet: messageFor(folder, morning, false),
            detailed: messageFor(folder, morning, true),
          })),
        });
      } finally {
        rmSync(folder, { recursive: true, force: true });
      }
    }
  }
  return answers;
}
