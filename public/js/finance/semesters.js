// Spending by semester: the school year, the way a student plans a budget. Each semester is worked out
// with the same sums as everywhere else (summarizeTransactions), so its numbers can be checked against
// the months it is made of. The "By semester" card on Insights and the Semesters choices on Compare are
// drawn from this.
//
// The semesters are fixed spans of whole calendar months:
//   Spring  January 1 – May 31
//   Summer  June 1 – July 31
//   Fall    August 1 – December 31
// Real term dates move a little every year (Fall classes start in late August, finals end mid-December),
// but whole months mean a semester's total is always exactly the sum of its months' totals elsewhere in
// the app (Overview, the year in review, Compare's months), with no purchase counted in one place and
// missed in another. August goes with Fall because that's when the move back, the deposits and the
// textbooks happen. Summer is its own short period ("Summer 2026"), never folded into Spring or Fall:
// a summer at home or an internship looks nothing like a semester on campus, and mixing it in would
// make the semester it joined look cheaper or dearer than it was.

import { roundToCents } from '../core/math.js';
import { daysWithData, referenceDate } from './spending.js';
import { summarizeTransactions } from './totals.js';

// The three seasons in the order they come in a calendar year, with their first and last day ("MM-DD").
const SEASONS = {
  spring: { name: 'Spring', firstDay: '01-01', lastDay: '05-31' },
  summer: { name: 'Summer', firstDay: '06-01', lastDay: '07-31' },
  fall: { name: 'Fall', firstDay: '08-01', lastDay: '12-31' },
};

// How a semester is written in the address bar: "fall-2026", "spring-2027", "summer-2026". Lower case,
// a hyphen, and a year of four plain digits (0-9 only: \d without the "u" flag matches no other digits).
const SEMESTER_KEY = /^(spring|summer|fall)-(\d{4})$/;

// Like Compare's months and ranges, only years written with four digits count, and the first of them is 1000.
const FIRST_YEAR = 1000;

/** The semester for a season and a year: semester('fall', 2026) → { key: 'fall-2026', season, year, label: 'Fall 2026', from, to }. */
function semester(season, year) {
  const { name, firstDay, lastDay } = SEASONS[season];
  const yearText = String(year).padStart(4, '0');
  return {
    key: `${season}-${year}`,
    season,
    year,
    label: `${name} ${year}`,
    from: `${yearText}-${firstDay}`,
    to: `${yearText}-${lastDay}`,
  };
}

/**
 * The semester a day falls in: semesterOf("2026-08-01") → Fall 2026, semesterOf("2026-07-31") → Summer 2026,
 * semesterOf("2027-01-01") → Spring 2027. See the top of this file for where each one starts and ends.
 */
export function semesterOf(isoDate) {
  const year = Number(isoDate.slice(0, 4));
  const month = Number(isoDate.slice(5, 7));
  if (month <= 5) return semester('spring', year);
  if (month <= 7) return semester('summer', year);
  return semester('fall', year);
}

/**
 * A semester from how it's written in the address bar, or null when the text isn't exactly one:
 * semesterFromKey("fall-2026") → Fall 2026; "Fall-2026", "fall-26", "winter-2026", "fall-0999" and
 * "fall-2026 " (with a space after it) → null.
 */
export function semesterFromKey(key) {
  const match = SEMESTER_KEY.exec(typeof key === 'string' ? key : '');
  if (!match) return null;
  const year = Number(match[2]);
  if (year < FIRST_YEAR) return null;
  return semester(match[1], year);
}

/**
 * The semester before this one in the school year: Fall 2026 comes after Spring 2026, Spring 2027 after
 * Fall 2026, and a summer is set against the Spring just before it. (Summer is never "the semester
 * before" anything: setting a semester against a summer at home says little.)
 */
export function previousSemester({ season, year }) {
  if (season === 'spring') return semester('fall', year - 1);
  return semester('spring', year); // fall and summer both look back to that year's Spring
}

/**
 * The semester a row's "compare" link sets it against, as a key, or null when there is none:
 *   1. the semester before it in the school year (previousSemester), when that one has transactions:
 *      Fall 2026 against Spring 2026, which is the comparison a student means;
 *   2. otherwise the nearest earlier semester that has any, summers included: a first Fall at college
 *      has no Spring before it, but the Summer before it still shows how much campus life costs, and
 *      a link to something says more than no link at all;
 *   3. otherwise null, when nothing earlier has any transactions (the very first semester).
 * `earlier` is the semesters with transactions that start before this one, newest first.
 */
function comparedWith(found, earlier, semestersByKey) {
  const schoolYearKey = previousSemester(found).key;
  if (semestersByKey.has(schoolYearKey)) return schoolYearKey;
  return earlier.length ? earlier[0].key : null;
}

/**
 * One row per semester that has any transaction (summers included), newest first:
 *   { key, season, year, label, from, to, totals, dayCount, spentPerDay, isCurrent, previousKey }
 *   totals       from summarizeTransactions, so one-time purchases are in `oneTime`, not `spent`
 *   dayCount     the days that count for "per day", by Compare's rule: days that have happened, from
 *                the first transaction on. So the semester under way is "so far".
 *   spentPerDay  regular spending (`spent`) over those days, or 0 when no days count yet
 *   isCurrent    true for the semester that today (referenceDate) is in
 *   previousKey  what its "compare" link sets it against (see comparedWith), or null when nothing
 *                earlier has any transactions
 */
export function semesterSummaries(database) {
  const today = referenceDate(database);

  // database.transactions is newest first, so the semesters are found newest first too.
  const semestersByKey = new Map();
  for (const transaction of database.transactions) {
    const found = semesterOf(transaction.date);
    if (!semestersByKey.has(found.key)) semestersByKey.set(found.key, found);
  }
  const semesters = [...semestersByKey.values()].sort((first, second) => (first.from < second.from ? 1 : -1));

  return semesters.map((found, index) => {
    const transactions = database.transactions.filter((transaction) => transaction.date >= found.from && transaction.date <= found.to);
    const totals = summarizeTransactions(database, transactions);
    const dayCount = daysWithData(database, found.from, found.to);
    const previousKey = comparedWith(found, semesters.slice(index + 1), semestersByKey);
    return {
      ...found,
      totals,
      dayCount,
      spentPerDay: dayCount ? roundToCents(totals.spent / dayCount) : 0,
      isCurrent: found.from <= today && today <= found.to,
      previousKey,
    };
  });
}
