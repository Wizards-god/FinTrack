// Two periods side by side: two months, two semesters (finance/semesters.js), or any two ranges of days
// (the first half of September against the first half of October, say). The totals for each, which categories and places changed the most,
// and where you spent money in one period but not the other. The Compare page (/compare) is drawn from this.

import {
  addDays, formatDateRange, formatMonthAndYear, formatShortMonthName, lastDayOfMonth,
} from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { daysWithData, spendingByMerchant } from './spending.js';
import { semesterFromKey } from './semesters.js';
import { summarizeTransactions } from './totals.js';

const MERCHANT_CHANGES_KEPT = 10; // "biggest changes by merchant" lists the top ten
const LESS_THAN_HALF_A_CENT = 0.005; // floating-point dust, not a real amount

// How a period is written in the address bar: a month, two days joined by "..", or a semester's key
// ("fall-2026", read by semesterFromKey).
const MONTH_TEXT = /^\d{4}-\d{2}$/; // "2026-09"
const RANGE_TEXT = /^(\d{4}-\d{2}-\d{2})\.\.(\d{4}-\d{2}-\d{2})$/; // "2026-09-01..2026-09-15"

/**
 * The link to the Compare page for two periods, each written as a month, a range of days or a semester:
 * compareHref("2026-09", "2026-10") → "/compare?a=2026-09&b=2026-10"
 * compareHref("spring-2026", "fall-2026") → "/compare?a=spring-2026&b=fall-2026"
 * compareHref("2026-09-01..2026-09-15", "2026-10-01..2026-10-15") → "/compare?a=2026-09-01..2026-09-15&b=…"
 */
export function compareHref(periodTextA, periodTextB) {
  return `/compare?a=${encodeURIComponent(periodTextA)}&b=${encodeURIComponent(periodTextB)}`;
}

/** How a range of days is written in the address bar: rangeText("2026-09-01", "2026-09-15") → "2026-09-01..2026-09-15". */
export function rangeText(from, to) {
  return `${from}..${to}`;
}

/**
 * A period from how it's written in the address bar, or null when the text isn't one:
 *   "2026-09"                 → all of September 2026
 *   "2026-09-01..2026-09-15"  → those days, both included (written the other way round, they're swapped)
 *   "fall-2026"               → Fall 2026, August 1 – December 31 (see finance/semesters.js)
 * Each period is { text, from, to, month, semester, label, shortLabel }. `month` is "2026-09" for a whole
 * month and null otherwise; `semester` is the semester's key ("fall-2026") for a semester and null
 * otherwise. label is "September 2026", "Sep 1 – Sep 15, 2026" or "Fall 2026"; shortLabel is "Sep 2026"
 * for a month (a range or a semester has no shorter name, so it's the label again).
 */
export function periodFromText(text) {
  // A real month only: "2026-13" would quietly become January 2027.
  if (MONTH_TEXT.test(text || '') && isRealDay(`${text}-01`)) {
    return {
      text,
      from: `${text}-01`,
      to: lastDayOfMonth(text),
      month: text,
      semester: null,
      label: formatMonthAndYear(text),
      shortLabel: `${formatShortMonthName(text)} ${text.slice(0, 4)}`,
    };
  }

  // A semester, written exactly as its key: "fall-2026", never "Fall-2026" or "fall-26".
  const semester = semesterFromKey(text);
  if (semester) {
    return {
      text: semester.key,
      from: semester.from,
      to: semester.to,
      month: null,
      semester: semester.key,
      label: semester.label,
      shortLabel: semester.label,
    };
  }

  const range = RANGE_TEXT.exec(text || '');
  if (!range || !isRealDay(range[1]) || !isRealDay(range[2])) return null;
  const [from, to] = range[1] <= range[2] ? [range[1], range[2]] : [range[2], range[1]];
  const label = formatDateRange(from, to);
  return { text: rangeText(from, to), from, to, month: null, semester: null, label, shortLabel: label };
}

/**
 * Compares period A with period B, e.g. comparePeriods(database, periodFromText("2026-09"), periodFromText("2026-10")):
 *
 *   a, b            the period (see periodFromText) plus totals (from summarizeTransactions), dayCount and
 *                   spentPerDay. dayCount only counts days there's data for: not days still to come (October
 *                   counts 16 days on the 16th), nor days before the very first transaction.
 *   categories      [{ category, group, a, b, change, percentChange }], spending per category, biggest change first
 *   merchants       [{ key, merchant, a, b, change }], the ten places whose spending moved the most
 *   newMerchants    places with spending (after refunds) in B but not in A, biggest first (rows from spendingByMerchant)
 *   goneMerchants   places with spending (after refunds) in A but not in B, biggest first
 *
 * `change` is always B − A, so a positive change means more spending in B.
 * `percentChange` is that change as a whole percent of A (+25 = a quarter more), or null when A had no spending to compare with.
 */
export function comparePeriods(database, periodA, periodB) {
  const transactionsA = transactionsIn(database, periodA);
  const transactionsB = transactionsIn(database, periodB);

  const totalsA = summarizeTransactions(database, transactionsA);
  const totalsB = summarizeTransactions(database, transactionsB);

  const merchantsA = spendingByMerchant(database, transactionsA);
  const merchantsB = spendingByMerchant(database, transactionsB);

  // "Places you spent at" means places with spending left after refunds. A refund for an older
  // purchase, or a purchase returned in the same period, doesn't make a place new or gone.
  const spentAtA = merchantsA.filter((merchant) => merchant.total >= LESS_THAN_HALF_A_CENT);
  const spentAtB = merchantsB.filter((merchant) => merchant.total >= LESS_THAN_HALF_A_CENT);
  const keysInA = new Set(spentAtA.map((merchant) => merchant.key));
  const keysInB = new Set(spentAtB.map((merchant) => merchant.key));

  return {
    a: withTotals(database, periodA, totalsA),
    b: withTotals(database, periodB, totalsB),
    categories: compareCategories(database, totalsA, totalsB),
    merchants: compareMerchants(merchantsA, merchantsB),
    newMerchants: spentAtB.filter((merchant) => !keysInA.has(merchant.key)),
    goneMerchants: spentAtA.filter((merchant) => !keysInB.has(merchant.key)),
  };
}

/** The transactions dated inside the period, both ends included. */
function transactionsIn(database, period) {
  return database.transactions.filter((transaction) => transaction.date >= period.from && transaction.date <= period.to);
}

/**
 * The period with its totals, how many of its days have happened (up to today, as referenceDate gives it),
 * and the spending per day over those days. Two periods of different lengths compare fairly per day.
 */
function withTotals(database, period, totals) {
  // Only the days there's data for count: days still to come don't, and neither do days before the
  // very first transaction (the history may start partway through a month). See daysWithData.
  const dayCount = daysWithData(database, period.from, period.to);
  return { ...period, totals, dayCount, spentPerDay: dayCount ? roundToCents(totals.spent / dayCount) : 0 };
}

/** True for a day that exists: "2026-02-28" yes, "2026-02-31" no (it would quietly become March 3). */
function isRealDay(isoDate) {
  return addDays(isoDate, 0) === isoDate;
}

/** Spending per category in both periods, biggest change first. Categories with nothing in either period are left out. */
function compareCategories(database, totalsA, totalsB) {
  const categoryNames = new Set([...totalsA.spentByCategory.keys(), ...totalsB.spentByCategory.keys()]);
  const rows = [];

  for (const category of categoryNames) {
    const a = roundToCents(totalsA.spentByCategory.get(category) || 0);
    const b = roundToCents(totalsB.spentByCategory.get(category) || 0);

    // A purchase and its refund in the same period leave a category at zero: nothing to compare.
    const nothingInEither = Math.abs(a) < LESS_THAN_HALF_A_CENT && Math.abs(b) < LESS_THAN_HALF_A_CENT;
    if (nothingInEither) continue;

    const change = roundToCents(b - a);
    rows.push({
      category,
      group: database.categories.get(category)?.group || 'Other',
      a,
      b,
      change,
      percentChange: percentChange(a, change),
    });
  }

  return rows.sort(biggestChangeFirst);
}

/** Every merchant from either period with what you spent there in each; the ten biggest changes. */
function compareMerchants(merchantsA, merchantsB) {
  const merchantInA = new Map(merchantsA.map((merchant) => [merchant.key, merchant]));
  const merchantInB = new Map(merchantsB.map((merchant) => [merchant.key, merchant]));
  const allKeys = new Set([...merchantInA.keys(), ...merchantInB.keys()]);
  const rows = [];

  for (const key of allKeys) {
    const a = merchantInA.get(key)?.total || 0;
    const b = merchantInB.get(key)?.total || 0;
    const change = roundToCents(b - a);
    if (Math.abs(change) < LESS_THAN_HALF_A_CENT) continue; // spent the same in both periods

    // Period B's spelling of the name, when it has one.
    const merchant = (merchantInB.get(key) || merchantInA.get(key)).merchant;
    rows.push({ key, merchant, a, b, change });
  }

  return rows.sort(biggestChangeFirst).slice(0, MERCHANT_CHANGES_KEPT);
}

/**
 * The change as a whole percent of the starting amount: percentChange(80, 20) → 25.
 * Null when the starting period had no spending (or more refunds than spending): there's nothing to take a percent of.
 */
export function percentChange(startingAmount, change) {
  if (startingAmount < LESS_THAN_HALF_A_CENT) return null;
  return Math.round((change / startingAmount) * 100);
}

/** Sorts rows by how much they changed, up or down, biggest first. */
function biggestChangeFirst(first, second) {
  return Math.abs(second.change) - Math.abs(first.change);
}
