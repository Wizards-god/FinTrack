// "What could that have been?": turns a spending total into something you can picture,
// like "$412.33 on Dining Out is about 29 movie tickets".
//
// This file is the money logic only (no screen code). It does two jobs:
//   1. comparisonFor picks which everyday thing to compare an amount with.
//   2. comparisonSubjects finds the spending worth comparing: the choices you make, like dining out
//      and shopping, and not rent or groceries.
// ui/comparisons.js draws the result.

import { addDays, formatShortDate } from '../core/format.js';
import { roundToCents } from '../core/math.js';
import { summarizeTransactions } from './totals.js';
import { isSpendingKind } from './kinds.js';
import { firstTransactionDate, merchantKey } from './spending.js';

/* -------------------------------------------------------------------------- */
/* The built-in list                                                          */
/* -------------------------------------------------------------------------- */

/**
 * Things to compare an amount with. The prices are deliberately round, rough US prices: the point is
 * a picture ("about 29 movie tickets"), not an accurate quote.
 *
 * Names are always plural, because a comparison is only ever used when the count is 2 or more.
 * That is also what lets people type their own without having to give a singular form.
 */
export const DEFAULT_COMPARISONS = [
  { name: 'movie tickets', price: 15 },
  { name: 'burritos', price: 11 },
  { name: 'paperbacks', price: 15 },
  { name: 'months of a music subscription', price: 12 },
  { name: 'nice dinners out', price: 45 },
  { name: 'video games', price: 70 },
  { name: 'concert tickets', price: 90 },
  { name: 'pairs of running shoes', price: 110 },
  { name: 'domestic flights', price: 250 },
  { name: 'weekend trips', price: 350 },
  { name: 'flights home', price: 1100 },
  { name: 'new phones', price: 800 },
];

/* -------------------------------------------------------------------------- */
/* Numbers that decide what is a good comparison                              */
/* -------------------------------------------------------------------------- */

// "About 1 movie ticket" is not a picture, so a comparison needs at least this many of the thing.
export const MINIMUM_COUNT = 2;

// Past this many the number stops meaning anything ("about 400 burritos"), so the comparison is not used.
export const MAXIMUM_COUNT = 60;

// Counts up to this are preferred: "about 12 movie tickets" is easier to picture than "about 55".
const PREFERRED_MAXIMUM_COUNT = 30;

// Under this many dollars there is nothing worth comparing.
const SMALLEST_AMOUNT = 10;

// Spending below this (after refunds) is not worth a sentence of its own.
const SMALLEST_SUBJECT_AMOUNT = 20;

// A merchant that makes up at least this share of a category speaks for the whole category.
const DOMINANT_MERCHANT_SHARE = 0.8;

// Before this month the year is too young to say much, so the last 12 months are used instead ("03" = March).
const FIRST_MONTH_FOR_THIS_YEAR = '03';

// How many days "the last 12 months" reaches back from today, counting today itself.
const DAYS_IN_LAST_12_MONTHS = 365;

/* -------------------------------------------------------------------------- */
/* Picking a comparison                                                       */
/* -------------------------------------------------------------------------- */

/**
 * A small, stable number for a piece of text, so the same text always gives the same number.
 * (The usual FNV-1a hash: no randomness, so a redraw never changes the answer.)
 */
function hashText(text) {
  let hash = 2166136261;
  for (let index = 0; index < text.length; index++) {
    hash ^= text.charCodeAt(index);
    hash = Math.imul(hash, 16777619);
  }
  return hash >>> 0; // as a positive whole number
}

/** The comparisons in a list that are usable: a name, and a price above zero. Junk is skipped, not an error. */
function usableComparisons(comparisons) {
  if (!Array.isArray(comparisons)) return [];
  return comparisons.filter((item) => (
    item && typeof item.name === 'string' && item.name.trim() !== '' && Number.isFinite(Number(item.price)) && Number(item.price) > 0
  ));
}

/**
 * What an amount is worth in everyday things, or null when nothing fits.
 *
 *   comparisonFor(412.33, DEFAULT_COMPARISONS, { seed: 'Dining Out' })
 *     → { count: 27, name: 'movie tickets', price: 15 }
 *
 * Only things where between MINIMUM_COUNT and MAXIMUM_COUNT of them fit are considered, and counts up
 * to PREFERRED_MAXIMUM_COUNT win when there are any. The choice is made from `seed` (say, the name of
 * what was spent on), so asking twice gives the same answer. `offset` steps on to the next candidate,
 * which is what "Another one" does.
 */
export function comparisonFor(amount, comparisons, { seed = '', offset = 0 } = {}) {
  if (!Number.isFinite(amount) || amount < SMALLEST_AMOUNT) return null;

  // Every usable thing, with how many of it the amount buys. 0.000001 absorbs rounding such as 0.1 + 0.2.
  const candidates = usableComparisons(comparisons)
    .map((item) => ({ count: Math.floor(amount / Number(item.price) + 0.000001), name: item.name.trim(), price: Number(item.price) }))
    .filter((candidate) => candidate.count >= MINIMUM_COUNT && candidate.count <= MAXIMUM_COUNT);
  if (!candidates.length) return null;

  const preferred = candidates.filter((candidate) => candidate.count <= PREFERRED_MAXIMUM_COUNT);
  const pool = preferred.length ? preferred : candidates;

  const start = hashText(String(seed));
  const step = Number.isInteger(offset) && offset > 0 ? offset : 0;
  return pool[(start + step) % pool.length];
}

/* -------------------------------------------------------------------------- */
/* Typed-in prices                                                            */
/* -------------------------------------------------------------------------- */

/**
 * Reads one row of the "Your comparisons" sheet. A row left completely blank is skipped (not an error).
 *
 *   parseComparisonRow('flights home', '$1,100') → { isBlank: false, nameIsValid: true, priceIsValid: true, name: 'flights home', price: 1100 }
 *   parseComparisonRow('', '')                   → { isBlank: true, … }
 *   parseComparisonRow('flights home', '')       → priceIsValid false (a price is needed)
 */
export function parseComparisonRow(nameText, priceText) {
  const name = String(nameText ?? '').trim();
  const priceIsBlank = String(priceText ?? '').trim() === '';
  if (name === '' && priceIsBlank) return { isBlank: true, nameIsValid: true, priceIsValid: true, name: '', price: null };

  const cleaned = String(priceText ?? '').replace(/[\s$,]/g, '');
  const looksLikeAmount = /^\d+(\.\d{1,2})?$/.test(cleaned) && Number(cleaned) > 0;
  return {
    isBlank: false,
    nameIsValid: name !== '',
    priceIsValid: looksLikeAmount,
    name,
    price: looksLikeAmount ? Number(cleaned) : null,
  };
}

/**
 * Turns the sheet's valid rows into a list to save. Two rows with the same name (ignoring capitals)
 * become one: the last wins. An empty result means "use the built-in list" (null).
 */
export function comparisonListFromRows(rows) {
  const byName = new Map();
  for (const row of rows) byName.set(row.name.toLowerCase(), { name: row.name, price: roundToCents(row.price) });
  return byName.size ? [...byName.values()] : null;
}

/* -------------------------------------------------------------------------- */
/* What is worth comparing                                                    */
/* -------------------------------------------------------------------------- */

/**
 * True for spending that is a choice: eating out and coffee (not Groceries), the Fun and Shopping
 * groups, and Travel. Rent, bills, groceries and health are not choices, so they aren't compared.
 * It takes the category's name and group (not the database) so a merchant page can ask about
 * `detail.category` and `detail.group` too.
 */
export function isCompareCategory(categoryName, group) {
  if (categoryName === 'Travel') return true;
  if (group === 'Food') return categoryName !== 'Groceries';
  return group === 'Fun' || group === 'Shopping';
}

/** isCompareCategory for a category looked up by name in the database; false for a category that doesn't exist. */
function isCompareCategoryInDatabase(database, categoryName) {
  const category = database.categories.get(categoryName);
  return Boolean(category) && isCompareCategory(category.name, category.group);
}

/**
 * The days the sentences are about, and how to say so:
 *   { from, to, label }   label is "since Jan 1" or "over the last 12 months" or, when the history is
 *                         younger than that, "since Jul 20". Null when there is no history at all.
 * From January 1 of today's year to today; before March 1 the last 12 months instead, because two
 * months of a new year is a thin story.
 */
export function comparisonWindow(database, today) {
  const firstDate = firstTransactionDate(database);
  if (!firstDate) return null;

  const year = today.slice(0, 4);
  const useThisYear = today.slice(5, 7) >= FIRST_MONTH_FOR_THIS_YEAR;
  const idealStart = useThisYear ? `${year}-01-01` : addDays(today, 1 - DAYS_IN_LAST_12_MONTHS);

  // The history may start later than the ideal window does: say where it really starts.
  const from = firstDate > idealStart ? firstDate : idealStart;
  let label;
  if (from > idealStart) label = `since ${formatShortDate(from)}`;
  else label = useThisYear ? 'since Jan 1' : 'over the last 12 months';
  return { from, to: today, label };
}

/**
 * The spending worth putting a picture to, biggest first:
 *   { windowLabel, subjects: [{ label, amount, kind: 'category' | 'merchant', name, href }] }
 *
 * Categories come first (the biggest of the choice categories), but a merchant that is nearly all of
 * its category (see DOMINANT_MERCHANT_SHARE) stands in for it, and a big merchant whose category did
 * not make the list can appear on its own. No subject repeats another. Everything is net of refunds
 * and at least SMALLEST_SUBJECT_AMOUNT. A split transaction is counted part by part.
 */
export function comparisonSubjects(database, { today, limit = 3 } = {}) {
  const window = comparisonWindow(database, today);
  if (!window) return { windowLabel: '', subjects: [] };

  // Every link opens Activity with this same date search, so what it lists matches the amount in the sentence.
  const dateSearch = `from:${window.from} to:${window.to}`;
  const inWindow = database.transactions.filter((transaction) => transaction.date >= window.from && transaction.date <= window.to);

  // Category totals come from the same function the rest of the app uses.
  const categoryTotals = summarizeTransactions(database, inWindow).spentByCategory;

  // Merchant totals, kept per category so a merchant is only counted for the choices inside this list.
  const byMerchant = new Map(); // key → { merchant, total, byCategory: Map }
  for (const transaction of inWindow) {
    for (const part of transaction.parts) {
      if (!isSpendingKind(part.kind) || !isCompareCategoryInDatabase(database, part.category)) continue;
      const key = merchantKey(transaction.merchant);
      if (!byMerchant.has(key)) byMerchant.set(key, { key, merchant: transaction.merchant, total: 0, byCategory: new Map() });
      const entry = byMerchant.get(key);
      entry.total += -part.amount;
      entry.byCategory.set(part.category, (entry.byCategory.get(part.category) || 0) + -part.amount);
    }
  }
  const merchants = [...byMerchant.values()].map((entry) => ({
    ...entry,
    total: roundToCents(entry.total),
    mainCategory: [...entry.byCategory.entries()].sort((a, b) => b[1] - a[1])[0][0],
  }));

  // One candidate per choice category; a dominant merchant stands in for its category.
  const candidates = [];
  const categoriesCoveredByMerchant = new Set();
  for (const [categoryName, rawAmount] of categoryTotals) {
    if (!isCompareCategoryInDatabase(database, categoryName)) continue;
    const amount = roundToCents(rawAmount);

    const biggestHere = merchants
      .map((merchant) => ({ merchant, here: merchant.byCategory.get(categoryName) || 0 }))
      .sort((a, b) => b.here - a.here)[0];
    if (biggestHere && biggestHere.here >= amount * DOMINANT_MERCHANT_SHARE && amount > 0) {
      categoriesCoveredByMerchant.add(categoryName);
      candidates.push(merchantCandidate(biggestHere.merchant, roundToCents(biggestHere.here), categoryName, dateSearch, true));
    } else {
      candidates.push({ label: categoryName, amount, kind: 'category', name: categoryName, href: `/activity?cat=${encodeURIComponent(categoryName)}&q=${encodeURIComponent(dateSearch)}`, category: categoryName });
    }
  }

  // Merchants whose category is not already on the list (as itself or through a dominant merchant) may stand alone.
  const categoryNamesOnList = new Set(candidates.map((candidate) => candidate.category));
  for (const merchant of merchants) {
    if (categoryNamesOnList.has(merchant.mainCategory)) continue;
    candidates.push(merchantCandidate(merchant, merchant.total, merchant.mainCategory, dateSearch, false));
  }

  // Biggest first; the same merchant can't appear twice (a dominant merchant may also be in its own category row).
  const subjects = [];
  const seenMerchants = new Set();
  for (const candidate of candidates.sort((a, b) => b.amount - a.amount)) {
    if (candidate.amount < SMALLEST_SUBJECT_AMOUNT) continue;
    if (candidate.kind === 'merchant') {
      if (seenMerchants.has(candidate.key)) continue;
      seenMerchants.add(candidate.key);
    }
    const { category, key, ...subject } = candidate;
    subjects.push(subject);
    if (subjects.length >= limit) break;
  }
  return { windowLabel: window.label, subjects };
}

/**
 * A merchant as a subject. `category` and `key` are only for working out repeats and are dropped before returning.
 *
 * The link opens Activity, not the merchant page, because the merchant page is all time while the amount
 * is for the window. A merchant standing in for its category (`limitToCategory`) is also limited to that
 * category, since only its spending there was counted.
 */
function merchantCandidate(merchant, amount, category, dateSearch, limitToCategory) {
  const search = `merchant:"${merchant.merchant}" ${dateSearch}`;
  const categoryPart = limitToCategory ? `cat=${encodeURIComponent(category)}&` : '';
  const href = `/activity?${categoryPart}q=${encodeURIComponent(search)}`;
  return { label: merchant.merchant, amount, kind: 'merchant', name: merchant.merchant, href, category, key: merchant.key };
}
