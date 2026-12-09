// Budgets: a monthly limit for all spending and/or for single categories, and how you're doing
// against them. Everything here is plain sums over the database, so it can be tested without a browser.
//
// Where the limits themselves live: in the app settings (data/settings.js), shaped like
//   { total: 900, categories: { 'Dining Out': 150, 'Coffee & Snacks': 40 } }
// `total` is for all spending together (or null), and each category limit is a monthly amount in dollars.
//
// How "how am I doing" works, in plain words:
//
// 1. Spent is what the rest of the app calls spending: purchases count, refunds take off, and
//    transfers, card payments, tuition and investing are left out (see summarizeTransactions). So are
//    one-time purchases and housing set apart from spending, except that a budget on the Housing category
//    itself still tracks housing (its housing parts are added back to that one row).
//
// 2. For the month that's still under way, we also guess where each budget will end up. The total
//    uses the same forecast as Overview (projectMonthEnd). A category uses the same idea on its own:
//    what's spent so far, plus a daily rate for the days left. The rate blends the category's typical
//    day over the last 90 days (its biggest spending days trimmed, so one big purchase doesn't count as "typical")
//    with this month's own pace, and leans on this month's pace more as the month goes on.
//
// 3. Each budget gets a status:
//      over           you've already spent more than the limit
//      heading-over   not over yet, but on the forecast you will be (current month only)
//      close          you've used 85% or more of it, or you're 15 points ahead of the month's pace
//                     (spent 60% of the budget by the time 45% of the month is gone)
//      fine           everything else

import { addDays, addMonths, countOf, daysInMonth, formatMoney } from '../core/format.js';
import { roundToCents, sumBy } from '../core/math.js';
import { HOUSING_CATEGORY, isHousingKind, isSpendingKind } from './kinds.js';
import { projectMonthEnd } from './projection.js';
import { firstTransactionDate, referenceDate } from './spending.js';
import { summarizeTransactions } from './totals.js';

const CLOSE_SHARE = 0.85; // using 85% of a budget or more is "close"
const AHEAD_OF_PACE_SHARE = 0.15; // being 15 points ahead of the month's pace is "close" too

const HISTORY_DAYS = 90; // "typical day" means the 90 days before today, like the Overview forecast
const MINIMUM_HISTORY_DAYS = 14; // with less than two weeks of history, only this month's pace is used
const BIG_DAY_PERCENTILE = 0.95; // days bigger than the 95th-percentile spending day are trimmed down to it
const MINIMUM_SPENDING_DAYS_TO_TRIM = 5; // with fewer days of spending in a category than this, nothing is trimmed

const MONTHS_FOR_SUGGESTIONS = 3; // suggestions look at the last 3 full months...
const MONTHS_NEEDED_FOR_SUGGESTION = 2; // ...and a category needs spending in at least 2 of them
const SUGGESTION_ROUNDING = 10; // category suggestions round up to the next $10
const TOTAL_SUGGESTION_ROUNDING = 50; // and the total to the next $50

// Lower rank = more worth looking at, so the riskiest budgets are listed first.
const STATUS_RANK = { over: 0, 'heading-over': 1, close: 2, fine: 3 };

/**
 * How every budget is doing in `month` ("2026-10").
 *
 *   { month,
 *     isCurrentMonth,   // true when `today` is in this month
 *     dayOfMonth,       // days of the month gone: today's day for the current month, all of them for a past month, 0 for a future one
 *     daysInMonth,
 *     paceShare,        // the share of the month that's gone, 0 to 1
 *     total,            // the row for the all-spending budget, or null when there isn't one
 *     categories,       // a row for each category with a budget, most at risk first
 *     unbudgetedSpending }  // spending in categories that have no budget of their own
 *
 * A row is:
 *   { name, limit, spent,
 *     left,       // limit − spent (negative once you're over)
 *     share,      // spent / limit: 0.5 is half used (0 when refunds outweigh purchases)
 *     projected,  // the month-end estimate; null unless this is the current month
 *     status }    // 'over' | 'heading-over' | 'close' | 'fine'
 *
 * `budgets` is { total, categories } as saved in the settings. Limits that aren't above zero are ignored.
 */
export function budgetProgress(database, budgets, month, { today = referenceDate(database) } = {}) {
  const dayCount = daysInMonth(month);
  const todayMonth = today.slice(0, 7);
  const isCurrentMonth = todayMonth === month;

  let dayOfMonth = 0; // a month that hasn't started has had no days yet
  if (isCurrentMonth) dayOfMonth = Number(today.slice(8));
  else if (todayMonth > month) dayOfMonth = dayCount;
  const paceShare = dayOfMonth / dayCount;
  const pace = { isCurrentMonth, paceShare };

  const monthTransactions = database.transactions.filter((transaction) => transaction.month === month);
  const monthTotals = summarizeTransactions(database, monthTransactions);
  const projection = isCurrentMonth ? projectMonthEnd(database, month, { today }) : null;
  const dailySpending = isCurrentMonth ? categoryDailySpending(database, today) : null;

  const categoryLimits = limitsOf(budgets);

  const categoryRows = Object.entries(categoryLimits).map(([name, limit]) => {
    // Housing set apart from spending isn't in spentByCategory, so a budget on the Housing category adds it back.
    const housingBack = name === HOUSING_CATEGORY ? monthTotals.housing : 0;
    const spent = roundToCents((monthTotals.spentByCategory.get(name) || 0) + housingBack);
    const projected = isCurrentMonth ? projectedCategoryTotal(database, dailySpending.get(name), spent, today) : null;
    return budgetRow(name, limit, spent, projected, pace);
  });
  categoryRows.sort(mostAtRiskFirst);

  const totalLimit = Number(budgets?.total);
  const total = totalLimit > 0 ? budgetRow('All spending', totalLimit, monthTotals.spent, projection?.projected ?? null, pace) : null;

  let budgetedSpending = 0;
  for (const name of Object.keys(categoryLimits)) budgetedSpending += monthTotals.spentByCategory.get(name) || 0;
  const unbudgetedSpending = roundToCents(Math.max(0, monthTotals.spent - budgetedSpending));

  return { month, isCurrentMonth, dayOfMonth, daysInMonth: dayCount, paceShare, total, categories: categoryRows, unbudgetedSpending, oneTime: monthTotals.oneTime, housing: monthTotals.housing };
}

/** The category limits that are real budgets (above zero), as a plain { name: dollars } object. */
function limitsOf(budgets) {
  const limits = {};
  for (const [name, limit] of Object.entries(budgets?.categories || {})) {
    if (Number(limit) > 0) limits[name] = Number(limit);
  }
  return limits;
}

/** One budget's row (see budgetProgress for what's in it). */
function budgetRow(name, limit, spent, projected, pace) {
  const share = Math.max(0, spent / limit);
  const row = {
    name,
    limit,
    spent: roundToCents(spent),
    left: roundToCents(limit - spent),
    share,
    projected,
  };
  row.status = statusOf(row, pace);
  return row;
}

function statusOf(row, { isCurrentMonth, paceShare }) {
  if (row.spent > row.limit) return 'over';
  if (isCurrentMonth && row.projected !== null && row.projected > row.limit) return 'heading-over';

  const isAheadOfPace = isCurrentMonth && row.share - paceShare >= AHEAD_OF_PACE_SHARE;
  if (row.share >= CLOSE_SHARE || isAheadOfPace) return 'close';
  return 'fine';
}

/** Sort order for the rows: by status first, then the budget with the most used (or forecast to be used) first. */
function mostAtRiskFirst(a, b) {
  if (a.status !== b.status) return STATUS_RANK[a.status] - STATUS_RANK[b.status];
  return riskOf(b) - riskOf(a);
}

function riskOf(row) {
  const forecastShare = row.projected !== null ? row.projected / row.limit : 0;
  return Math.max(row.share, forecastShare);
}

/* -------------------------------------------------------------------------- */
/* Where a category is heading                                                */
/* -------------------------------------------------------------------------- */

/**
 * Spending on each day, for each category, from the start of the history window through today:
 * Map(category → Map("2026-10-16" → dollars)). Days with no spending are simply missing.
 */
function categoryDailySpending(database, today) {
  const oldestDay = addDays(today, -HISTORY_DAYS);
  const byCategory = new Map();

  for (const transaction of database.transactions) {
    if (transaction.date < oldestDay || transaction.date > today) continue;
    for (const part of transaction.parts) {
      // Housing set apart counts here too: only a budget on the Housing category looks it up.
      if (!isSpendingKind(part.kind) && !isHousingKind(part.kind)) continue;
      if (!byCategory.has(part.category)) byCategory.set(part.category, new Map());
      const days = byCategory.get(part.category);
      days.set(transaction.date, (days.get(transaction.date) || 0) - part.amount); // a charge is negative in its account
    }
  }
  return byCategory;
}

/**
 * The same idea as the Overview forecast (finance/projection.js), for one category: what's spent so
 * far, plus a daily rate for every day still to come. `spentByDate` is that category's entry from
 * categoryDailySpending (undefined when it has no spending at all in the window).
 */
function projectedCategoryTotal(database, spentByDate = new Map(), spentSoFar, today) {
  const month = today.slice(0, 7);
  const day = Number(today.slice(8));
  const dayCount = daysInMonth(month);
  const daysLeft = dayCount - day;
  const firstDayOfHistory = firstTransactionDate(database);
  if (daysLeft === 0 || !firstDayOfHistory) return spentSoFar;

  // Days before the very first transaction weren't quiet days, there just wasn't any data yet.
  const laterOf = (a, b) => (a > b ? a : b);
  const amountsBetween = (from, to) => {
    const amounts = [];
    for (let date = from; date <= to; date = addDays(date, 1)) amounts.push(spentByDate.get(date) || 0);
    return amounts;
  };

  const history = amountsBetween(laterOf(addDays(today, -HISTORY_DAYS), firstDayOfHistory), addDays(today, -1));
  const thisMonthDays = amountsBetween(laterOf(`${month}-01`, firstDayOfHistory), today);

  let dailyRate;
  if (history.length >= MINIMUM_HISTORY_DAYS) {
    // "Big" is judged against the days this category had any spending at all. Most categories are quiet
    // on most days (you don't shop every day), so judged against every day the limit would be $0 and every
    // shopping trip would be trimmed away, forecasting no more shopping this month. With only a few
    // spending days there's too little to tell what's big, so nothing is trimmed.
    const daysWithSpending = history.filter((amount) => amount > 0);
    const bigDayLimit = daysWithSpending.length >= MINIMUM_SPENDING_DAYS_TO_TRIM
      ? percentile(daysWithSpending, BIG_DAY_PERCENTILE)
      : Infinity;
    const typicalDay = average(history.map((amount) => trimDay(amount, bigDayLimit)));
    const thisMonthPace = average(thisMonthDays.map((amount) => trimDay(amount, bigDayLimit)));
    const shareOfMonthGone = day / dayCount;
    dailyRate = shareOfMonthGone * thisMonthPace + (1 - shareOfMonthGone) * typicalDay;
  } else {
    // Too little history for a "typical day": carry this month's pace forward.
    dailyRate = thisMonthDays.length ? Math.max(0, spentSoFar / thisMonthDays.length) : 0;
  }

  return roundToCents(spentSoFar + dailyRate * daysLeft);
}

/** One day's amount ready for averaging: a big day is trimmed to `limit`, and a day of net refunds counts as 0. */
function trimDay(amount, limit) {
  return Math.min(Math.max(amount, 0), limit);
}

function average(values) {
  return values.length ? sumBy(values) / values.length : 0;
}

/** The value that `fraction` of the values sit at or below (the same helper as in projection.js). */
function percentile(values, fraction) {
  const sorted = values.slice().sort((a, b) => a - b);
  const position = (sorted.length - 1) * fraction;
  const below = Math.floor(position);
  const above = Math.ceil(position);
  return sorted[below] + (sorted[above] - sorted[below]) * (position - below);
}

/* -------------------------------------------------------------------------- */
/* Typical months, and suggested budgets                                      */
/* -------------------------------------------------------------------------- */

/**
 * What a normal month looks like, from the last 3 full months before the month `today` is in.
 * A month counts as "full" when the data covers all of it: the month the data starts in is skipped
 * unless the very first transaction is on the 1st.
 *
 *   { months,       // the full months used, e.g. ['2026-08', '2026-09']
 *     total,        // the average month's total spending (0 when there are no full months)
 *     byCategory }  // Map(category → { average, monthsWithSpending }) over the months it had spending in
 */
export function typicalMonthlySpending(database, { today = referenceDate(database) } = {}) {
  const firstDay = firstTransactionDate(database);
  const thisMonth = today.slice(0, 7);

  const months = [];
  for (let step = 1; step <= MONTHS_FOR_SUGGESTIONS; step++) {
    const month = addMonths(thisMonth, -step);
    const isFullMonth = firstDay && database.months.includes(month) && `${month}-01` >= firstDay;
    if (isFullMonth) months.push(month);
  }
  months.reverse(); // oldest first

  const totalsByMonth = months.map((month) => summarizeTransactions(database, database.transactions.filter((transaction) => transaction.month === month)));

  const spentByCategory = new Map(); // category → what it came to in each month that had spending in it
  for (const totals of totalsByMonth) {
    for (const [category, spent] of totals.spentByCategory) {
      if (spent <= 0) continue;
      if (!spentByCategory.has(category)) spentByCategory.set(category, []);
      spentByCategory.get(category).push(spent);
    }
  }

  const byCategory = new Map();
  for (const [category, amounts] of spentByCategory) {
    byCategory.set(category, { average: roundToCents(average(amounts)), monthsWithSpending: amounts.length });
  }

  return { months, total: roundToCents(average(totalsByMonth.map((totals) => totals.spent))), byCategory };
}

/**
 * Budgets to start from: for every category with spending in at least 2 of the last 3 full months,
 * the average of those months rounded up to the next $10. The total is those added up, rounded up
 * to the next $50 (null when there are no suggestions at all).
 *
 * suggestedBudgets(database, { today }) → { total: 750, categories: { 'Dining Out': 130, Groceries: 150 } }
 */
export function suggestedBudgets(database, { today = referenceDate(database) } = {}) {
  const typical = typicalMonthlySpending(database, { today });

  const categories = {};
  for (const [category, { average: typicalSpend, monthsWithSpending }] of typical.byCategory) {
    if (monthsWithSpending < MONTHS_NEEDED_FOR_SUGGESTION) continue;
    categories[category] = roundUpTo(typicalSpend, SUGGESTION_ROUNDING);
  }

  const added = sumBy(Object.values(categories));
  return { total: added > 0 ? roundUpTo(added, TOTAL_SUGGESTION_ROUNDING) : null, categories };
}

/** roundUpTo(131.2, 10) → 140. An amount that is already a multiple stays as it is. */
function roundUpTo(amount, step) {
  return Math.ceil(roundToCents(amount) / step) * step;
}

/* -------------------------------------------------------------------------- */
/* Notifications                                                              */
/* -------------------------------------------------------------------------- */

/**
 * One alert for each category budget that is over, or heading over, this month:
 *   { id, category, status, title, message, discreetTitle, discreetMessage }
 *
 * The id is the same all month for the same category and status ("budget:2026-10:Dining Out:over"),
 * so a notification is only sent once. A budget that goes from heading-over to over sends a second one,
 * which is what you'd want. The discreet text is safe on a lock screen: no category, no amount.
 */
export function budgetAlerts(database, budgets, { today = referenceDate(database) } = {}) {
  const month = today.slice(0, 7);
  const progress = budgetProgress(database, budgets, month, { today });

  return progress.categories
    .filter((row) => row.status === 'over' || row.status === 'heading-over')
    .map((row) => ({
      id: `budget:${month}:${row.name}:${row.status}`,
      category: row.name,
      status: row.status,
      title: row.status === 'over' ? `${row.name} is over budget` : `${row.name} is heading over budget`,
      message: row.status === 'over'
        ? `You’ve spent ${formatMoney(row.spent)} of your ${formatMoney(row.limit)} budget.`
        : `You’re on pace for ${formatMoney(row.projected)} against a ${formatMoney(row.limit)} budget.`,
      discreetTitle: 'A budget needs a look',
      discreetMessage: 'Open FinTrack to see where you stand.',
    }));
}

/**
 * "2 budgets need a look": what to say when several alerts come at once, in words that are
 * safe on a lock screen.
 */
export function budgetAlertsSummary(count) {
  return count === 1 ? 'A budget needs a look' : `${countOf(count, 'budget')} need a look`;
}

/* -------------------------------------------------------------------------- */
/* Typed-in amounts                                                           */
/* -------------------------------------------------------------------------- */

/**
 * Reads a budget typed into the edit sheet. "150", "$1,200" and "49.99" are fine. Blank and 0 both
 * mean "no budget".
 *
 *   parseBudgetAmount('$1,200') → { isValid: true, value: 1200 }
 *   parseBudgetAmount('')       → { isValid: true, value: null }
 *   parseBudgetAmount('12.345') → { isValid: false, value: null }   (more than 2 decimals)
 *   parseBudgetAmount('-5')     → { isValid: false, value: null }
 */
export function parseBudgetAmount(text) {
  const cleaned = String(text ?? '').replace(/[\s$,]/g, '');
  if (cleaned === '') return { isValid: true, value: null };
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return { isValid: false, value: null };

  const value = Number(cleaned);
  return { isValid: true, value: value > 0 ? value : null };
}
