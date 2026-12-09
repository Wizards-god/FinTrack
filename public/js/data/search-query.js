// The Activity search box: turns what you type ("coffee >5 -starbucks month:2026-09") into a list of
// conditions, and checks each transaction against them.
//
// ─── How to search ──────────────────────────────────────────────────────────────────────────────
//
// Everything is case-insensitive. Separate pieces with spaces; a transaction has to match every piece.
// Put a value in double quotes when it has spaces in it: "gas station", cat:"dining out".
//
//   coffee                 the word appears somewhere: merchant, bank text, note, category, receipt, account
//   "gas station"          the whole phrase appears
//   12.5                   a word made of digits also finds the amount: 12.5 and 12.50 both find $12.50
//
//   -coffee   -"gas station"   -cat:food
//                          a minus in front turns any piece around: leave out whatever it would find.
//                          (A minus in front of a number, like -12.50, is just part of the amount, the
//                          way the list shows it: −$12.50. Amounts are matched by size, sign ignored.)
//
//   >50  >=50  <20  <=20  =12.50
//                          the size of the amount, ignoring whether money went out or came in
//   10..50                 between $10 and $50, both included (50.. and ..50 leave one end open)
//
//   cat:food  category:food        the category or its group contains the text, so cat:food finds every
//                                  Food category (Dining Out, Groceries…) and cat:dining finds Dining Out
//   merchant:target  m:target      the merchant's name contains the text
//   acct:card  account:card        the account's name contains the text, or it is the account's exact id
//   type:spend  kind:spend         spend (refunds included, like the Spending dropdown), refund,
//                                  in (family or income), family, income, transfer, card (card payments),
//                                  tuition, invest, void (cancelled), onetime (one-time purchases, which
//                                  are not part of spend), housing (housing set apart from spending, so it is
//                                  not part of spend either; it finds nothing when the setting counts housing
//                                  as regular spending). type:spend -type:refund is charges only
//   is:flagged  is:pending  is:excluded  is:in  is:out
//                                  in = money arrived in the account, out = money left it
//   has:receipt  has:note  has:time
//
//   on:2026-09-05                  that day          (on:2026-09 means that whole month)
//   from:2026-09-01  to:2026-09-30 from / until a day, both included
//                                  (from:2026-09 means the 1st, to:2026-09 means the last day)
//   month:2026-09                  that month
//   day:mon … day:sun              that day of the week (day:monday works too)
//
// A split transaction (say, a wire that was part tuition, part Family Support) matches cat: and type:
// when any of its parts does.
//
// Anything that can't be read (an unknown filter like "colour:red", a date that doesn't exist, an
// amount like ">abc") becomes a "problem": a short message shown under the search box. That piece is
// skipped and the rest of the search still works. To search for text that looks like a filter, put it
// in quotes: "re:".
//
// ─── What parseSearch gives back ────────────────────────────────────────────────────────────────
//
// { terms, usesDates, problems }. Each term is one piece of the search:
//   { field, operator, negated, label, …the details for its field }
// field     what it looks at: 'text', 'amount', 'category', 'merchant', 'account', 'type', 'is', 'has',
//           'date' or 'weekday'
// operator  the filter's full name ('category', 'on', 'from'…), or '' for plain text and amounts
// label     a few words for people: 'over $50', 'in food', 'on Sep 5'

import { daysInMonth, formatMonthAndYear, formatMoney, formatShortDate, parseCalendarDate } from '../core/format.js';
import { accountName } from './records.js';

/** The short names you can type for each filter, and the filter they stand for. */
const OPERATOR_NAMES = {
  cat: 'category',
  category: 'category',
  merchant: 'merchant',
  m: 'merchant',
  acct: 'account',
  account: 'account',
  type: 'type',
  kind: 'type',
  is: 'is',
  has: 'has',
  on: 'on',
  from: 'from',
  to: 'to',
  month: 'month',
  day: 'day',
};

/** type: values, the transaction kinds each one finds (see finance/kinds.js), and how it reads. */
const TYPE_VALUES = {
  spend: { kinds: ['spend', 'refund'], label: 'spending' }, // refunds count as negative spending, as everywhere else (finance/kinds.js)
  refund: { kinds: ['refund'], label: 'refunds' },
  in: { kinds: ['family', 'income'], label: 'money in' },
  family: { kinds: ['family'], label: 'Family Support' },
  income: { kinds: ['income'], label: 'income' },
  transfer: { kinds: ['transfer'], label: 'transfers' },
  card: { kinds: ['card_payment'], label: 'card payments' },
  tuition: { kinds: ['tuition'], label: 'tuition' },
  invest: { kinds: ['invest'], label: 'invested' },
  void: { kinds: ['void'], label: 'cancelled' },
  onetime: { kinds: ['one_off'], label: 'one-time' }, // type:onetime or type:one-time (the hyphen is dropped below)
  housing: { kinds: ['housing'], label: 'housing' }, // only while housing is set apart (data/records.js)
};

/** is: values: a yes-or-no question about the transaction. */
const IS_CONDITIONS = {
  flagged: { label: 'flagged', test: (transaction) => Boolean(transaction.flag) },
  pending: { label: 'pending', test: (transaction) => transaction.status === 'pending' },
  excluded: { label: 'left out of totals', test: (transaction) => transaction.isExcluded },
  // The direction money moved in its own account, whatever the kind: a refund or a transfer in is "in" too.
  in: { label: 'incoming', test: (transaction) => transaction.amount > 0 },
  out: { label: 'outgoing', test: (transaction) => transaction.amount < 0 },
};

/** has: values. These read better as "with…" and "without…" than as "not with…". */
const HAS_CONDITIONS = {
  receipt: { label: 'with a receipt', negatedLabel: 'without a receipt', test: (transaction) => Boolean(transaction.receipt) },
  note: { label: 'with a note', negatedLabel: 'without a note', test: (transaction) => Boolean(transaction.note) },
  time: { label: 'with a time', negatedLabel: 'without a time', test: (transaction) => Boolean(transaction.time) },
};

/** Weekdays in the order Date.getDay() counts them: Sunday is 0. */
const WEEKDAY_NAMES = ['sunday', 'monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday'];
const SHORTEST_WEEKDAY_NAME = 3; // "mon", "tue"… Two letters would mix up Tuesday and Thursday.

/** A piece of the search that couldn't be read. Its message is shown to you under the search box. */
class SearchProblem extends Error {}

/* -------------------------------------------------------------------------- */
/* Reading the search box                                                     */
/* -------------------------------------------------------------------------- */

/**
 * Reads the search box into terms (see the top of this file).
 *
 * parseSearch('coffee >5 -is:pending')
 *   → { terms: [{ field: 'text', … }, { field: 'amount', … }, { field: 'is', negated: true, … }],
 *       usesDates: false, problems: [] }
 * parseSearch('cat: day:funday')
 *   → { terms: [], usesDates: false, problems: ['"cat:" needs something after it, like cat:food', …] }
 */
export function parseSearch(text) {
  const terms = [];
  const problems = [];

  for (const piece of splitIntoPieces(String(text || ''))) {
    try {
      const term = readPiece(piece);
      if (term) terms.push(term);
    } catch (error) {
      if (!(error instanceof SearchProblem)) throw error;
      problems.push(error.message);
    }
  }

  if (datesCannotOverlap(terms)) problems.push('Those dates don’t overlap, so nothing can match.');

  return {
    terms,
    usesDates: terms.some((term) => term.field === 'date'),
    problems,
  };
}

/**
 * Splits the search box at spaces, keeping anything inside double quotes together:
 * 'cat:"dining out" -"gas station" >20' → ['cat:"dining out"', '-"gas station"', '>20'].
 * The quotes stay on the piece so readPiece can tell a quoted phrase from a filter.
 * A quote that's never closed runs to the end, since you may still be typing it.
 */
function splitIntoPieces(text) {
  const pieces = [];
  let currentPiece = '';
  let insideQuotes = false;

  for (const character of text) {
    if (character === '"') insideQuotes = !insideQuotes;

    const endsThePiece = /\s/.test(character) && !insideQuotes;
    if (endsThePiece) {
      if (currentPiece) pieces.push(currentPiece);
      currentPiece = '';
    } else {
      currentPiece += character;
    }
  }
  if (currentPiece) pieces.push(currentPiece);

  return pieces;
}

/** Turns one piece of the search into a term, or null when there's nothing in it to search for. */
function readPiece(piece) {
  // A minus on its own is someone about to type "-something" (or "-$" about to be "-$12"). Nothing to search for yet.
  if (piece === '-' || piece === '-$') return null;

  let body = piece;
  let negated = false;

  // "-coffee" means "without coffee". But "-12.50" is an amount, written the way the list shows it.
  // Only when the whole piece is an amount, though: "-7eleven" still means "without 7-Eleven".
  const startsWithMinus = body.startsWith('-') && body.length > 1;
  const minusIsPartOfAnAmount = /^-\$?(\d[\d,]*(\.\d*)?|\.\d+)$/.test(body);
  if (startsWithMinus && minusIsPartOfAnAmount) {
    body = body.slice(1);
  } else if (startsWithMinus) {
    negated = true;
    body = body.slice(1);
  }

  const term = readBody(body);
  if (!term) return null;
  return { operator: '', negated, ...term };
}

/** Works out what kind of piece this is (phrase, amount, filter or plain word) and reads it. */
function readBody(body) {
  // Anything in quotes is text to look for, even if it looks like a filter or an amount.
  if (body.startsWith('"')) return readText(withoutQuotes(body), { wasQuoted: true });

  if (/^(>=|<=|>|<|=)/.test(body)) return readAmountComparison(body);
  if (/^[\d$,.]*\.\.[\d$,.]*$/.test(body)) return readAmountRange(body);

  // A filter is letters followed by a colon: "cat:food". "12:30" doesn't count, it starts with digits.
  const filterMatch = /^([a-z]+):(.*)$/i.exec(body);
  if (filterMatch) return readFilter(filterMatch[1].toLowerCase(), withoutQuotes(filterMatch[2]), body);

  return readText(withoutQuotes(body), { wasQuoted: false });
}

function withoutQuotes(text) {
  return text.replaceAll('"', '');
}

/* -------------------------------------------------------------------------- */
/* Words, phrases and amounts                                                 */
/* -------------------------------------------------------------------------- */

function readText(text, { wasQuoted }) {
  const trimmed = text.trim();
  if (!trimmed) return null;
  return { field: 'text', value: trimmed.toLowerCase(), label: wasQuoted ? `"${trimmed}"` : trimmed };
}

/**
 * ">50", ">=50", "<20", "<=20", "=12.50". Every comparison is stored as the smallest and largest
 * amount allowed, in whole cents, so ">50" becomes 5001 cents and up: $50.00 itself isn't over $50.
 */
function readAmountComparison(body) {
  const [, comparison, amountText] = /^(>=|<=|>|<|=)(.*)$/.exec(body);
  const cents = readCents(amountText);
  if (cents === null) throw new SearchProblem(`Couldn’t read the amount in "${body}". Write it like >50 or <=12.50`);

  const amount = shortMoney(cents);
  switch (comparison) {
    case '>':
      return { field: 'amount', minimumCents: cents + 1, maximumCents: Infinity, label: `over ${amount}` };
    case '>=':
      return { field: 'amount', minimumCents: cents, maximumCents: Infinity, label: `${amount} or more` };
    case '<':
      return { field: 'amount', minimumCents: 0, maximumCents: cents - 1, label: `under ${amount}` };
    case '<=':
      return { field: 'amount', minimumCents: 0, maximumCents: cents, label: `${amount} or less` };
    default: // '='
      return { field: 'amount', minimumCents: cents, maximumCents: cents, label: `exactly ${amount}` };
  }
}

/** "10..50" (both ends included), "50.." (50 or more), "..50" (50 or less). Backwards ranges are flipped. */
function readAmountRange(body) {
  const ends = body.split('..');
  const [lowText, highText] = ends;
  const cantRead = new SearchProblem(`Couldn’t read the amounts in "${body}". Write a range like 10..50`);
  if (ends.length !== 2 || (!lowText && !highText)) throw cantRead;

  let low = lowText ? readCents(lowText) : 0;
  let high = highText ? readCents(highText) : Infinity;
  if (low === null || high === null) throw cantRead;
  if (low > high) [low, high] = [high, low];

  let label;
  if (high === Infinity) label = `${shortMoney(low)} or more`;
  else if (!lowText) label = `${shortMoney(high)} or less`;
  else label = `${shortMoney(low)} to ${shortMoney(high)}`;

  return { field: 'amount', minimumCents: low, maximumCents: high, label };
}

/** "12.50", "$12.5", "1,200" → whole cents (1250, 1250, 120000). Anything else → null. */
function readCents(text) {
  const digits = text.replace(/[$,]/g, '');
  const looksLikeANumber = /^(\d+\.?\d*|\.\d+)$/.test(digits);
  if (!looksLikeANumber) return null;
  return Math.round(Number(digits) * 100);
}

/** 5000 cents → "$50", 1250 → "$12.50". Whole dollars don't need ".00" in a short label. */
function shortMoney(cents) {
  return formatMoney(cents / 100).replace(/\.00$/, '');
}

/* -------------------------------------------------------------------------- */
/* Filters ("cat:food", "on:2026-09-05" …)                                     */
/* -------------------------------------------------------------------------- */

/**
 * Reads one filter. `name` is what you typed before the colon (lower-cased), `value` what came
 * after it without quotes, and `body` the whole piece, for messages.
 */
function readFilter(name, value, body) {
  const operator = lookUp(OPERATOR_NAMES, name);
  if (!operator) throw new SearchProblem(`"${name}:" isn’t a search filter. To look for the text itself, put it in "quotes"`);

  const trimmedValue = value.trim();
  if (!trimmedValue) throw new SearchProblem(`"${name}:" needs something after it, like ${exampleFor(operator)}`);

  const lowerValue = trimmedValue.toLowerCase();
  const term = readFilterValue(operator, trimmedValue, lowerValue, body);
  return { operator, ...term };
}

/** A short example of each filter, for the "needs something after it" message. */
function exampleFor(operator) {
  const examples = {
    category: 'cat:food',
    merchant: 'merchant:target',
    account: 'acct:card',
    type: 'type:spend',
    is: 'is:flagged',
    has: 'has:receipt',
    on: 'on:2026-09-05',
    from: 'from:2026-09-01',
    to: 'to:2026-09-30',
    month: 'month:2026-09',
    day: 'day:mon',
  };
  return examples[operator];
}

/** The details for each filter. `value` keeps your capitals for the label; `lowerValue` is for matching. */
function readFilterValue(operator, value, lowerValue, body) {
  switch (operator) {
    case 'category':
      return { field: 'category', value: lowerValue, label: `in ${value}` };

    case 'merchant':
      return { field: 'merchant', value: lowerValue, label: `at ${value}` };

    case 'account':
      return { field: 'account', value: lowerValue, label: `${value} account` };

    case 'type':
      return readType(lowerValue);

    case 'is':
      return readCondition('is', IS_CONDITIONS, lowerValue);

    case 'has':
      return readCondition('has', HAS_CONDITIONS, lowerValue);

    case 'on':
    case 'from':
    case 'to':
    case 'month':
      return readDateFilter(operator, lowerValue, body);

    default: // 'day'
      return readWeekday(lowerValue);
  }
}

function readType(value) {
  // "type:refunds" and "type:transfers" read naturally too, so a plural is fine.
  const typeName = lookUp(TYPE_VALUES, value) ? value : value.replace(/s$/, '').replace(/[-_ ]/g, '');
  const type = lookUp(TYPE_VALUES, typeName);
  if (!type) {
    throw new SearchProblem(`"type:${value}" isn’t a type. Try spend, refund, in, family, income, transfer, card, tuition, invest, void, onetime or housing`);
  }
  return { field: 'type', kinds: type.kinds, label: type.label };
}

/** is: and has: work the same way: look the value up in a table of yes-or-no questions. */
function readCondition(operator, conditions, value) {
  const condition = lookUp(conditions, value);
  if (!condition) {
    const choices = Object.keys(conditions);
    const choicesText = `${choices.slice(0, -1).join(', ')} or ${choices[choices.length - 1]}`;
    throw new SearchProblem(`"${operator}:${value}" isn’t something it can check. Try ${choicesText}`);
  }
  return { field: operator, condition: value, label: condition.label, negatedLabel: condition.negatedLabel };
}

function readWeekday(value) {
  const weekday = WEEKDAY_NAMES.findIndex((fullName) => value.length >= SHORTEST_WEEKDAY_NAME
    && (fullName.startsWith(value) || value === `${fullName}s`));
  if (weekday === -1) throw new SearchProblem(`"day:${value}" isn’t a day of the week. Try day:mon … day:sun`);

  const dayName = WEEKDAY_NAMES[weekday];
  return { field: 'weekday', weekday, label: `on ${dayName.charAt(0).toUpperCase()}${dayName.slice(1)}s` };
}

/**
 * on:, from:, to: and month:. Each becomes a range of calendar days, { from, to }, where an
 * empty end means "no limit". Calendar days are strings like "2026-09-05", which compare
 * correctly as plain text, so no Date objects are needed.
 */
function readDateFilter(operator, value, body) {
  const dates = readDayOrMonth(value);
  if (!dates) throw new SearchProblem(`Couldn’t read the date in "${body}". Write it like 2026-09-05, or 2026-09 for a month`);

  if (operator === 'month' && !dates.month) {
    throw new SearchProblem(`"${body}" needs a month, like month:2026-09`);
  }

  // A whole month reads better as "in September 2026" than as a range of days.
  const wholeMonthLabel = dates.month ? `in ${formatMonthAndYear(dates.month)}` : '';

  switch (operator) {
    case 'from':
      return { field: 'date', from: dates.firstDay, to: '', label: `from ${formatShortDate(dates.firstDay)}` };
    case 'to':
      return { field: 'date', from: '', to: dates.lastDay, label: `until ${formatShortDate(dates.lastDay)}` };
    default: // 'on' and 'month'
      return { field: 'date', from: dates.firstDay, to: dates.lastDay, label: wholeMonthLabel || `on ${formatShortDate(dates.firstDay)}` };
  }
}

/**
 * Reads a day or a whole month, and gives the first and last day it covers:
 *   "2026-09-05" → { firstDay: "2026-09-05", lastDay: "2026-09-05", month: '' }
 *   "2026-09"    → { firstDay: "2026-09-01", lastDay: "2026-09-30", month: "2026-09" }
 * Single digits are fine ("2026-9-5"). A date that doesn't exist (2026-02-30, 2026-13) gives null.
 */
function readDayOrMonth(text) {
  const match = /^(\d{4})-(\d{1,2})(?:-(\d{1,2}))?$/.exec(text);
  if (!match) return null;

  const [, year, monthNumber, dayNumber] = match;
  if (Number(monthNumber) < 1 || Number(monthNumber) > 12) return null;

  const month = `${year}-${monthNumber.padStart(2, '0')}`;
  const lastDayNumber = daysInMonth(month);

  if (dayNumber === undefined) {
    return { firstDay: `${month}-01`, lastDay: `${month}-${lastDayNumber}`, month };
  }

  if (Number(dayNumber) < 1 || Number(dayNumber) > lastDayNumber) return null;
  const day = `${month}-${dayNumber.padStart(2, '0')}`;
  return { firstDay: day, lastDay: day, month: '' };
}

/**
 * True when the date filters can't all be met at once, like from:2026-10-01 to:2026-09-01.
 * Only filters without a minus count: "-on:2026-09-05" leaves a day out rather than picking one.
 */
function datesCannotOverlap(terms) {
  let latestStart = '';
  let earliestEnd = '';

  for (const term of terms) {
    if (term.field !== 'date' || term.negated) continue;
    if (term.from && term.from > latestStart) latestStart = term.from;
    if (term.to && (!earliestEnd || term.to < earliestEnd)) earliestEnd = term.to;
  }

  return Boolean(latestStart && earliestEnd && latestStart > earliestEnd);
}

/* -------------------------------------------------------------------------- */
/* Checking a transaction                                                     */
/* -------------------------------------------------------------------------- */

/**
 * True when the transaction matches every term of the search. An empty search matches everything.
 *
 * const search = parseSearch('cat:food >20');
 * database.transactions.filter((transaction) => matchesSearch(transaction, search, database));
 */
export function matchesSearch(transaction, parsedSearch, database) {
  for (const term of parsedSearch.terms) {
    // A term with a minus keeps exactly what the term on its own would drop, and drops what it would keep.
    const termMatches = matchesTerm(transaction, term, database);
    if (termMatches === term.negated) return false;
  }
  return true;
}

function matchesTerm(transaction, term, database) {
  switch (term.field) {
    case 'text':
      return matchesText(transaction, term.value);

    case 'amount': {
      const cents = Math.round(Math.abs(transaction.amount) * 100);
      return cents >= term.minimumCents && cents <= term.maximumCents;
    }

    case 'category':
      return matchesCategory(transaction, term.value, database);

    case 'merchant':
      return String(transaction.merchant).toLowerCase().includes(term.value);

    case 'account': {
      const nameOfAccount = accountName(database, transaction.accountId).toLowerCase();
      return nameOfAccount.includes(term.value) || transaction.accountId.toLowerCase() === term.value;
    }

    case 'type':
      return transaction.parts.some((part) => term.kinds.includes(part.kind));

    case 'is':
      return IS_CONDITIONS[term.condition].test(transaction);

    case 'has':
      return HAS_CONDITIONS[term.condition].test(transaction);

    case 'date':
      return (!term.from || transaction.date >= term.from) && (!term.to || transaction.date <= term.to);

    case 'weekday':
      return weekdayOf(transaction.date) === term.weekday;

    default:
      return true;
  }
}

/**
 * A word or phrase appears in the transaction's text (merchant, bank text, note, category,
 * receipt, account; see searchText in records.js). A word made of digits can also be the
 * amount: "12.5" and "12.50" both find $12.50, and "$1,200" finds $1,200.00.
 */
function matchesText(transaction, value) {
  if (transaction.searchText.includes(value)) return true;

  const digits = value.replace(/^[+−]/, '').replace(/[$,]/g, ''); // "−$1,200.00" → "1200.00"
  const looksLikeAnAmount = /^[\d.]+$/.test(digits) && /\d/.test(digits);
  if (!looksLikeAnAmount) return false;

  const size = Math.abs(transaction.amount);
  return String(size).includes(digits) || size.toFixed(2).includes(digits);
}

/** The category, or its group, contains the text. For a split, any part's category will do. */
function matchesCategory(transaction, value, database) {
  const categoryNames = [transaction.category, ...transaction.parts.map((part) => part.category)];

  for (const categoryName of categoryNames) {
    const group = database.categories.get(categoryName)?.group || transaction.group;
    if (String(categoryName).toLowerCase().includes(value)) return true;
    if (String(group).toLowerCase().includes(value)) return true;
  }
  return false;
}

/** "2026-09-05" → 6 (Saturday). Sunday is 0, as in JavaScript's getDay(). */
function weekdayOf(isoDate) {
  return parseCalendarDate(isoDate).getDay();
}

/**
 * The entry for `key` in one of the tables above, or undefined. Only the table's own entries count:
 * a plain table[key] would also find what every object inherits, so "type:constructor" would match.
 */
function lookUp(table, key) {
  return Object.hasOwn(table, key) ? table[key] : undefined;
}

/* -------------------------------------------------------------------------- */
/* Describing a search                                                        */
/* -------------------------------------------------------------------------- */

/**
 * A short description of the search, one phrase per term, for a saved search's name:
 * describeSearch(parseSearch('cat:food >20 -starbucks month:2026-09'))
 *   → "In food · over $20 · not starbucks · in September 2026"
 * An empty search gives ''.
 */
export function describeSearch(parsedSearch) {
  const phrases = parsedSearch.terms.map(describeTerm);
  const description = phrases.join(' · ');
  return description.charAt(0).toUpperCase() + description.slice(1);
}

/** One term in a few words: "over $50", "not flagged", "without a receipt". */
function describeTerm(term) {
  if (!term.negated) return term.label;
  return term.negatedLabel || `not ${term.label}`;
}
