// Ask your money: answers questions typed in plain English ("how much did I spend on Uber in March vs April?")
// from the numbers already in the app. It runs entirely on this device, with patterns and the app's own
// sums. No AI service, nothing is sent anywhere.
//
// The rule that matters most: it must never answer a different question than the one asked.
// So when a word isn't understood, it says what it couldn't place instead of quietly answering the rest,
// and every answer lists exactly what it understood (an intent, a subject, a period), so a wrong reading
// is easy to spot.
//
// How a question is read, in order:
//   1. normalizeText      lower-case it, drop punctuation, so "May’s Bakery?" becomes "mays bakery"
//   2. protectNames       set aside the names of merchants and categories, so a merchant called
//                         "May’s Bakery" or "Top Shop" isn't mistaken for a month or for the word "top"
//   3. extractPeriods     find "last month", "in March", "since Sep 5", "between March and May", "this semester"...
//   4. extractWeekdays    find "on weekends", "on Saturdays"
//   5. detectIntent       decide what is being asked: a total, a comparison, a count, an average...
//   6. leftover words     whatever remains (after small filler words like "the" and "did") is the SUBJECT:
//                         a category, a merchant, or a word in a note. If it can't be found, we say so.
// Then answerQuestion works out the numbers, using the same sums as the rest of the app.
//
// Exports:
//   parseQuestion(text, database, { today })           what was understood (no numbers yet)
//   answerQuestion(text, database, { today, budgets }) the answer, or why there isn't one
//   exampleQuestions(database, { today })              six questions built from this person's own data
//
// Every answerQuestion result has a `status`:
//   'answered'       { intent, headline, understood, rows, transactionIds, matchCount, activityHref, note }
//   'no-match'       { message, suggestions }   a word in the question matches nothing in the history
//   'not-understood' { message, suggestions }   it can't tell what is being asked
//   'no-data'        { message }                the period is outside the history, so $0 would be a lie
// `suggestions` are [{ label, question }]; the page turns each into a link to /ask?q=<question>.

import {
  addDays, addMonths, countOf, daysBetween, daysInMonth, formatDateRange, formatDateWithYear, formatMoney,
  formatMonthAndYear, formatMonthName, formatShortDate, lastDayOfMonth, parseCalendarDate, pluralWord,
} from '../core/format.js';
import { median, roundToCents, sumBy } from '../core/math.js';
import { matchesSearch, parseSearch } from '../data/search-query.js';
import { budgetProgress } from './budgets.js';
import { compareHref, percentChange } from './compare.js';
import { isHousingKind, isSpendingKind, ONE_TIME_KIND } from './kinds.js';
import { merchantHref } from './merchants.js';
import { findRecurring } from './recurring.js';
import { spendableMoney } from './spendable.js';
import { previousSemester, semesterFromKey, semesterOf } from './semesters.js';
import { setApartPhrase } from './set-apart.js';
import { firstTransactionDate, hasOneTimePart, merchantKey, oneTimeIn, referenceDate, spendingByMerchant } from './spending.js';
import { summarizeTransactions } from './totals.js';

/* -------------------------------------------------------------------------- */
/* Settings and word lists                                                    */
/* -------------------------------------------------------------------------- */

const MAX_QUESTION_LENGTH = 200; // the question box allows this many characters
const DEFAULT_TOP_ROWS = 5; // "top merchants" lists five...
const MOST_TOP_ROWS = 10; // ...or as many as you ask for ("top 8"), up to this
const BIGGEST_PURCHASES_LISTED = 3; // "biggest purchase" shows the winner and two runners-up
const SUBSCRIPTION_ROWS_LISTED = 8;
const MOST_SUGGESTIONS = 3; // "did you mean" offers at most this many
const SHORTEST_WORD_TO_CORRECT = 3; // words shorter than this aren't corrected ("ab" could be anything)
const MOST_MERCHANT_NAMES_IN_A_CHIP = 3; // "at Uber, Lyft and Via and 2 more"
const LONGEST_NAME_PHRASE_TO_PROTECT = 6; // merchant names longer than this many words aren't split into pieces
const MOST_DAYS_IN_A_WEEK = 7;
const FIRST_YEAR_ALLOWED = 1900; // a four-digit number counts as a year only between these
const LAST_YEAR_ALLOWED = 2099;

// The words for a season in a question, and the season each one means (finance/semesters.js). "autumn"
// is fall: a semester's key is still "fall-2026", never "autumn-2026".
const SEASON_KEYS = { fall: 'fall', autumn: 'fall', spring: 'spring', summer: 'summer' };
const SEASON_PATTERN = Object.keys(SEASON_KEYS).join('|');
const MOST_UNITS_BACK = 1000; // "last 5000 days" is a typo, not a question

/** Words that carry no meaning of their own. They are dropped before we look for the subject. */
const FILLER_WORDS = new Set([
  'a', 'an', 'the', 'i', 'me', 'my', 'mine', 'we', 'our', 'us', 'you', 'your', 'ive', 'im', 'id', 'ill', 'weve',
  'did', 'didnt', 'do', 'does', 'dont', 'doesnt', 'done', 'doing', 'have', 'has', 'had', 'havent', 'having', 'am', 'is', 'isnt',
  'are', 'arent', 'was', 'wasnt', 'were', 'be', 'been', 'being', 'to', 'of', 'for', 'on', 'at', 'in', 'from', 'with', 'by',
  'during', 'about', 'over', 'all', 'any', 'please', 'pls', 'hey', 'hi', 'hello', 'ok', 'okay', 'thanks', 'thank', 'can',
  'could', 'would', 'will', 'should', 'may', 'might', 'tell', 'give', 'what', 'whats', 'which', 'how', 'hows', 'much', 'many',
  'there', 'that', 'thats', 'this', 'these', 'those', 'it', 'its', 'so', 'far', 'just', 'also', 'ever', 'then', 'up', 'now',
  'right', 'currently', 'total', 'altogether', 'overall', 'spend', 'spent', 'spending', 'spends', 'pay', 'paid', 'paying',
  'pays', 'buy', 'bought', 'buying', 'buys', 'purchase', 'purchases', 'purchased', 'go', 'went', 'going', 'gone', 'goes',
  'get', 'got', 'order', 'ordered', 'orders', 'visit', 'visits', 'visited', 'times', 'time', 'money', 'dollars', 'bucks',
  'thing', 'things', 'stuff', 'expense', 'expenses', 'cost', 'costs', 'charge', 'charges', 'payment', 'payments',
  'transaction', 'transactions', 'per', 'each', 'every', 'who', 'why', 'still', 'again',
  'let', 'lets', 'see', 'look', 'find', 'check', 'between', 'ago', 'wheres', 'put', 'into',
]);

/** A word that can close a subject without changing it: "grocery bill" asks about groceries. */
const TRAILING_NOUNS = new Set(['bill', 'bills']);

/** Words that join two subjects ("coffee and dining out") or set them against each other ("coffee vs tea"). */
const JOINING_WORDS_WHEN_ADDING = new Set(['and', 'or', 'plus']);
const JOINING_WORDS_WHEN_COMPARING = new Set(['and', 'or', 'plus', 'vs', 'versus', 'against', 'than']);

/**
 * Words with a job in a question. A merchant called "Top Shop" or "May’s Bakery" must not have these read
 * as part of the question, and a one-word merchant that IS one of these (a shop called "Total") can't be
 * told apart from the question word, so it isn't set aside.
 * "last" and "first" are here so that "Last Call Bar" is protected as a name; "when" and "where" are here
 * (and not in FILLER_WORDS) because they change the question: "when did I go to Uber" is not a total.
 */
const QUESTION_WORDS = [
  'top', 'biggest', 'largest', 'average', 'typical', 'budget', 'left', 'count', 'invest', 'invested', 'save', 'saved',
  'net', 'income', 'week', 'weeks', 'day', 'days', 'month', 'months', 'year', 'years', 'today', 'yesterday', 'since',
  'vs', 'versus', 'more', 'less', 'balance', 'subscription', 'subscriptions', 'recurring', 'weekend', 'weekends',
  'weekday', 'weekdays', 'and', 'or', 'than', 'show', 'list', 'compare', 'most', 'least', 'recent', 'latest', 'next',
  'last', 'first', 'when', 'where',
];

/** What each month is called when typed, mapped to its number. */
const MONTH_NUMBERS = {
  january: 1, jan: 1, february: 2, feb: 2, march: 3, mar: 3, april: 4, apr: 4, may: 5, june: 6, jun: 6, july: 7, jul: 7,
  august: 8, aug: 8, september: 9, sept: 9, sep: 9, october: 10, oct: 10, november: 11, nov: 11, december: 12, dec: 12,
};
// The month names as one pattern, longest first so "march" is tried before "mar".
const MONTH_PATTERN = Object.keys(MONTH_NUMBERS).sort((a, b) => b.length - a.length).join('|');

/** Weekday names in the order Date.getDay() counts them: Sunday is 0. */
const WEEKDAY_NAMES = ['sunday', 'monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday'];
const WEEKEND_DAYS = [0, 6];
const WEEKDAY_DAYS = [1, 2, 3, 4, 5];

/** Small number words, so "last two weeks" works as well as "last 2 weeks". */
const NUMBER_WORDS = {
  one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10, eleven: 11, twelve: 12,
  a: 1, an: 1, couple: 2,
};

/**
 * Everyday words for a category, and the category they mean. Only used when the category exists.
 * A merchant with exactly that name wins over the alias (a café really called "Coffee").
 */
const CATEGORY_ALIASES = {
  'eating out': 'Dining Out', 'eat out': 'Dining Out', 'ate out': 'Dining Out', restaurants: 'Dining Out', restaurant: 'Dining Out', dining: 'Dining Out', takeout: 'Dining Out',
  'take out': 'Dining Out', 'fast food': 'Dining Out',
  coffee: 'Coffee & Snacks', snacks: 'Coffee & Snacks', snack: 'Coffee & Snacks', cafe: 'Coffee & Snacks',
  rent: 'Housing', laundry: 'Housing',
  movies: 'Entertainment', movie: 'Entertainment', games: 'Entertainment', concerts: 'Entertainment',
  clothes: 'Clothing', clothing: 'Clothing', shoes: 'Clothing',
  gas: 'Transport', rides: 'Transport', ride: 'Transport', bus: 'Transport', transit: 'Transport', fuel: 'Transport',
  flights: 'Travel', flight: 'Travel', hotel: 'Travel', hotels: 'Travel', trips: 'Travel',
  groceries: 'Groceries', grocery: 'Groceries', gym: 'Health & Fitness', pharmacy: 'Health & Fitness', medicine: 'Health & Fitness',
  books: 'Education', textbooks: 'Education', school: 'Education',
  subscriptions: 'Bills & Subscriptions', bills: 'Bills & Subscriptions', bill: 'Bills & Subscriptions',
  family: 'Family Support', interest: 'Interest', bonus: 'Bonuses & Rewards', bonuses: 'Bonuses & Rewards', rewards: 'Bonuses & Rewards',
  paybacks: 'Paybacks',
};

/** Words that mean "everything" when they are the whole subject. */
const WHOLE_SPENDING_WORDS = new Set(['spending', 'everything', 'anything', 'all']);

const INTENT_LABELS = {
  total: 'Spending',
  compare: 'Comparing spending',
  count: 'Number of purchases',
  average: 'Average spending',
  biggest: 'Biggest purchase',
  top: 'Top spending',
  last: 'Latest purchase',
  moneyIn: 'Money in',
  oneTime: 'One-time purchases',
  invested: 'Money invested',
  saved: 'Money in minus spending',
  spendable: 'What you can spend',
  budget: 'Budget',
  subscriptions: 'Subscriptions and regular bills',
  show: 'List of transactions',
};

/** Questions about spending that can be narrowed to a subject (a category, a merchant, a word in a note). */
const INTENTS_WITH_SUBJECTS = new Set(['total', 'compare', 'count', 'average', 'biggest', 'top', 'last', 'show', 'budget', 'moneyIn']);
/** Questions that can be narrowed to some days of the week. */
const INTENTS_WITH_WEEKDAYS = new Set(['total', 'compare', 'count', 'average', 'biggest', 'top', 'last', 'show']);

const OPEN_QUOTE = '‘'; // ‘
const CLOSE_QUOTE = '’'; // ’
const quoted = (text) => `${OPEN_QUOTE}${text}${CLOSE_QUOTE}`;

/* -------------------------------------------------------------------------- */
/* Reading words                                                              */
/* -------------------------------------------------------------------------- */

/**
 * Lower-cases the text and keeps only letters and digits, so the same name always reads the same:
 * normalizeText("May’s Bakery?") → "mays bakery". A "-" or "." between digits stays, which keeps
 * dates ("2026-10-05") and decimals together. "&" becomes the word "and", so "Coffee & Snacks" and
 * "coffee and snacks" are the same thing. Accents are dropped ("Café" → "cafe"). A "$" stays, so "$2000" is never mistaken for the year 2000.
 */
export function normalizeText(text) {
  let cleaned = String(text ?? '').toLowerCase();
  // Strip accents: "é" is split into "e" plus a combining mark (U+0300 to U+036F) and the mark is dropped,
  // so "cafe rio" finds "Café Rio" and "muller" finds "Müller Drogerie".
  cleaned = cleaned.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
  cleaned = cleaned.replace(/[‘’´`']/g, ''); // May’s → mays, what’s → whats
  cleaned = cleaned.replace(/&/g, ' and ');
  cleaned = cleaned.replace(/(\d),\s*(\d{4})\b/g, '$1 $2'); // "Oct 5, 2026" → "oct 5 2026"
  cleaned = cleaned.replace(/(\d),(\d{3})\b/g, '$1$2'); // "1,200" → "1200"
  cleaned = cleaned.replace(/,/g, ' and '); // "coffee, tea" → "coffee and tea"
  cleaned = cleaned.replace(/[^a-z0-9\-.$%]/g, ' ');
  cleaned = cleaned.replace(/(?<!\d)\.|\.(?!\d)/g, ' '); // a dot only counts between digits
  cleaned = cleaned.replace(/(?<!\d)-|-(?!\d)/g, ' '); // and so does a hyphen
  return cleaned.replace(/\s+/g, ' ').trim();
}

/** "restaurants" → "restaurant", "groceries" → "grocery": so singular and plural words match each other. */
function singular(word) {
  if (word.length > 4 && word.endsWith('ies')) return `${word.slice(0, -3)}y`;
  if (word.length > 3 && word.endsWith('s') && !word.endsWith('ss')) return word.slice(0, -1);
  return word;
}

/** The words of a text, normalized: "Uber Eats" → ["uber", "eats"]. */
function wordsOf(text) {
  const normalized = normalizeText(text);
  return normalized ? normalized.split(' ') : [];
}

/** Words ready to be compared: singular, and without "and" (so "Coffee & Snacks" equals "coffee snacks"). */
function comparableWords(words) {
  return words.filter((word) => word !== 'and').map(singular);
}

/** True when `needle` appears in `haystack` as a run of neighbouring words. */
function containsWordRun(haystack, needle) {
  if (!needle.length || needle.length > haystack.length) return false;
  for (let start = 0; start + needle.length <= haystack.length; start++) {
    if (needle.every((word, offset) => haystack[start + offset] === word)) return true;
  }
  return false;
}

function sameWords(first, second) {
  return first.length === second.length && first.every((word, index) => word === second[index]);
}

function escapeForPattern(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

/** "Uber" and "Uber Eats" → "Uber and Uber Eats"; three or more → "A, B and C". */
function joinWithAnd(names) {
  if (names.length <= 1) return names.join('');
  return `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`;
}

const capitalize = (text) => text.charAt(0).toUpperCase() + text.slice(1);

/**
 * How different two words are: the number of letters to add, remove or change to turn one into the other.
 * Swapping two neighbouring letters ("shpo" for "shop") counts as one change, because it's a common typo.
 */
function editDistance(first, second) {
  const table = Array.from({ length: first.length + 1 }, (_, row) => [row]);
  for (let column = 1; column <= second.length; column++) table[0][column] = column;

  for (let row = 1; row <= first.length; row++) {
    for (let column = 1; column <= second.length; column++) {
      const cost = first[row - 1] === second[column - 1] ? 0 : 1;
      table[row][column] = Math.min(table[row - 1][column] + 1, table[row][column - 1] + 1, table[row - 1][column - 1] + cost);
      const isSwap = row > 1 && column > 1 && first[row - 1] === second[column - 2] && first[row - 2] === second[column - 1];
      if (isSwap) table[row][column] = Math.min(table[row][column], table[row - 2][column - 2] + 1);
    }
  }
  return table[first.length][second.length];
}

/* -------------------------------------------------------------------------- */
/* What this person's data contains: merchants, categories, groups            */
/* -------------------------------------------------------------------------- */

const catalogCache = new WeakMap();

/**
 * Everything a question could name, worked out once per database:
 *   merchants    [{ key, name, words }] every place with spending, newest spelling of its name
 *   categories   [{ name, kind, group, words }] every category
 *   groups       Map(group name → { name, categoryNames, words }) the groups that hold spending categories
 *   aliases      Map(words joined by a space → category name) everyday words for a category (coffee → Coffee & Snacks)
 *   partNames    Map(word → category name) one half of a name like "Health & Fitness": "fitness"
 *   protectedPhrases   names to set aside before reading the question (see protectNames)
 */
function catalogFor(database) {
  if (catalogCache.has(database)) return catalogCache.get(database);

  // Merchants: every place that ever added to spending (a landlord's housing payments count: you can ask about
  // them by name). The newest transaction comes first, so its spelling wins.
  const merchants = new Map();
  for (const transaction of database.transactions) {
    if (!transaction.parts.some((part) => isSpendingKind(part.kind) || isHousingKind(part.kind))) continue;
    const key = merchantKey(transaction.merchant);
    if (!key || merchants.has(key)) continue;
    merchants.set(key, { key, name: transaction.merchant, words: wordsOf(transaction.merchant) });
  }

  const categories = [...database.categories.values()].map((category) => ({
    name: category.name, kind: category.kind, group: category.group || 'Other', words: wordsOf(category.name),
  }));

  const groups = new Map();
  for (const category of categories) {
    if (category.kind !== 'spend') continue;
    if (!groups.has(category.group)) groups.set(category.group, { name: category.group, categoryNames: [], words: wordsOf(category.group) });
    groups.get(category.group).categoryNames.push(category.name);
  }

  const categoryNames = new Set(categories.map((category) => category.name));
  const aliases = new Map();
  for (const [phrase, categoryName] of Object.entries(CATEGORY_ALIASES)) {
    if (categoryNames.has(categoryName)) aliases.set(comparableWords(wordsOf(phrase)).join(' '), categoryName);
  }

  // "Health & Fitness" can also be asked about as "fitness"; but only when no other category claims that word.
  const partOwners = new Map();
  for (const category of categories) {
    if (!category.name.includes('&')) continue;
    for (const part of category.name.split('&')) {
      const partWords = comparableWords(wordsOf(part));
      const partKey = partWords.join(' ');
      if (!partKey) continue;
      partOwners.set(partKey, partOwners.has(partKey) ? null : category.name);
    }
  }
  const partNames = new Map([...partOwners].filter(([, owner]) => owner));

  const catalog = { merchants: [...merchants.values()], categories, groups, aliases, partNames };
  catalog.protectedPhrases = phrasesToProtect(catalog);
  catalogCache.set(database, catalog);
  return catalog;
}

const RESERVED_WORDS = new Set([
  ...FILLER_WORDS, ...QUESTION_WORDS, ...Object.keys(MONTH_NUMBERS), ...WEEKDAY_NAMES, ...WEEKDAY_NAMES.map((name) => `${name}s`),
  'vs', 'versus', 'against',
]);

/**
 * The names to set aside before reading a question (see protectNames), longest first:
 *   - every merchant's full name, and any run of two or more of its words that contains a question word
 *     ("march madness" inside "March Madness Pizza"), so typing part of the name still works;
 *   - categories whose name has "and" or a question word in it (Bills & Subscriptions).
 * A merchant with a single word that is also a question word ("Total") isn't set aside: it can't be told apart.
 */
function phrasesToProtect(catalog) {
  const phrases = new Set();

  const addIfUsable = (words) => {
    if (words.length === 1 && (RESERVED_WORDS.has(words[0]) || words[0].length < 2)) return;
    phrases.add(words.join(' '));
  };

  for (const merchant of catalog.merchants) {
    const words = merchant.words;
    if (!words.length) continue;
    addIfUsable(words);
    if (words.length > LONGEST_NAME_PHRASE_TO_PROTECT) continue;
    for (let start = 0; start < words.length; start++) {
      for (let end = start + 2; end <= words.length; end++) {
        const piece = words.slice(start, end);
        if (piece.some((word) => RESERVED_WORDS.has(word))) addIfUsable(piece);
      }
    }
  }

  for (const category of catalog.categories) {
    // "One-time" is read as a question of its own (see detectIntent), so its name must stay in the text.
    if (category.kind === ONE_TIME_KIND) continue;
    const hasAnd = category.words.includes('and');
    const hasQuestionWord = category.words.some((word) => RESERVED_WORDS.has(word));
    if (category.words.length > 1 && (hasAnd || hasQuestionWord)) addIfUsable(category.words);
  }

  return [...phrases].sort((a, b) => b.length - a.length);
}

/* -------------------------------------------------------------------------- */
/* Setting names aside                                                        */
/* -------------------------------------------------------------------------- */

/** The stand-in for a protected name inside the question: "zq0zq". Letters and digits, so no pattern splits it. */
const placeholderFor = (index) => `zq${index}zq`;
const PLACEHOLDER_PATTERN = /^zq(\d+)zq$/;

/**
 * Swaps every known name in the question for a placeholder, so the later steps can't misread it:
 * "how much at may’s bakery" → "how much at zq0zq" (spans[0] is "mays bakery"). Returns { text, spans }.
 */
function protectNames(normalizedText, catalog) {
  const spans = [];
  let text = ` ${normalizedText} `;

  for (const phrase of catalog.protectedPhrases) {
    // The name, optionally with a plural "s" ("campus burritos"), standing alone as whole words.
    const pattern = new RegExp(`(?<![a-z0-9$])${escapeForPattern(phrase)}s?(?![a-z0-9$])`, 'g');
    text = text.replace(pattern, (match) => {
      spans.push(match);
      return ` ${placeholderFor(spans.length - 1)} `;
    });
  }

  return { text: text.replace(/\s+/g, ' ').trim(), spans };
}

/** A word of the question as the words it stands for: a placeholder turns back into the name it replaced. */
function wordsBehind(word, spans) {
  const match = PLACEHOLDER_PATTERN.exec(word);
  return match ? wordsOf(spans[Number(match[1])]) : [word];
}

/* -------------------------------------------------------------------------- */
/* Periods                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * A period is a range of calendar days with the words to describe it:
 *   { kind, from, to, month, calendar, chip, inPhrase, noun, isAllTime }
 *   from, to    the days it covers, "2026-03-01"; to may be in the future for a month still under way
 *   month       "2026-03" when it is exactly one calendar month, else null (it lets Compare link to its page)
 *   semester    "fall-2026" when it is exactly one semester (finance/semesters.js), else null (the same, for semesters)
 *   calendar    true for a calendar unit (a month, a week, a year, a range of dates) that can still be under way
 *   chip        what the "understood" list says: "in March 2026"
 *   inPhrase    how a sentence says it: "You spent $50 in March 2026" / "this month"
 *   noun        the period on its own: "March", "last week" (for "nothing for March")
 */
function makePeriod(details) {
  return { month: null, semester: null, calendar: false, isAllTime: false, ...details };
}

function monthPeriod(month, today) {
  const label = formatMonthAndYear(month);
  const isThisYear = month.slice(0, 4) === today.slice(0, 4);
  return makePeriod({
    kind: 'month', from: `${month}-01`, to: lastDayOfMonth(month), month, calendar: true,
    chip: `in ${label}`, inPhrase: `in ${label}`, noun: isThisYear ? formatMonthName(month) : label,
  });
}

function yearPeriod(year) {
  return makePeriod({
    kind: 'year', from: `${year}-01-01`, to: `${year}-12-31`, calendar: true,
    chip: `in ${year}`, inPhrase: `in ${year}`, noun: String(year),
  });
}

function dayPeriod(day) {
  const label = formatDateWithYear(day);
  return makePeriod({ kind: 'day', from: day, to: day, chip: `on ${label}`, inPhrase: `on ${label}`, noun: label });
}

/** Everything in the history: the default when no period is given. */
function allTimePeriod(historyStart, today) {
  return makePeriod({
    kind: 'all', from: historyStart, to: today, isAllTime: true,
    chip: `all time (${formatDateRange(historyStart, today)})`, inPhrase: 'across all your history', noun: 'all time',
  });
}

/** "this month", "last week"... with the dates it covers, so the "understood" list leaves no doubt. */
function namedPeriod(words, from, to, today, { month = null, calendar = true, inPhrase = words } = {}) {
  const dates = month ? formatMonthAndYear(month) : formatDateRange(from, to);
  return makePeriod({ kind: 'named', from, to, month, calendar, chip: `${words} (${dates})`, inPhrase, noun: words });
}

/** A run of days ending today: "the last 30 days". */
function rollingPeriod(count, unit, today) {
  const dayCount = unit === 'day' ? count : unit === 'week' ? count * MOST_DAYS_IN_A_WEEK : null;
  const from = dayCount === null
    ? addDays(shiftMonths(today, unit === 'month' ? -count : -count * 12), 1)
    : addDays(today, -(dayCount - 1));
  const words = `the last ${count === 1 ? unit : `${count} ${unit}s`}`;
  return makePeriod({
    kind: 'rolling', from, to: today, chip: `${words} (${formatDateRange(from, today)})`, inPhrase: `in ${words}`, noun: words,
  });
}

/** Moves a day by whole months, staying inside the month: Mar 31 minus a month is Feb 28. */
function shiftMonths(isoDate, count) {
  const target = addMonths(isoDate.slice(0, 7), count);
  const day = Math.min(Number(isoDate.slice(8)), daysInMonth(target));
  return `${target}-${String(day).padStart(2, '0')}`;
}

/** The Monday of the week a day is in. Weeks start on Monday. */
function mondayOf(isoDate) {
  const daysSinceMonday = (parseCalendarDate(isoDate).getDay() + 6) % MOST_DAYS_IN_A_WEEK;
  return addDays(isoDate, -daysSinceMonday);
}

/** True for a day that exists: "2026-02-31" does not. */
function isRealDay(isoDate) {
  return addDays(isoDate, 0) === isoDate;
}

const pad2 = (number) => String(number).padStart(2, '0');

/**
 * A date written the short way, as the range it stands for. Used for the pieces of "between March and May"
 * and "since Sep 5". Returns { from, to, kind, hadYear } or null when it isn't a real date.
 *   "march"         → the most recent March that isn't in the future
 *   "sep 2026"      → September 2026
 *   "oct 5"         → the most recent Oct 5 that isn't in the future
 *   "2026-10-05"    → that day;  "2026-10" → that month;  "2026" → that year
 */
function readDateText(text, today) {
  const todayYear = Number(today.slice(0, 4));
  const todayMonth = Number(today.slice(5, 7));
  let match;

  if ((match = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec(text))) {
    const day = `${match[1]}-${pad2(match[2])}-${pad2(match[3])}`;
    return isRealDay(day) ? { from: day, to: day, kind: 'day' } : null;
  }
  if ((match = /^(\d{4})-(\d{1,2})$/.exec(text))) {
    if (Number(match[2]) < 1 || Number(match[2]) > 12) return null;
    const month = `${match[1]}-${pad2(match[2])}`;
    return { from: `${month}-01`, to: lastDayOfMonth(month), kind: 'month', month };
  }
  if ((match = new RegExp(`^(${MONTH_PATTERN}) (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?$`).exec(text))) {
    return dayFromMonthAndNumber(MONTH_NUMBERS[match[1]], Number(match[2]), match[3], today);
  }
  if ((match = new RegExp(`^(\\d{1,2})(?:st|nd|rd|th)?(?: of)? (${MONTH_PATTERN})(?: (\\d{4}))?$`).exec(text))) {
    return dayFromMonthAndNumber(MONTH_NUMBERS[match[2]], Number(match[1]), match[3], today);
  }
  if ((match = new RegExp(`^(${MONTH_PATTERN}) (\\d{4})$`).exec(text))) {
    const month = `${match[2]}-${pad2(MONTH_NUMBERS[match[1]])}`;
    return { from: `${month}-01`, to: lastDayOfMonth(month), kind: 'month', month };
  }
  if ((match = new RegExp(`^(${MONTH_PATTERN})$`).exec(text))) {
    const monthNumber = MONTH_NUMBERS[match[1]];
    const year = monthNumber <= todayMonth ? todayYear : todayYear - 1; // never a month that hasn't happened yet
    const month = `${year}-${pad2(monthNumber)}`;
    return { from: `${month}-01`, to: lastDayOfMonth(month), kind: 'month', month };
  }
  if ((match = /^(\d{4})$/.exec(text))) {
    const year = Number(match[1]);
    if (year < FIRST_YEAR_ALLOWED || year > LAST_YEAR_ALLOWED) return null;
    return { from: `${year}-01-01`, to: `${year}-12-31`, kind: 'year', year };
  }
  return null;
}

/** "oct 5" (no year): the most recent Oct 5 that isn't in the future. With a year, exactly that day. */
function dayFromMonthAndNumber(monthNumber, dayNumber, yearText, today) {
  let year = yearText ? Number(yearText) : Number(today.slice(0, 4));
  let day = `${year}-${pad2(monthNumber)}-${pad2(dayNumber)}`;
  if (!isRealDay(day)) return null;
  if (!yearText && day > today) {
    year -= 1;
    day = `${year}-${pad2(monthNumber)}-${pad2(dayNumber)}`;
    if (!isRealDay(day)) return null; // Feb 29 in a year with no Feb 29
  }
  return { from: day, to: day, kind: 'day' };
}

/** A date read by readDateText as a period of its own: "in March 2026", "on Oct 5, 2026", "in 2026". */
function periodFromDate(date, today) {
  if (date.kind === 'month') return monthPeriod(date.month, today);
  if (date.kind === 'year') return yearPeriod(date.year);
  return dayPeriod(date.from);
}

/** Wraps a pattern so it only matches whole words, and every match can be found (the "g" flag). */
function wholeWords(source) {
  return new RegExp(`(?<![a-z0-9$.-])(?:${source})(?![a-z0-9$])`, 'g');
}

// One date as typed: "2026-10-05", "2026-10", "oct 5", "5th oct", "sep 2026", "september", "2026".
const DATE_PATTERN = [
  '\\d{4}-\\d{1,2}-\\d{1,2}',
  '\\d{4}-\\d{1,2}',
  `(?:${MONTH_PATTERN}) \\d{1,2}(?:st|nd|rd|th)?(?![0-9])(?: \\d{4})?`,
  `\\d{1,2}(?:st|nd|rd|th)?(?: of)? (?:${MONTH_PATTERN})(?: \\d{4})?`,
  `(?:${MONTH_PATTERN}) \\d{4}`,
  `(?:${MONTH_PATTERN})`,
  '(?:19|20)\\d{2}',
].join('|');

const UNIT_PATTERN = 'day|week|month|year';
const COUNT_PATTERN = `\\d{1,4}|${Object.keys(NUMBER_WORDS).join('|')}`;

/**
 * Finds every period in the question and takes its words out of state.text. Each one is added to
 * state.periods in the order it was typed. "may" is only a month when it isn't the verb ("may I spend").
 */
function extractPeriods(state, today) {
  // Spaces take the place of what was used, so positions in the text stay the same and periods can be sorted.
  const consume = (regex, makeIt) => {
    for (const match of [...state.text.matchAll(regex)]) {
      const start = match.index;
      const end = start + match[0].length;
      if (state.text.slice(start, end) !== match[0]) continue; // an earlier pattern already used these words
      const made = makeIt(match, state.text.slice(end));
      if (!made) continue;
      state.periods.push({ ...made, position: start });
      state.text = state.text.slice(0, start) + ' '.repeat(match[0].length) + state.text.slice(end);
    }
  };

  // "between March and May", "from Sep 1 to Oct 15": one range.
  consume(wholeWords(`(?:between|from) (${DATE_PATTERN}) (?:and|to|until|till|through|thru) (${DATE_PATTERN})`), (match) => {
    const first = readDateText(match[1], today);
    const second = readDateText(match[2], today);
    if (!first || !second) return null;
    let from = first.from;
    const to = second.to;
    // "from December to March" written in March means last December: the range can't run backwards.
    if (from > to && first.kind !== 'day' && !/\d{4}/.test(match[1])) from = shiftMonths(from, -12);
    if (from > to) return null;
    const label = formatDateRange(from, to);
    return makePeriod({ kind: 'range', from, to, calendar: true, chip: label, inPhrase: `from ${label.replace(' – ', ' to ')}`, noun: label });
  });

  // "since September", "since Sep 5": from then until today.
  consume(wholeWords(`since (${DATE_PATTERN})`), (match) => {
    const start = readDateText(match[1], today);
    if (!start || start.from > today) return null;
    const label = formatDateWithYear(start.from);
    return makePeriod({ kind: 'since', from: start.from, to: today, chip: `since ${label}`, inPhrase: `since ${label}`, noun: `since ${label}` });
  });

  // "a week ago", "3 days ago", "two months ago": one day, one week or one calendar month, not a rolling stretch.
  consume(wholeWords(`(${COUNT_PATTERN}) (${UNIT_PATTERN})s? ago`), (match) => {
    const count = /^\d+$/.test(match[1]) ? Number(match[1]) : NUMBER_WORDS[match[1]];
    if (!count || count > MOST_UNITS_BACK) return null;
    return agoPeriod(count, match[2], today);
  });

  // "this weekend", "last weekend", "past weekend": the Saturday and Sunday of a Monday-to-Sunday week.
  consume(wholeWords(`(this|current|last|previous|past|prior) weekend`), (match) => weekendPeriod(match[1], today));

  // "last saturday", "this saturday": one named day.
  consume(wholeWords(`(this|current|last|previous|past|prior) (${WEEKDAY_NAMES.join('|')})`), (match) => namedDayPeriod(match[1], match[2], today));

  // "last 30 days", "past two weeks", "previous 3 months".
  consume(wholeWords(`(?:last|past|previous|prior) (${COUNT_PATTERN}) (${UNIT_PATTERN})s?`), (match) => {
    const count = /^\d+$/.test(match[1]) ? Number(match[1]) : NUMBER_WORDS[match[1]];
    if (!count || count > MOST_UNITS_BACK) return null;
    return rollingPeriod(count, match[2], today);
  });

  // "this month", "last week", "previous year", "past month". "past" with no number is a rolling single unit.
  consume(wholeWords(`(this|current|last|previous|past|prior) (${UNIT_PATTERN})`), (match) => calendarUnit(match[1], match[2], today));
  consume(wholeWords('year to date|ytd'), () => calendarUnit('this', 'year', today));

  // "this semester", "last semester", and a semester by name: "fall 2026", "fall semester 2026", "summer of
  // 2026" ("autumn" is another word for fall). Before the dates, which would otherwise take "2026" for the year.
  consume(wholeWords('(this|current|last|previous|past|prior) semester'), (match) => semesterPeriod(match[1], today));
  consume(wholeWords(`(${SEASON_PATTERN})(?: semester| of)? (\\d{4})`), (match) => namedSemesterPeriod(match[1], match[2]));
  // "this fall", "last spring semester", "in the summer", "in fall", "the fall semester": a season with no
  // year. A bare "fall" or "spring" is left alone, since "did my spending fall" and "Spring Street Deli"
  // aren't periods: it takes "this", "last", "in" (or "over", "during") or "semester" beside it. Never
  // with a year after it: "in fall 1850" is a year a question can't name, not this fall and a stray 1850.
  const noYearAfter = '(?!(?: semester| of)? \\d{4})';
  consume(wholeWords(`(this|current|last|previous|past|prior) (${SEASON_PATTERN})${noYearAfter}(?: semester)?`), (match) => seasonPeriod(match[1], match[2], today));
  consume(
    wholeWords(`(?:(?:in|over|during) )?(?:the )?(${SEASON_PATTERN})${noYearAfter} semester|(?:in|over|during) (?:the )?(${SEASON_PATTERN})${noYearAfter}`),
    (match) => seasonPeriod('the', match[1] ?? match[2], today),
  );

  consume(wholeWords('today'), () => {
    const label = formatDateWithYear(today);
    return makePeriod({ kind: 'day', from: today, to: today, chip: `today (${label})`, inPhrase: 'today', noun: 'today' });
  });
  consume(wholeWords('yesterday'), () => {
    const day = addDays(today, -1);
    return makePeriod({ kind: 'day', from: day, to: day, chip: `yesterday (${formatDateWithYear(day)})`, inPhrase: 'yesterday', noun: 'yesterday' });
  });

  // "last march": the most recent March before this month.
  consume(wholeWords(`last (${MONTH_PATTERN})`), (match) => {
    const monthNumber = MONTH_NUMBERS[match[1]];
    const thisMonth = today.slice(0, 7);
    let month = `${today.slice(0, 4)}-${pad2(monthNumber)}`;
    if (month >= thisMonth) month = addMonths(month, -12);
    return monthPeriod(month, today);
  });

  // Dates: "march", "sep 2026", "oct 5", "2026-10-05", "2026".
  consume(wholeWords(DATE_PATTERN), (match, textAfter) => {
    const date = readDateText(match[0], today);
    if (!date) return null;
    // "may I spend" is a verb, not the month.
    if (match[0] === 'may' && /^ (?:i|we|you|be|have|not|also|still|just)\b/.test(textAfter)) return null;
    // Remember how a month was typed, so "march vs april 2025" can give the bare month the other one's year.
    const typedYear = /\d{4}/.test(match[0]);
    return { ...periodFromDate(date, today), isBareMonth: date.kind === 'month' && !typedYear, isMonthWithYear: date.kind === 'month' && typedYear };
  });

  // "all time", "ever", "in total": said out loud, so the answer doesn't need to guess it.
  consume(wholeWords('all time|alltime|of all time|ever|to date|since the beginning|since the start|since i started'), () => {
    state.statedAllTime = true;
    return null;
  });
  // consume() only removes words when it returns a period, so remove the all-time words here.
  state.text = state.text.replace(wholeWords('all time|alltime|of all time|ever|to date|since the beginning|since the start|since i started'), ' ');

  state.periods.sort((a, b) => a.position - b.position);

  // "march vs april 2025": a bare month beside a month that names its year means the same year, not
  // "the most recent March". (Two bare months, or two months with years, are left as typed.)
  if (state.periods.length === 2) {
    const withYear = state.periods.find((period) => period.isMonthWithYear);
    const bare = state.periods.find((period) => period.isBareMonth);
    if (withYear && bare) {
      const sameYear = monthPeriod(`${withYear.month.slice(0, 4)}-${bare.month.slice(5)}`, today);
      state.periods[state.periods.indexOf(bare)] = { ...sameYear, position: bare.position };
    }
  }
}

/**
 * "a day ago", "3 weeks ago", "two months ago": the day, the Monday-to-Sunday week, the calendar month
 * or the calendar year that far back. It is a period, never "per week", so it is never read as an average.
 */
function agoPeriod(count, unit, today) {
  const words = `${count === 1 ? 'a' : count} ${unit}${count === 1 ? '' : 's'} ago`;

  if (unit === 'day') {
    const day = addDays(today, -count);
    const label = formatDateWithYear(day);
    return makePeriod({ kind: 'day', from: day, to: day, chip: `${words} (${label})`, inPhrase: `on ${label}`, noun: label });
  }
  if (unit === 'week') {
    const monday = mondayOf(addDays(today, -count * MOST_DAYS_IN_A_WEEK));
    const weekOf = `the week of ${formatShortDate(monday)}`;
    return namedPeriod(words, monday, addDays(monday, MOST_DAYS_IN_A_WEEK - 1), today, { inPhrase: `in ${weekOf}` });
  }
  if (unit === 'month') {
    const month = addMonths(today.slice(0, 7), -count);
    return namedPeriod(words, `${month}-01`, lastDayOfMonth(month), today, { month, inPhrase: `in ${formatMonthAndYear(month)}` });
  }
  const year = Number(today.slice(0, 4)) - count;
  return makePeriod({ kind: 'named', from: `${year}-01-01`, to: `${year}-12-31`, calendar: true, chip: `${words} (${year})`, inPhrase: `in ${year}`, noun: String(year) });
}

/**
 * "this weekend" is the Saturday and Sunday of today's Monday-to-Sunday week, "last weekend" the pair a week
 * earlier. (So on a Saturday or Sunday, "last weekend" is the previous week's pair.) The dates shown stop
 * at today; days that haven't happened yet have no spending to count.
 */
function weekendPeriod(word, today) {
  const isThis = word === 'this' || word === 'current';
  const monday = addDays(mondayOf(today), isThis ? 0 : -MOST_DAYS_IN_A_WEEK);
  const saturday = addDays(monday, 5);
  const sunday = addDays(monday, 6);
  const words = `${isThis ? 'this' : 'last'} weekend`;
  const shownEnd = sunday < today ? sunday : today;
  const dates = shownEnd < saturday ? formatDateRange(saturday, sunday) : formatDateRange(saturday, shownEnd);
  return makePeriod({
    kind: 'named', from: saturday, to: sunday, calendar: true, chip: `${words} (${dates})`, inPhrase: `over ${words}`, noun: words,
  });
}

/**
 * "this saturday" is that day of today's Monday-to-Sunday week (it may be ahead of us). "last saturday" is the
 * most recent one before today, so on a Saturday it means the one a week ago.
 */
function namedDayPeriod(word, dayName, today) {
  const isThis = word === 'this' || word === 'current';
  const daysFromMonday = (WEEKDAY_NAMES.indexOf(dayName) + 6) % MOST_DAYS_IN_A_WEEK;
  const dayThisWeek = addDays(mondayOf(today), daysFromMonday);
  const day = isThis || dayThisWeek < today ? dayThisWeek : addDays(dayThisWeek, -MOST_DAYS_IN_A_WEEK);
  const words = `${isThis ? 'this' : 'last'} ${capitalize(dayName)}`;
  return makePeriod({
    kind: 'day', from: day, to: day, chip: `${words} (${formatDateWithYear(day)})`, inPhrase: `on ${words}`, noun: words,
  });
}

/** "this month", "last week", "previous year", "past month": see extractPeriods. */
function calendarUnit(word, unit, today) {
  const isThis = word === 'this' || word === 'current';
  const isRolling = word === 'past'; // "past month" means the last month's worth of days, not the calendar month
  const offset = isThis ? 0 : -1;

  if (isRolling) return rollingPeriod(1, unit, today);

  if (unit === 'week') {
    const from = addDays(mondayOf(today), offset * MOST_DAYS_IN_A_WEEK);
    return namedPeriod(`${isThis ? 'this' : 'last'} week`, from, addDays(from, MOST_DAYS_IN_A_WEEK - 1), today);
  }
  if (unit === 'month') {
    const month = addMonths(today.slice(0, 7), offset);
    return namedPeriod(`${isThis ? 'this' : 'last'} month`, `${month}-01`, lastDayOfMonth(month), today, { month });
  }
  if (unit === 'year') {
    const year = Number(today.slice(0, 4)) + offset;
    return makePeriod({
      kind: 'named', from: `${year}-01-01`, to: `${year}-12-31`, calendar: true,
      chip: `${isThis ? 'this' : 'last'} year (${year})`, inPhrase: `${isThis ? 'this' : 'last'} year`, noun: `${isThis ? 'this' : 'last'} year`,
    });
  }
  // "this day" / "last day" aren't a thing people say.
  return null;
}

/**
 * "this semester" is the semester today is in, "last semester" the one before it in the school year
 * (finance/semesters.js: Spring is January to May, Summer June and July, Fall August to December, and
 * the semester before a Fall or a Summer is that year's Spring). "past semester" means last semester:
 * there's no rolling semester's worth of days.
 */
function semesterPeriod(word, today) {
  const isThis = word === 'this' || word === 'current';
  const current = semesterOf(today);
  const semester = isThis ? current : previousSemester(current);
  const words = `${isThis ? 'this' : 'last'} semester`;
  return makePeriod({
    kind: 'named', from: semester.from, to: semester.to, semester: semester.key, calendar: true,
    chip: `${words} (${semester.label})`, inPhrase: words, noun: words,
  });
}

/** "fall 2026" (or "autumn 2026"): that semester, by name. Null for a year outside the ones a question can name. */
function namedSemesterPeriod(seasonWord, yearText) {
  const year = Number(yearText);
  if (year < FIRST_YEAR_ALLOWED || year > LAST_YEAR_ALLOWED) return null;
  const semester = semesterFromKey(`${SEASON_KEYS[seasonWord]}-${yearText}`);
  if (!semester) return null;
  return makePeriod({
    kind: 'named', from: semester.from, to: semester.to, semester: semester.key, calendar: true,
    chip: `in ${semester.label}`, inPhrase: `in ${semester.label}`, noun: semester.label,
  });
}

/**
 * A season named with no year, read the way "march" and "last march" are:
 *   "this fall", "current fall"         that season this calendar year (in November, "this spring" is the
 *                                       Spring that's over, as "this year's spring" would be)
 *   "last fall", "past fall"...         the most recent one before the semester today is in: in Fall 2026,
 *                                       "last fall" is Fall 2025 and "last summer" Summer 2026
 *   "in the fall", "during the summer"  the most recent one that has begun, the one under way included
 *   "in fall", "the fall semester"      (and "fall semester") the same
 */
function seasonPeriod(word, seasonWord, today) {
  const season = SEASON_KEYS[seasonWord];
  const current = semesterOf(today);
  let year = current.year;
  if (word === 'the') {
    if (semesterFromKey(`${season}-${year}`).from > today) year -= 1;
  } else if (word !== 'this' && word !== 'current') {
    if (semesterFromKey(`${season}-${year}`).from >= current.from) year -= 1;
  }
  const semester = semesterFromKey(`${season}-${year}`);
  if (!semester) return null;
  if (word === 'the') {
    return makePeriod({
      kind: 'named', from: semester.from, to: semester.to, semester: semester.key, calendar: true,
      chip: `in ${semester.label}`, inPhrase: `in ${semester.label}`, noun: semester.label,
    });
  }
  const words = `${word === 'this' || word === 'current' ? 'this' : 'last'} ${season}`;
  return makePeriod({
    kind: 'named', from: semester.from, to: semester.to, semester: semester.key, calendar: true,
    chip: `${words} (${semester.label})`, inPhrase: words, noun: words,
  });
}

/* -------------------------------------------------------------------------- */
/* Days of the week                                                           */
/* -------------------------------------------------------------------------- */

/**
 * Finds "on weekends", "on weekdays", "on Saturdays" and takes the words out of state.text.
 * Sets state.weekdayFilter to { days: [6, 0], label: 'on weekends', only: 'weekends only' } or leaves it null.
 */
function extractWeekdays(state) {
  const days = new Set();
  const labels = [];

  const use = (matchedDays, label) => {
    for (const day of matchedDays) days.add(day);
    labels.push(label);
  };

  state.text = state.text.replace(wholeWords('weekends?'), () => { use(WEEKEND_DAYS, 'weekends'); return ' '; });
  state.text = state.text.replace(wholeWords('weekdays?'), () => { use(WEEKDAY_DAYS, 'weekdays'); return ' '; });
  WEEKDAY_NAMES.forEach((name, dayNumber) => {
    state.text = state.text.replace(wholeWords(`${name}s?`), () => {
      use([dayNumber], `${capitalize(name)}s`);
      return ' ';
    });
  });

  if (!days.size) return;
  state.weekdayFilter = {
    days: [...days].sort((a, b) => a - b),
    label: `on ${joinWithAnd(labels)}`,
    only: `${joinWithAnd(labels)} only`,
  };
}

/** True when a day passes the weekday filter (or there is none). */
function passesWeekdays(isoDate, weekdayFilter) {
  if (!weekdayFilter) return true;
  return weekdayFilter.days.includes(parseCalendarDate(isoDate).getDay());
}

/* -------------------------------------------------------------------------- */
/* What is being asked                                                        */
/* -------------------------------------------------------------------------- */

/** Takes the first match of `regex` out of the question's text and returns it (or null when it isn't there). */
function take(state, regex) {
  const match = regex.exec(state.text);
  if (!match) return null;
  state.text = state.text.slice(0, match.index) + ' '.repeat(match[0].length) + state.text.slice(match.index + match[0].length);
  return match;
}

/** Takes every match of `regex` (which needs the "g" flag) out of the question's text. */
function takeAll(state, regex) {
  state.text = state.text.replace(regex, (match) => ' '.repeat(match.length));
}

const peek = (state, regex) => regex.test(state.text);

/** "when did I go to Uber", "when was my biggest purchase": a question about a day. */
const WHEN_QUESTION = /\bwhen (?:did|do|does|have|was|were|is)\b/;
/** "where did I buy coffee", "where do I shop": a question about places. */
const WHERE_BOUGHT = /\bwhere (?:did|do|does|have) (?:i|we) (?:last )?(?:buy|bought|get|got|spend|spent|shop|shopped|pay|paid|order|ordered|go|went)\b/;

/**
 * Works out what is being asked, in a fixed order (the more specific questions first), and takes the
 * words that made it clear out of state.text. Returns { intent, options } or { intent: null }.
 *
 *   detectIntent over "how much did i spend on uber"      → { intent: 'total' }
 *   detectIntent over "when did i last go to uber"         → { intent: 'last' }
 *   detectIntent over "did i spend more than i made"       → { intent: 'saved', options: { yesNo: true } }
 */
function detectIntent(state) {
  const options = {};
  const done = (intent) => ({ intent, options });

  // "When did I go to Uber?" asks for a day, not a total. The word is taken out and remembered: such a question
  // is answered as "your last purchase" (below), and checkShape refuses it for kinds of answer with no day to give.
  if (peek(state, WHEN_QUESTION)) {
    options.whenQuestion = true;
    takeAll(state, /\bwhen\b/g);
  }
  // "Where did I buy coffee?" asks for places. "Where did my money go?" is handled with the top lists below.
  const asksWhereBought = peek(state, WHERE_BOUGHT);

  // One-time purchases ("how much one-time this month", "one-time purchases", "how much on One-time"). They are
  // not part of regular spending, so they have a question of their own rather than being a subject of "total".
  if (peek(state, /\bone time\b/)) {
    takeAll(state, /\bone time\b/g);
    return done('oneTime');
  }

  // "Did I spend more than I made?" is about saving, not about comparing two things.
  if (take(state, /\bmore than (?:i|we) (?:made|make|earned|earn|got|get|received|receive|bring in|brought in)\b/)) {
    options.yesNo = true;
    return done('saved');
  }

  // Comparing: "March vs April", "compare X and Y", "did I spend more on X or Y".
  const mentionsComparing = peek(state, /\b(?:vs|versus|against|compare[ds]?|comparing|comparison|difference)\b/);
  const asksMoreOrLess = peek(state, /\b(?:more|less|higher|lower|bigger|fewer|greater)\b/) && peek(state, /\b(?:or|than)\b/);
  if (mentionsComparing || asksMoreOrLess) {
    // "Did I spend MORE on X or Y?" wants a straight answer about which; "LESS" asks the other way round.
    if (asksMoreOrLess && !mentionsComparing) {
      const asksLess = /\b(?:less|fewer|lower)\b/.test(state.text) && !/\b(?:more|higher|bigger|greater)\b/.test(state.text);
      options.whichWay = asksLess ? 'less' : 'more';
    }
    takeAll(state, /\b(?:compare[ds]?|comparing|comparison|difference|more|less|higher|lower|bigger|fewer|greater)\b/g);
    return done('compare');
  }

  // Budgets come before "how much do I have": "how much do I have left on groceries" is about the budget.
  if (peek(state, /\bbudgets?\b/) || peek(state, /\b(?:left|remaining) (?:on|in|for|of)\b/)) {
    // Only "am I over budget?" gets a Yes or No: for "am I on track?" a bare "No." could mean either thing.
    options.yesNo = peek(state, /\b(?:am|are) (?:i|we)\b/) && peek(state, /\bover\b/);
    takeAll(state, /\b(?:budgets?|left|remaining|over|under|within|on track|track)\b/g);
    return done('budget');
  }

  // What can I spend: the money in the bank minus what the cards owe (finance/spendable.js).
  const asksWhatCanBeSpent = take(state, /\bhow much (?:money |cash )?(?:can|could|should|may) (?:i|we) (?:still |safely |actually )?(?:spend|afford)\b/)
    || take(state, /\bhow much (?:money |cash )?(?:do|have) (?:i|we) (?:have|got)(?: left| available)?(?: to spend)?\b/)
    || take(state, /\bwhat can (?:i|we) (?:spend|afford)\b/)
    || take(state, /\b(?:left|available) to spend\b/)
    || take(state, /\b(?:spendable|balances?)\b/);
  if (asksWhatCanBeSpent) return done('spendable');

  // Subscriptions. If a period was given too ("subscriptions last month"), it's a spending question on that category instead.
  const mentionsRecurring = peek(state, /\b(?:subscriptions?|recurring|memberships?)\b/);
  if (mentionsRecurring && !state.periods.length && !peek(state, /\b(?:spent|spend|spending) (?:on|for)\b.*\b(?:subscriptions?|recurring)\b.*\b(?:vs|versus)\b/)) {
    takeAll(state, /\b(?:subscriptions?|recurring|memberships?)\b/g);
    return done('subscriptions');
  }

  // Saving: money in minus spending.
  if (peek(state, /\b(?:save|saved|saving|savings|net|left over|leftover|overspend|overspent|in the red|break even)\b/)) {
    takeAll(state, /\b(?:save|saved|saving|savings|net|left over|leftover|overspend|overspent|in the red|break even)\b/g);
    return done('saved');
  }

  if (peek(state, /\binvest(?:ed|ing|ment|ments)?\b/)) {
    takeAll(state, /\binvest(?:ed|ing|ment|ments)?\b/g);
    return done('invested');
  }

  // Money coming in. "family support" stays in the text: it names a category, and the category is the subject.
  const keepsFamilySupport = peek(state, /\bfamily support\b/);
  const asksMoneyIn = take(state, /\b(?:incomes?|earn(?:ed|ing|ings)?|receive[ds]?|receiving|deposit(?:s|ed)?|salary|paychecks?|money in|paid me)\b/)
    || take(state, /\b(?:came|come|comes|coming) in\b/)
    || take(state, /\bhow much (?:did|do|have|will) (?:i|we) (?:get|got|make|made)\b/)
    || take(state, /\b(?:get|got|getting) paid\b/)
    || keepsFamilySupport;
  if (asksMoneyIn) return done('moneyIn');

  // When did I last...: "last" is still in the text because "last month/week/year" was taken as a period already.
  const asksBiggest = peek(state, /\b(?:biggest|largest|most expensive|priciest|costliest|highest)\b/);
  if (peek(state, /\blast\b/) || peek(state, /\b(?:most recent|latest)\b/) || (options.whenQuestion && !asksBiggest)) {
    takeAll(state, /\b(?:last|most recent|latest)\b/g);
    if (asksWhereBought) takeAll(state, /\bwhere\b/g); // "where did I last buy coffee": the answer names the place
    return done('last');
  }

  if (peek(state, /\bhow many\b/) || peek(state, /\bhow often\b/) || peek(state, /\b(?:number|count) of\b/)) {
    takeAll(state, /\b(?:how many|how often|number of|count of)\b/g);
    return done('count');
  }

  // Averages: "per week", "a month", "typical purchase".
  const unitMatch = /\b(?:per|a|each|every) (day|week|month|year)\b|\b(daily|weekly|monthly|yearly)\b/.exec(state.text);
  const mentionsAverage = peek(state, /\b(?:average|averaged|averages|avg|mean|typical|usual|usually|normally|median)\b/);
  if (mentionsAverage || (unitMatch && peek(state, /\bhow much\b/))) {
    if (unitMatch) {
      const unitWord = unitMatch[1] || { daily: 'day', weekly: 'week', monthly: 'month', yearly: 'year' }[unitMatch[2]];
      options.perUnit = unitWord;
      takeAll(state, /\b(?:per|a|each|every) (?:day|week|month|year)\b|\b(?:daily|weekly|monthly|yearly)\b/g);
    } else if (peek(state, /\b(?:purchase|purchases|ticket|transaction|transactions|order|orders|visit|visits|bill|charge|charges)\b/) || peek(state, /\b(?:typical|usual|median)\b/)) {
      options.perPurchase = true;
    }
    takeAll(state, /\b(?:average|averaged|averages|avg|mean|typical|usual|usually|normally|median|on average)\b/g);
    return done('average');
  }

  // Top lists: "top merchants", "where did my money go", "what do I spend the most on".
  const topMatch = /\btop(?: (\d{1,2}))?\b/.exec(state.text);
  const asksWhereMoneyWent = peek(state, /\bwhere (?:did|does|do|has) (?:all )?(?:my|the) money (?:go|went|gone)\b/)
    || peek(state, /\bwhere (?:do|did|does) (?:i|we) (?:spend|shop|buy) (?:the )?most\b/)
    || peek(state, /\bwhat (?:do|did|does) (?:i|we) spend (?:the )?most\b/)
    || peek(state, /\b(?:most|biggest) (?:money )?(?:categories|category|merchants?|places|stores|shops)\b/)
    || peek(state, /\bspend(?:ing)? (?:the )?most\b/)
    || peek(state, /\bbreakdown\b/);
  if (topMatch || asksWhereMoneyWent || asksWhereBought) {
    if (topMatch && topMatch[1]) options.topCount = Math.min(Number(topMatch[1]), MOST_TOP_ROWS);
    const asksForPlaces = /\b(?:merchants?|places|stores|shops|vendors)\b/.test(state.text) || (asksWhereBought && !asksWhereMoneyWent) || /\bwhere (?:do|did|does) (?:i|we) (?:shop|buy) (?:the )?most\b/.test(state.text);
    options.topKind = asksForPlaces ? 'merchants' : 'categories';
    takeAll(state, /\btop(?: \d{1,2})?\b|\bwhere (?:did|does|do|has) (?:all )?(?:my|the) money (?:go|went|gone)\b|\bwhere (?:do|did|does) (?:i|we) (?:spend|shop|buy) (?:the )?most\b|\bwhat (?:do|did|does) (?:i|we) spend (?:the )?most(?: money)?(?: on| at)?\b|\b(?:most|biggest) (?:money )?(?:on|at)?\b|\bspend(?:ing)? (?:the )?most\b|\bbreakdown\b|\bby (?:category|merchant)\b|\bwhere (?:did|do|does|have) (?:i|we) (?:buy|bought|get|got|spend|spent|shop|shopped|pay|paid|order|ordered|go|went)\b/g);
    takeAll(state, /\b(?:merchants?|places|stores|shops|vendors|categories|category)\b/g);
    return done('top');
  }

  // Biggest single purchase.
  if (peek(state, /\b(?:biggest|largest|most expensive|priciest|costliest|highest)\b/)) {
    takeAll(state, /\b(?:biggest|largest|most expensive|priciest|costliest|highest)(?: single)?\b/g);
    return done('biggest');
  }

  // "What did I buy at Target?" asks for the things bought, so it's a list, not a sum.
  const listWords = /\b(?:show|list|display)\b|\bwhat (?:did|have) (?:i|we) (?:buy|bought|purchase|purchased|order|ordered)\b/;
  if (peek(state, listWords)) {
    takeAll(state, new RegExp(listWords.source, 'g'));
    return done('show');
  }

  // Anything else is "how much did I spend...", spoken or not. Whether it was spoken matters: a bare word
  // like "ubr" might be a typo, and a bare word with nothing else around it is a weaker question.
  options.isSpoken = /\b(?:how much|spend|spent|spending|pay|paid|cost|costs|bought|buy|purchase|purchases|what did)\b/.test(state.text);
  return { intent: options.isSpoken ? 'total' : null, options };
}

/* -------------------------------------------------------------------------- */
/* Finding the subject                                                        */
/* -------------------------------------------------------------------------- */

/**
 * A subject narrows the sums to some of the spending. Each has:
 *   kind      'category', 'group', 'merchant' or 'text'
 *   chip      for the "understood" list:  "in Dining Out", "at Uber and Uber Eats", "mentioning ‘whey’"
 *   onPhrase  for a sentence:  "on Dining Out", "at Uber", "on purchases mentioning ‘whey’"
 *   short     on its own:  "Dining Out"
 *   categoryNames  (category, group) the categories it covers
 *   merchantKeys   (merchant) the merchants it covers
 *   test(transaction, part) → true when this part of the transaction belongs to it
 */
function categorySubject(name) {
  const categoryNames = new Set([name]);
  return {
    kind: 'category', name, categoryNames, short: name, chip: `in ${name}`, onPhrase: `on ${name}`,
    test: (transaction, part) => categoryNames.has(part.category),
  };
}

function groupSubject(group) {
  const categoryNames = new Set(group.categoryNames);
  return {
    kind: 'group', name: group.name, categoryNames, short: group.name, chip: `in the ${group.name} group`, onPhrase: `on ${group.name}`,
    test: (transaction, part) => categoryNames.has(part.category),
  };
}

function merchantSubject(matchedMerchants, typedWords) {
  const keys = new Set(matchedMerchants.map((merchant) => merchant.key));
  const names = matchedMerchants.map((merchant) => merchant.name);
  const shown = names.length > MOST_MERCHANT_NAMES_IN_A_CHIP
    ? `${names.slice(0, MOST_MERCHANT_NAMES_IN_A_CHIP).join(', ')} and ${names.length - MOST_MERCHANT_NAMES_IN_A_CHIP} more`
    : joinWithAnd(names);
  return {
    kind: 'merchant', names, keys, typedWords, short: shown, chip: `at ${shown}`, onPhrase: `at ${shown}`,
    test: (transaction) => keys.has(merchantKey(transaction.merchant)),
  };
}

function textSubject(words) {
  const phrase = words.join(' ');
  const wordsToFind = comparableWords(words);
  return {
    kind: 'text', phrase, short: quoted(phrase), chip: `mentioning ${quoted(phrase)}`, onPhrase: `on purchases mentioning ${quoted(phrase)}`,
    test: (transaction) => containsWordRun(comparableWords(wordsOf(noteText(transaction))), wordsToFind),
  };
}

/** The words a person (or the bank) wrote on a transaction: merchant, bank text, note and receipt summary. */
function noteText(transaction) {
  return [transaction.merchant, transaction.bankText, transaction.note, transaction.receipt?.summary].filter(Boolean).join(' ');
}

/**
 * Finds what a few words refer to, in this order (the first that fits wins):
 *   1. a category name or a group name              "dining out", "food"
 *   2. a merchant with exactly that name            beats an everyday word: a café really called "Coffee"; it means that merchant alone
 *   3. an everyday word for a category              "eating out", "coffee", "rent"
 *   4. one half of a name like "Health & Fitness"   "fitness"
 *   5. merchants with those words in their name     "uber" finds Uber Eats when no merchant is called just Uber
 *   6. words in notes and bank text                 "whey"
 * `moneyIn: true` looks among the categories money comes in through instead (Family Support, Interest...).
 * Returns a subject, or null when nothing in the history matches.
 */
function findSubject(words, catalog, database, { moneyIn = false } = {}) {
  const wanted = comparableWords(words);
  if (!wanted.length) return null;
  const wantedText = wanted.join(' ');
  const kindIsAllowed = (category) => (moneyIn ? category.kind === 'family' || category.kind === 'income' : category.kind === 'spend');

  // 1a. A group (Food, Shopping...). Checked before categories, so "shopping" means the whole group, which also holds the Shopping category.
  if (!moneyIn) {
    for (const group of catalog.groups.values()) {
      if (sameWords(comparableWords(group.words), wanted)) return groupSubject(group);
    }
  }
  // 1b. A category.
  for (const category of catalog.categories) {
    if (kindIsAllowed(category) && sameWords(comparableWords(category.words), wanted)) return categorySubject(category.name);
  }

  // 2. A merchant with exactly this name beats an everyday word (step 3), and means that merchant alone: "uber"
  //    is Uber, not also Uber Eats, so "uber vs uber eats" compares two separate sets of spending.
  const containing = moneyIn ? [] : catalog.merchants.filter((merchant) => containsWordRun(comparableWords(merchant.words), wanted));
  const exactMerchants = containing.filter((merchant) => sameWords(comparableWords(merchant.words), wanted));
  if (exactMerchants.length) return merchantSubject(exactMerchants, words);

  // 3. An everyday word.
  const aliasTarget = catalog.aliases.get(wantedText);
  if (aliasTarget) {
    const category = catalog.categories.find((candidate) => candidate.name === aliasTarget);
    if (category && kindIsAllowed(category)) return categorySubject(aliasTarget);
  }

  // 4. Half of a name.
  const partTarget = catalog.partNames.get(wantedText);
  if (partTarget) {
    const category = catalog.categories.find((candidate) => candidate.name === partTarget);
    if (category && kindIsAllowed(category)) return categorySubject(partTarget);
  }

  if (moneyIn) return null;

  // 5. Merchants with these words in their names.
  if (containing.length) return merchantSubject(containing, words);

  // 6. Words in a note or bank text, on something that was spending.
  if (wantedText.length >= SHORTEST_WORD_TO_CORRECT) {
    const subject = textSubject(words);
    const anySpendingMentions = database.transactions.some((transaction) => (
      transaction.parts.some((part) => isSpendingKind(part.kind) || isHousingKind(part.kind)) && subject.test(transaction)
    ));
    if (anySpendingMentions) return subject;
  }

  return null;
}

/**
 * What the person may have meant by words that matched nothing: merchants, categories, groups and everyday
 * words that are a letter or two away. A suggestion only, never applied on its own.
 * didYouMean(["ubr"], catalog) → [{ display: "Uber", replacement: "Uber" }]
 */
function didYouMean(words, catalog) {
  const typed = words.join(' ');
  if (typed.length < SHORTEST_WORD_TO_CORRECT) return [];
  const allowedDistance = typed.length <= 4 ? 1 : typed.length <= 8 ? 2 : 3;

  const candidates = [
    ...catalog.merchants.map((merchant) => ({ display: merchant.name, text: merchant.words.join(' '), pieces: merchant.words })),
    ...catalog.categories.filter((category) => category.kind === 'spend').map((category) => ({ display: category.name, text: category.words.join(' '), pieces: category.words })),
    ...[...catalog.groups.values()].map((group) => ({ display: group.name, text: group.words.join(' '), pieces: group.words })),
    ...Object.keys(CATEGORY_ALIASES).filter((phrase) => catalog.aliases.has(comparableWords(wordsOf(phrase)).join(' ')))
      .map((phrase) => ({ display: phrase, text: phrase, pieces: phrase.split(' ') })),
  ];

  // Two tiers. A name that is close as a whole beats one that only has a close word in it, so "ubr"
  // offers "Uber" and not also "Uber Eats". `replacement` is what goes into the question in place of the
  // typed words: the whole name, or just the word that was close ("shpo" → "shop" inside "top shpo").
  const closeAsAWhole = new Map(); // display name → { distance, replacement }
  const closeInAWord = new Map();
  for (const candidate of candidates) {
    const wholeDistance = editDistance(typed, candidate.text);
    if (wholeDistance <= allowedDistance && wholeDistance < typed.length) closeAsAWhole.set(candidate.display, { distance: wholeDistance, replacement: candidate.display });
    if (words.length !== 1) continue;
    const pieceDistances = candidate.pieces.map((piece) => ({ piece, distance: editDistance(typed, piece) }));
    const best = pieceDistances.reduce((closest, entry) => (entry.distance < closest.distance ? entry : closest));
    if (best.distance <= allowedDistance && best.distance < typed.length) closeInAWord.set(candidate.display, { distance: best.distance, replacement: best.piece });
  }

  const chosen = closeAsAWhole.size ? closeAsAWhole : closeInAWord;
  return [...chosen.entries()]
    .sort((a, b) => a[1].distance - b[1].distance || a[0].localeCompare(b[0]))
    .slice(0, MOST_SUGGESTIONS)
    .map(([display, { replacement }]) => ({ display, replacement }));
}

/* -------------------------------------------------------------------------- */
/* Reading a whole question                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Reads a question and says what was understood, without working out any numbers.
 *
 *   intent          'total', 'compare', 'count', 'average', 'biggest', 'top', 'last', 'moneyIn', 'invested',
 *                   'saved', 'spendable', 'budget', 'subscriptions' or 'show' (null when it can't tell)
 *   subjects        what the spending is narrowed to: [] means all spending (see categorySubject and friends)
 *   periods         the periods named, in the order typed ([] means all time)
 *   weekdayFilter   null, or { days: [6, 0], label: 'on weekends' }
 *   unknownWords    words that couldn't be placed
 *   options         extras some intents use: perUnit, perPurchase, topKind, topCount, yesNo
 *   issue           set when the question can't be answered as asked: the not-understood / no-match answer to give
 *
 * parseQuestion("how much on uber in march vs april", database, { today: "2026-10-16" })
 *   → { intent: 'compare', subjects: [uber], periods: [March 2026, April 2026], … }
 */
export function parseQuestion(text, database, { today = referenceDate(database) } = {}) {
  const original = String(text ?? '').trim().slice(0, MAX_QUESTION_LENGTH);
  const catalog = catalogFor(database);
  const protectedQuestion = protectNames(normalizeText(original), catalog);
  const state = { text: protectedQuestion.text, periods: [], weekdayFilter: null, statedAllTime: false };

  extractPeriods(state, today);
  extractWeekdays(state);
  const { intent, options } = detectIntent(state);

  const parsed = {
    original, intent, options, subjects: [], periods: state.periods, weekdayFilter: state.weekdayFilter,
    unknownWords: [], statedAllTime: state.statedAllTime, issue: null, today,
  };

  // What is left, once filler words are dropped, is the subject (or, for questions with none, unknown words).
  const joiningWords = intent === 'compare' ? JOINING_WORDS_WHEN_COMPARING : JOINING_WORDS_WHEN_ADDING;
  const leftoverWords = state.text.split(/\s+/).filter((word) => word && !FILLER_WORDS.has(word));
  const groups = splitIntoGroups(leftoverWords, joiningWords);

  if (!intent && !groups.length && !state.periods.length) {
    parsed.issue = notUnderstood(original ? `I’m not sure what you’re asking in ${quoted(original)}, so I haven’t guessed.` : 'Type a question to get an answer.', database, today);
    return parsed;
  }

  if (!intent) {
    // No question words at all, only a subject and/or a period: "coffee last month", "Uber".
    parsed.intent = 'total';
    parsed.options.isImplicit = true;
  }

  const problem = checkShape(parsed, groups);
  if (problem) {
    parsed.issue = notUnderstood(problem, database, today);
    return parsed;
  }

  if (!INTENTS_WITH_SUBJECTS.has(parsed.intent)) {
    // These questions take no subject, so any leftover word is something we couldn't place.
    const strays = groups.flat().flatMap((word) => wordsBehind(word, protectedQuestion.spans));
    if (strays.length) {
      parsed.unknownWords = strays;
      parsed.issue = notUnderstood(`I couldn’t place ${joinWithAnd(strays.map(quoted))} in that question, so I haven’t guessed. ${EXPLAIN_NO_SUBJECT[parsed.intent] || ''}`.trim(), database, today);
    }
    return parsed;
  }

  findSubjects(parsed, groups, protectedQuestion.spans, catalog, database, today);
  return parsed;
}

/** What to tell someone who adds a subject to a question that can't take one. */
const EXPLAIN_NO_SUBJECT = {
  oneTime: 'I can only total all your one-time purchases for a period.',
  spendable: 'This one is about your balance right now.',
  subscriptions: 'I can list all your subscriptions, but not narrow them down.',
  invested: 'I can only total everything you moved to investments.',
  saved: 'I can only work out money in minus spending for a period.',
};

/** Splits the leftover words at "and", "or"...: ["coffee", "and", "uber", "eats"] → [["coffee"], ["uber", "eats"]]. */
function splitIntoGroups(words, joiningWords) {
  const groups = [];
  let current = [];
  for (const word of words) {
    if (joiningWords.has(word) || word === 'vs' || word === 'versus' || word === 'against') {
      if (current.length) groups.push(current);
      current = [];
    } else {
      current.push(word);
    }
  }
  if (current.length) groups.push(current);
  return groups;
}

/** Checks the parts of the question fit together. Returns a sentence saying what's wrong, or null. */
function checkShape(parsed, groups) {
  const { intent, periods, weekdayFilter, options } = parsed;

  if (weekdayFilter && !INTENTS_WITH_WEEKDAYS.has(intent)) {
    return `I can’t narrow that to ${weekdayFilter.label.replace(/^on /, '')}, so I haven’t guessed.`;
  }
  if (options.whenQuestion && intent !== 'last' && intent !== 'biggest') {
    return 'I can tell you when your last purchase was, or the date of your biggest one, but I can’t say when other things happened, so I haven’t guessed.';
  }
  if (intent === 'compare') {
    const sidesAreSubjects = groups.length === 2 && periods.length <= 1;
    const sidesArePeriods = periods.length === 2 && groups.length <= 1;
    if (!sidesAreSubjects && !sidesArePeriods) {
      return 'To compare, give me two periods (“March vs April”) or two things (“coffee vs dining out this year”).';
    }
    return null;
  }
  if (periods.length > 1) {
    return 'That names more than one period. To compare two, try “March vs April”. For one stretch of time, try “between March and May”.';
  }
  if (intent === 'spendable' && periods.length) {
    return 'What you can spend is about your balance right now, not a period.';
  }
  if (intent === 'subscriptions' && periods.length) {
    return 'Regular charges are found across your whole history, not within a period.';
  }
  if (intent === 'average' && !options.perUnit && !options.perPurchase) {
    return 'Average per what? Add “per week”, “per month”, “per day” or “per purchase”.';
  }
  return null;
}

/** Turns the leftover groups into subjects, or into the "no match" answer when a group can't be found. */
function findSubjects(parsed, groups, spans, catalog, database, today) {
  const moneyIn = parsed.intent === 'moneyIn';
  const subjects = [];
  const notFound = []; // each: { words } for a group nothing matched

  for (const group of groups) {
    const words = group.flatMap((word) => wordsBehind(word, spans));
    const isWholeSpending = words.length === 1 && WHOLE_SPENDING_WORDS.has(words[0]);
    if (isWholeSpending) continue;

    // "over $50" or "5 percent": amounts and numbers can't narrow a question here, and saying so beats a "no match".
    // Words that came from a protected name ("7-Eleven", "Forever 21") are part of that name, not an amount.
    const typedWords = group.filter((word) => !PLACEHOLDER_PATTERN.test(word));
    const number = typedWords.find((word) => /^[$]?\d[\d.]*%?$/.test(word));
    if (number) {
      parsed.unknownWords = [number];
      parsed.issue = notUnderstood(`I can’t narrow a question by an amount or a number yet, so I haven’t guessed at ${quoted(number)}. Search Activity for that, like “>50”.`, database, today);
      return;
    }

    // "grocery bill" means groceries: a closing "bill" is dropped when the whole phrase matches nothing.
    const subject = findSubject(words, catalog, database, { moneyIn })
      || (words.length > 1 && TRAILING_NOUNS.has(words[words.length - 1]) ? findSubject(words.slice(0, -1), catalog, database, { moneyIn }) : null);
    if (subject) {
      subjects.push(subject);
      continue;
    }
    // Which words are the problem? Those that don't match on their own. If each does, the pair is.
    const lost = words.filter((word) => !findSubject([word], catalog, database, { moneyIn }));
    notFound.push({ words, lostWords: lost.length && lost.length < words.length ? lost : words });
  }

  parsed.subjects = uniqueSubjects(subjects);

  if (parsed.intent === 'compare' && !notFound.length && parsed.periods.length < 2 && groups.length === 2 && parsed.subjects.length < 2) {
    parsed.issue = notUnderstood('Those two are the same thing, so there is nothing to compare.', database, today);
    return;
  }
  if (notFound.length) {
    parsed.unknownWords = notFound.flatMap((entry) => entry.lostWords);
    parsed.issue = noMatch(parsed, notFound, subjects, catalog, database, today);
    return;
  }
  if (parsed.intent === 'budget') {
    const notACategory = parsed.subjects.find((subject) => subject.kind !== 'category');
    if (notACategory || parsed.subjects.length > 1) {
      parsed.issue = notUnderstood('Budgets are set for the whole month or for one category, so I can only check those.', database, today);
    }
  }
}

/** Drops a subject that was named twice ("coffee and coffee"). */
function uniqueSubjects(subjects) {
  const seen = new Set();
  return subjects.filter((subject) => {
    const identity = `${subject.kind}:${subject.name || subject.phrase || [...(subject.keys || [])].sort().join(',')}`;
    if (seen.has(identity)) return false;
    seen.add(identity);
    return true;
  });
}

/* -------------------------------------------------------------------------- */
/* Questions that can't be answered                                           */
/* -------------------------------------------------------------------------- */

/** The answer when it can't tell what is being asked: a message and a few real questions to try. */
function notUnderstood(message, database, today) {
  const suggestions = candidateExamples(database, today).slice(0, MOST_SUGGESTIONS + 1)
    .map((question) => ({ label: question, question }));
  return { status: 'not-understood', message, suggestions };
}

/**
 * The answer when words in the question match nothing in the history. If they look like a misspelling,
 * it offers what they might have meant (as links; nothing is applied for you).
 */
function noMatch(parsed, notFound, foundSubjects, catalog, database, today) {
  const typed = notFound.map((entry) => entry.lostWords.join(' '));

  // Money in can be narrowed to a category (Family Support, Interest...), but not to who sent it.
  if (parsed.intent === 'moneyIn') {
    return notUnderstood(`I can total all money in, or money in a category like Family Support, but I can’t narrow it by ${joinWithAnd(typed.map(quoted))} yet.`, database, today);
  }

  // Words like "most" or "next" belong to questions, not to merchants, so "nothing matches" would be the wrong thing to say.
  const allQuestionWords = notFound.every((entry) => entry.lostWords.every((word) => RESERVED_WORDS.has(word)));
  if (allQuestionWords) {
    return notUnderstood(`I couldn’t place ${joinWithAnd(typed.map(quoted))} in that question, so I haven’t guessed.`, database, today);
  }

  const lists = notFound.map((entry) => ({ entry, options: didYouMean(entry.lostWords, catalog) }));
  const anySuggestion = lists.some((list) => list.options.length);

  // A bare word with no question around it and nothing close to it is more likely gibberish than a merchant.
  if (parsed.options.isImplicit && !anySuggestion) {
    return notUnderstood(`I’m not sure what ${joinWithAnd(typed.map(quoted))} means, so I haven’t guessed.`, database, today);
  }

  let message = `Nothing in your history matches ${joinWithAnd(typed.map(quoted))}.`;

  // What was fine on its own, which we deliberately didn't answer for.
  const fineAlone = foundSubjects.map((subject) => subject.short);
  for (const entry of notFound) {
    const fine = entry.words.filter((word) => !entry.lostWords.includes(word));
    if (fine.length) fineAlone.push(fine.join(' '));
  }
  if (fineAlone.length) message += ` I haven’t answered for ${joinWithAnd(fineAlone)} alone, because that would leave out what you asked.`;

  const suggestions = [];
  for (const { entry, options } of lists) {
    if (!options.length) continue;
    const names = options.map((option) => option.display);
    message += ` Did you mean ${names.length > 1 ? `${names.slice(0, -1).join(', ')} or ${names[names.length - 1]}` : names[0]}?`;
    for (const option of options) suggestions.push({ label: option.display, question: replacePhrase(parsed.original, entry.lostWords, option.replacement) });
  }
  if (!anySuggestion) {
    for (const question of candidateExamples(database, today).slice(0, MOST_SUGGESTIONS)) suggestions.push({ label: question, question });
  }
  return { status: 'no-match', message, suggestions };
}

/** Puts `replacement` where the unmatched words were in the question the person typed. */
function replacePhrase(question, words, replacement) {
  const lowerQuestion = question.toLowerCase();
  const phrase = words.join(' ');
  const index = lowerQuestion.indexOf(phrase);
  if (index === -1) return `How much did I spend on ${replacement}?`;
  return `${question.slice(0, index)}${replacement}${question.slice(index + phrase.length)}`;
}

/** The answer when the period is outside the history. */
function noDataAnswer(scope, historyStart, today) {
  if (scope.status === 'in-the-future') {
    return { status: 'no-data', message: `That hasn’t happened yet: today is ${formatDateWithYear(today)}, so there’s nothing for ${scope.period.noun} yet.` };
  }
  return { status: 'no-data', message: `Your history starts ${formatDateWithYear(historyStart)}, so there’s nothing for ${scope.period.noun}.` };
}

/* -------------------------------------------------------------------------- */
/* The sums                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * How a period sits against the history, as the days that really have data:
 *   { status: 'ok', period, from, to, startsBeforeHistory, endsAfterToday, underWay }
 *   { status: 'before-history' | 'in-the-future', period }
 * A range is cut to start no earlier than the first transaction and to end no later than today.
 */
function scopeOf(period, historyStart, today) {
  if (period.to < historyStart) return { status: 'before-history', period };
  if (period.from > today) return { status: 'in-the-future', period };
  const from = period.from > historyStart ? period.from : historyStart;
  const to = period.to < today ? period.to : today;
  const startsBeforeHistory = period.from < historyStart && !period.isAllTime;
  const endsAfterToday = period.to > today;
  return { status: 'ok', period, from, to, startsBeforeHistory, endsAfterToday, underWay: period.calendar && endsAfterToday };
}

/** "Oct 1 to 16", "Jul 20 to Aug 31", "Dec 20, 2025 to Jan 5, 2026": a range of days in a sentence. */
function rangeInWords(from, to) {
  if (from === to) return formatShortDate(from);
  if (from.slice(0, 4) !== to.slice(0, 4)) return `${formatDateWithYear(from)} to ${formatDateWithYear(to)}`;
  if (from.slice(0, 7) === to.slice(0, 7)) return `${formatShortDate(from)} to ${Number(to.slice(8))}`;
  return `${formatShortDate(from)} to ${formatShortDate(to)}`;
}

/** The sentences that say a period is only partly covered by the history, or isn't over yet. */
function coverageNotes(scope, historyStart) {
  const notes = [];
  if (scope.startsBeforeHistory) {
    notes.push(`Your history starts ${formatShortDate(historyStart)}, so this covers ${rangeInWords(scope.from, scope.to)}.`);
  }
  if (scope.underWay) {
    notes.push(scope.startsBeforeHistory ? 'It isn’t over yet.' : `That period isn’t over yet, so this covers ${rangeInWords(scope.from, scope.to)}.`);
  }
  return notes;
}

/**
 * True when a part counts as spending for this question. Housing set apart from spending (kinds.js) stays out of
 * every total, except that a question naming the Housing category ("how much on rent"), a place (the landlord) or
 * some words asked for it, so it counts then. A group ("Living") is a wide net, so it leaves housing out, as the charts do.
 */
function isAskedSpending(transaction, part, subjects) {
  if (isSpendingKind(part.kind)) return true;
  return isHousingKind(part.kind) && subjects.some((subject) => subject.kind !== 'group' && subject.test(transaction, part));
}

/** True when some part of the transaction is spending (or a refund) that the subjects include. */
function hasWantedSpending(transaction, subjects) {
  return transaction.parts.some((part) => isAskedSpending(transaction, part, subjects) && partIsWanted(transaction, part, subjects));
}

function partIsWanted(transaction, part, subjects) {
  return !subjects.length || subjects.some((subject) => subject.test(transaction, part));
}

/** What one transaction added to spending, counting only the parts the subjects include. A refund is negative. */
function wantedSpending(transaction, subjects) {
  let spent = 0;
  for (const part of transaction.parts) {
    if (isAskedSpending(transaction, part, subjects) && partIsWanted(transaction, part, subjects)) spent += -part.amount;
  }
  return roundToCents(spent);
}

/**
 * The transactions (newest first) in a range of days, on the wanted days of the week, that have spending
 * the subjects include. Refunds are in here too: they are part of "how much did I spend".
 */
function spendingTransactionsIn(database, range, subjects, weekdayFilter) {
  return database.transactions.filter((transaction) => (
    transaction.date >= range.from && transaction.date <= range.to
    && passesWeekdays(transaction.date, weekdayFilter)
    && hasWantedSpending(transaction, subjects)
  ));
}

/**
 * Total spending in those transactions, refunds taken off. With no subject it's summarizeTransactions(...).spent,
 * the very sum the rest of the app shows; with one, only the parts the subjects include are added.
 */
function totalSpending(database, transactions, subjects) {
  if (!subjects.length) return summarizeTransactions(database, transactions).spent;
  return roundToCents(sumBy(transactions, (transaction) => wantedSpending(transaction, subjects)));
}

/** The purchases among them: more than $0 spent, so refunds don't count (and neither does a cancelled charge). */
function purchasesAmong(transactions, subjects) {
  return transactions
    .map((transaction) => ({ transaction, amount: wantedSpending(transaction, subjects) }))
    .filter(({ transaction, amount }) => amount > 0 && transaction.status !== 'reversed');
}

/* -------------------------------------------------------------------------- */
/* Links to Activity                                                          */
/* -------------------------------------------------------------------------- */

const SHORT_WEEKDAYS = ['sun', 'mon', 'tue', 'wed', 'thu', 'fri', 'sat'];

/** The Activity search terms for one subject (see data/search-query.js), or null when it can't be written. */
function searchTermsFor(subject) {
  const clean = (text) => String(text).replaceAll('"', '').toLowerCase();
  if (subject.kind === 'category') return `cat:"${clean(subject.name)}"`;
  if (subject.kind === 'group') return `cat:"${clean(subject.name)}"`;
  if (subject.kind === 'text') return `"${clean(subject.phrase)}"`;

  // A merchant search is "the name contains this text". Use what was typed if every merchant's name has it,
  // else the one merchant's own name.
  const lowerNames = subject.names.map((name) => name.toLowerCase());
  const candidates = [subject.typedWords.join(' '), ...lowerNames.length === 1 ? lowerNames : []];
  const fits = candidates.find((candidate) => lowerNames.every((name) => name.includes(candidate)));
  return fits ? `merchant:"${clean(fits)}"` : null;
}

/**
 * The link to Activity that shows exactly the transactions an answer used, or null when the search
 * language can't say it (two subjects added together, or "on weekends"). As a safeguard it runs the search
 * itself and only offers the link when it finds the very same transactions.
 *
 * buildActivityHref({ subjects, from, to, weekdayFilter, extraTerms: ['', 'type:spend'], expectedIds }, database)
 *   → '/activity?q=merchant%3A%22uber%22%20from%3A2026-03-01%20to%3A2026-03-31'
 */
function buildActivityHref({ subjects, from, to, weekdayFilter, extraTerms, expectedIds }, database) {
  if (subjects.length > 1) return null;
  if (weekdayFilter && weekdayFilter.days.length > 1) return null;

  const pieces = [];
  if (subjects.length) {
    const subjectTerms = searchTermsFor(subjects[0]);
    if (!subjectTerms) return null;
    pieces.push(subjectTerms);
  }
  pieces.push(`from:${from}`, `to:${to}`);
  if (weekdayFilter) pieces.push(`day:${SHORT_WEEKDAYS[weekdayFilter.days[0]]}`);

  const expected = new Set(expectedIds);
  for (const extra of extraTerms) {
    const query = [...pieces, extra].filter(Boolean).join(' ');
    const search = parseSearch(query);
    if (search.problems.length) continue;
    const found = database.transactions.filter((transaction) => matchesSearch(transaction, search, database));
    if (found.length === expected.size && found.every((transaction) => expected.has(transaction.id))) {
      return `/activity?q=${encodeURIComponent(query)}`;
    }
  }
  return null;
}

/** A link to Activity for one category over a range (the rows of "top categories"). Not checked against the answer. */
function categoryActivityHref(categoryName, from, to) {
  const query = `cat:"${categoryName.replaceAll('"', '').toLowerCase()}" from:${from} to:${to} type:spend`;
  return `/activity?q=${encodeURIComponent(query)}`;
}

/* -------------------------------------------------------------------------- */
/* Putting words to a question's parts                                        */
/* -------------------------------------------------------------------------- */

/**
 * The subjects in a sentence: "at Uber", "on Dining Out", "at Uber and on Coffee & Snacks".
 * Subjects that begin with the same word share it: "on Coffee & Snacks and Dining Out".
 * Returns '' for all spending, otherwise the phrase with a leading space.
 */
function subjectWords(subjects, field = 'onPhrase') {
  if (!subjects.length) return '';
  const phrases = subjects.map((subject) => subject[field]);
  const firstWords = phrases.map((phrase) => phrase.split(' ')[0]);
  const sharedPreposition = firstWords.every((word) => word === firstWords[0]) && ['on', 'at', 'in'].includes(firstWords[0]);
  if (sharedPreposition) return ` ${firstWords[0]} ${joinWithAnd(phrases.map((phrase) => phrase.slice(firstWords[0].length + 1)))}`;
  return ` ${joinWithAnd(phrases)}`;
}

/** True when the question already named the place (every subject is a merchant), so an answer needn't repeat it. */
function onlyMerchants(subjects) {
  return subjects.length > 0 && subjects.every((subject) => subject.kind === 'merchant') && subjects.length === 1 && subjects[0].names.length === 1;
}

/** " at Uber Eats", or nothing when the question already said where. */
function atMerchant(transaction, alreadyKnown) {
  return alreadyKnown ? '' : ` at ${transaction.merchant}`;
}

/** " in March 2026", " this month", " across all your history", with "(weekends only)" when days are limited. */
function whenWords(period, weekdayFilter) {
  const days = weekdayFilter ? ` (${weekdayFilter.only})` : '';
  return ` ${period.inPhrase}${days}`;
}

/** The list at the top of an answer that says what was understood. */
function understoodList(label, subjects, periods, weekdayFilter, extras = []) {
  const chips = [label];
  for (const subject of subjects) chips.push(subject.chip);
  for (const extra of extras) chips.push(extra);
  for (const period of periods) chips.push(period.chip);
  if (weekdayFilter) chips.push(weekdayFilter.label);
  return chips;
}

/** "so far" for a period still under way, else nothing. Goes after "You’ve spent $50 on coffee". */
const soFar = (scope) => (scope.underWay ? ' so far' : '');

/* -------------------------------------------------------------------------- */
/* Answering                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * Answers a question. See the top of this file for the four kinds of result.
 *
 * answerQuestion("how much did I spend on uber in march", database, { today: "2026-10-16" })
 *   → { status: 'answered', intent: 'total',
 *       headline: 'You spent $184.00 at Uber in March 2026.',
 *       understood: ['Spending', 'at Uber', 'in March 2026'], rows: [], … }
 *
 * `budgets` is the saved budgets ({ total, categories }) for budget questions.
 */
export function answerQuestion(text, database, { today = referenceDate(database), budgets = null } = {}) {
  const parsed = parseQuestion(text, database, { today });
  if (parsed.issue) return parsed.issue;

  const historyStart = firstTransactionDate(database);
  const context = { database, today, parsed, historyStart, budgets };

  // These two don't depend on the history's dates.
  if (parsed.intent === 'spendable') return finish(context, answerSpendable(context));
  if (parsed.intent === 'subscriptions') return finish(context, answerSubscriptions(context));

  if (!historyStart) return { status: 'no-data', message: 'There are no transactions in your history yet, so there is nothing to answer from.' };

  const answerers = {
    total: answerTotal, compare: answerCompare, count: answerCount, average: answerAverage, biggest: answerBiggest,
    top: answerTop, last: answerLast, moneyIn: answerMoneyIn, invested: answerInvested, saved: answerSaved,
    budget: answerBudget, show: answerShow, oneTime: answerOneTime,
  };
  return finish(context, answerers[parsed.intent](context));
}

/** Adds what every answer shares (status, intent, defaults); a result that already has a status is passed on as is. */
function finish(context, result) {
  if (result.status) return result;
  return {
    status: 'answered',
    intent: context.parsed.intent,
    rows: [],
    transactionIds: [],
    matchCount: 0,
    activityHref: null,
    note: '',
    ...result,
  };
}

/**
 * The single period a question is about (all time when none was given), checked against the history.
 * Returns { scope } or { failure } where failure is the "no data" answer.
 */
function singleScope(context) {
  const period = context.parsed.periods[0] || allTimePeriod(context.historyStart, context.today);
  const scope = scopeOf(period, context.historyStart, context.today);
  if (scope.status !== 'ok') return { failure: noDataAnswer(scope, context.historyStart, context.today) };
  return { scope };
}

/** The note every all-time answer ends with, plus partial-coverage notes, as one string. */
function notesFor(context, scope, extra = []) {
  const notes = [...coverageNotes(scope, context.historyStart), ...extra];
  if (scope.period.isAllTime) notes.push(`All time means everything since your history starts, on ${formatDateWithYear(context.historyStart)}.`);
  return notes.join(' ');
}

/** The link and the transaction list that go with an answer about spending. */
function spendingEvidence(context, scope, transactions, linkRange = scope) {
  const { database, parsed } = context;
  return {
    transactionIds: transactions.map((transaction) => transaction.id),
    matchCount: transactions.length,
    activityHref: buildActivityHref({
      subjects: parsed.subjects, from: linkRange.from, to: linkRange.to, weekdayFilter: parsed.weekdayFilter,
      extraTerms: ['', 'type:spend'], expectedIds: transactions.map((transaction) => transaction.id),
    }, database),
  };
}

/* ---------- total: "how much did I spend on Uber in March?" ---------- */

function answerTotal(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const spent = totalSpending(database, transactions, parsed.subjects);
  const where = subjectWords(parsed.subjects);
  const when = whenWords(scope.period, parsed.weekdayFilter);

  let headline;
  if (spent < 0) headline = `Refunds came to ${formatMoney(-spent)} more than purchases${where}${when}.`;
  else if (scope.underWay) headline = `You’ve spent ${formatMoney(spent)}${where} so far${when}.`;
  else headline = `You spent ${formatMoney(spent)}${where}${when}.`;
  headline += plusSetApart(context, scope);

  const extra = transactions.length ? [] : ['Nothing matched in that time.'];
  return {
    headline,
    understood: understoodList(INTENT_LABELS.total, parsed.subjects, [scope.period], parsed.weekdayFilter),
    note: notesFor(context, scope, extra),
    ...spendingEvidence(context, scope, transactions),
  };
}

/**
 * The one-time purchases and housing of a period, for a question about all regular spending: { oneTime, housing },
 * both 0 when the question is narrowed to a subject or to some weekdays (they wouldn't be part of that anyway).
 */
function setApartOfPeriod(context, scope) {
  const { database, parsed } = context;
  if (parsed.subjects.length || parsed.weekdayFilter) return { oneTime: 0, housing: 0 };
  const inPeriod = database.transactions.filter((transaction) => transaction.date >= scope.from && transaction.date <= scope.to);
  const { oneTime, housing } = summarizeTransactions(database, inPeriod);
  return { oneTime, housing };
}

/**
 * " Plus $389.00 one-time and $1,200.00 housing, not counted." for a question about all regular spending in a period
 * that also had either. Nothing when the question is narrowed (see setApartOfPeriod), or when there were none.
 */
function plusSetApart(context, scope) {
  const { oneTime, housing } = setApartOfPeriod(context, scope);
  const phrase = setApartPhrase(oneTime, housing, formatMoney);
  return phrase ? ` Plus ${phrase}, not counted.` : '';
}

/* ---------- one-time: "how much one-time this month?" ---------- */

function answerOneTime(context) {
  const { database } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = database.transactions.filter((transaction) => (
    transaction.date >= scope.from && transaction.date <= scope.to && hasOneTimePart(transaction)
  ));
  const oneTime = summarizeTransactions(database, transactions).oneTime;
  const purchases = transactions.filter((transaction) => oneTimeIn(transaction) > 0 && transaction.status !== 'reversed');
  const when = whenWords(scope.period, null);
  const understood = [INTENT_LABELS.oneTime, scope.period.chip];

  if (!purchases.length) {
    return { headline: `You had no one-time purchases${when}.`, understood, note: notesFor(context, scope) };
  }

  const verb = scope.underWay ? 'You’ve had' : 'You had';
  const rows = purchases.slice(0, MOST_TOP_ROWS).map((transaction) => ({
    label: `${transaction.merchant}, ${formatShortDate(transaction.date)}`,
    value: transaction.wasCategory ? `${formatMoney(oneTimeIn(transaction))} · was ${transaction.wasCategory}` : formatMoney(oneTimeIn(transaction)),
  }));
  return {
    headline: `${verb} ${formatMoney(oneTime)} in one-time purchases${when}, ${countOf(purchases.length, 'purchase')}. They are not counted in your regular spending.`,
    rows,
    understood,
    note: notesFor(context, scope, purchases.length > rows.length ? [`Showing ${rows.length} of ${purchases.length}.`] : []),
    transactionIds: purchases.map((transaction) => transaction.id),
    matchCount: purchases.length,
    activityHref: oneTimeActivityHref(database, scope, purchases),
  };
}

/** The Activity link for the one-time purchases in a range, only when its search finds exactly those. */
function oneTimeActivityHref(database, scope, purchases) {
  const query = `cat:"one-time" from:${scope.from} to:${scope.to}`;
  const search = parseSearch(query);
  if (search.problems.length) return null;
  const found = database.transactions.filter((transaction) => matchesSearch(transaction, search, database));
  const expected = new Set(purchases.map((transaction) => transaction.id));
  const isTheSame = found.length === expected.size && found.every((transaction) => expected.has(transaction.id));
  return isTheSame ? `/activity?q=${encodeURIComponent(query)}` : null;
}

/* ---------- show: "show me coffee last month" ---------- */

function answerShow(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const spent = totalSpending(database, transactions, parsed.subjects);
  const where = subjectWords(parsed.subjects, 'chip');
  const when = whenWords(scope.period, parsed.weekdayFilter);

  const headline = transactions.length
    ? `${countOf(transactions.length, 'transaction')}${where}${when}, ${formatMoney(spent)} in total.${plusSetApart(context, scope)}`
    : `No transactions${where}${when}.${plusSetApart(context, scope)}`;
  return {
    headline,
    understood: understoodList(INTENT_LABELS.show, parsed.subjects, [scope.period], parsed.weekdayFilter),
    note: notesFor(context, scope, transactions.some((transaction) => wantedSpending(transaction, parsed.subjects) < 0) ? ['The total has refunds taken off.'] : []),
    ...spendingEvidence(context, scope, transactions),
  };
}

/* ---------- count: "how many times did I go to Uber?" ---------- */

function answerCount(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const purchases = purchasesAmong(transactions, parsed.subjects);
  const where = subjectWords(parsed.subjects, 'chip');
  const when = whenWords(scope.period, parsed.weekdayFilter);

  const headline = purchases.length
    ? `You made ${countOf(purchases.length, 'purchase')}${where}${when}.`
    : `You made no purchases${where}${when}.`;

  const rows = [];
  if (purchases.length) {
    rows.push({ label: 'Spent in total', value: formatMoney(sumBy(purchases, (purchase) => purchase.amount)) });
    if (purchases.length > 1) {
      const dates = purchases.map((purchase) => purchase.transaction.date).sort();
      const gap = Math.round((daysBetween(dates[0], dates[dates.length - 1]) / (purchases.length - 1)) * 10) / 10;
      rows.push({ label: 'Average gap between purchases', value: `${gap} ${pluralWord(gap, 'day')}` });
    }
  }
  return {
    headline,
    rows,
    understood: understoodList(INTENT_LABELS.count, parsed.subjects, [scope.period], parsed.weekdayFilter),
    note: notesFor(context, scope, ['Refunds aren’t counted as purchases.']),
    ...spendingEvidence(context, scope, transactions),
  };
}

/* ---------- average: "average spend on groceries per week" ---------- */

/** The calendar months (as "2026-09") that touch a range of days, oldest first. */
function monthsTouching(from, to) {
  const months = [];
  for (let month = from.slice(0, 7); month <= to.slice(0, 7); month = addMonths(month, 1)) months.push(month);
  return months;
}

/** How many days in a range pass the weekday filter. */
function countDays(from, to, weekdayFilter) {
  let count = 0;
  for (let day = from; day <= to; day = addDays(day, 1)) {
    if (passesWeekdays(day, weekdayFilter)) count++;
  }
  return count;
}

function answerAverage(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const where = subjectWords(parsed.subjects);
  const when = whenWords(scope.period, parsed.weekdayFilter);

  // "Typical purchase at X": the middle value and the plain average of the purchases.
  if (parsed.options.perPurchase) {
    const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
    const purchases = purchasesAmong(transactions, parsed.subjects);
    if (!purchases.length) {
      return { headline: `There were no purchases${where}${when}, so there is no typical one.`, understood: understoodList(INTENT_LABELS.average, parsed.subjects, [scope.period], parsed.weekdayFilter, ['per purchase']), note: notesFor(context, scope) };
    }
    const amounts = purchases.map((purchase) => purchase.amount);
    const mean = roundToCents(sumBy(amounts) / amounts.length);
    const middle = roundToCents(median(amounts));
    return {
      headline: `Your average purchase${where}${when} is ${formatMoney(mean)}, and the median is ${formatMoney(middle)} (half of them cost less), across ${countOf(purchases.length, 'purchase')}.`,
      rows: [
        { label: 'Average purchase', value: formatMoney(mean) },
        { label: 'Median purchase', value: formatMoney(middle) },
        { label: 'Purchases', value: String(purchases.length) },
      ],
      understood: understoodList(INTENT_LABELS.average, parsed.subjects, [scope.period], parsed.weekdayFilter, ['per purchase']),
      note: notesFor(context, scope, ['Refunds aren’t counted as purchases.']),
      ...spendingEvidence(context, scope, transactions),
    };
  }

  const unit = parsed.options.perUnit;

  if (unit === 'month' || unit === 'year') return averagePerWholeMonths(context, scope, unit);

  // Per day or per week: the total over the days with data, divided by the days (or weeks) they make.
  // A weekday filter only narrows WHAT is added up. A week is still a week, so "per week on weekends" divides
  // by every calendar day in the range; only a per-day figure divides by just the days that pass the filter.
  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const spent = totalSpending(database, transactions, parsed.subjects);
  const dayCount = countDays(scope.from, scope.to, parsed.weekdayFilter);
  if (!dayCount) return { status: 'no-data', message: 'There are no matching days in that period to average over.' };

  const calendarDayCount = daysBetween(scope.from, scope.to) + 1;
  const weeks = Math.round((calendarDayCount / MOST_DAYS_IN_A_WEEK) * 10) / 10;
  const divisor = unit === 'week' ? calendarDayCount / MOST_DAYS_IN_A_WEEK : dayCount;
  const average = roundToCents(spent / divisor);
  const over = unit === 'week'
    ? `${weeks} ${pluralWord(weeks, 'week')} (${countOf(calendarDayCount, 'day')}, ${rangeInWords(scope.from, scope.to)})`
    : `${countOf(dayCount, 'day')} (${rangeInWords(scope.from, scope.to)})`;
  const filterNote = unit === 'week' && parsed.weekdayFilter
    ? [`Only ${parsed.weekdayFilter.only.replace(' only', '')} spending is added up, and it is spread over every week in the period.`]
    : [];

  return {
    headline: `You spend about ${formatMoney(average)} a ${unit}${where}${when}, averaged over ${over}.${plusSetApart(context, scope)}`,
    rows: [
      { label: 'Spent in total', value: formatMoney(spent) },
      { label: unit === 'week' ? 'Weeks averaged over' : 'Days averaged over', value: unit === 'week' ? String(weeks) : String(dayCount) },
    ],
    understood: understoodList(INTENT_LABELS.average, parsed.subjects, [scope.period], parsed.weekdayFilter, [`per ${unit}`]),
    note: notesFor(context, scope, filterNote),
    ...spendingEvidence(context, scope, transactions),
  };
}

/**
 * Per month (or per year): only whole months count. A month the history only partly covers, or that is
 * still under way, would pull the average down, so it's left out, and the note says which and why.
 */
function averagePerWholeMonths(context, scope, unit) {
  const { database, parsed, historyStart, today } = context;
  const period = scope.period;

  const touching = monthsTouching(scope.from, scope.to);
  const whole = [];
  const leftOut = [];
  for (const month of touching) {
    const firstDay = `${month}-01`;
    const lastDay = lastDayOfMonth(month);
    const insidePeriod = firstDay >= period.from && lastDay <= period.to;
    const fullyKnown = firstDay >= historyStart && lastDay <= today;
    if (insidePeriod && fullyKnown) whole.push(month);
    else if (lastDay > today) leftOut.push(`${formatMonthAndYear(month)} (still under way)`);
    else if (firstDay < historyStart) leftOut.push(`${formatMonthAndYear(month)} (your history starts partway through it)`);
    else leftOut.push(`${formatMonthAndYear(month)} (the period cuts it short)`);
  }

  if (!whole.length) {
    return { status: 'no-data', message: `There is no complete month in that period yet, so a monthly average would be a guess.${leftOut.length ? ` Left out: ${joinWithAnd(leftOut)}.` : ''}` };
  }

  const range = { from: `${whole[0]}-01`, to: lastDayOfMonth(whole[whole.length - 1]) };
  const transactions = spendingTransactionsIn(database, range, parsed.subjects, parsed.weekdayFilter)
    .filter((transaction) => whole.includes(transaction.month));
  const spent = totalSpending(database, transactions, parsed.subjects);

  const monthsPerUnit = unit === 'year' ? 12 : 1;
  const average = roundToCents((spent / whole.length) * monthsPerUnit);
  const where = subjectWords(parsed.subjects);
  const when = whenWords(period, parsed.weekdayFilter);
  const monthNames = whole.length > 3 ? `${formatMonthAndYear(whole[0])} to ${formatMonthAndYear(whole[whole.length - 1])}` : joinWithAnd(whole.map(formatMonthAndYear));

  const notes = [];
  if (leftOut.length) notes.push(`Whole months only. Left out: ${joinWithAnd(leftOut)}.`);
  if (period.isAllTime) notes.push(`All time means everything since your history starts, on ${formatDateWithYear(historyStart)}.`);
  if (unit === 'year') notes.push('A yearly figure here is the monthly average times 12.');

  return {
    headline: `You spend about ${formatMoney(average)} a ${unit}${where}${when}, averaged over ${countOf(whole.length, 'whole month')} (${monthNames}).${plusSetApart(context, range)}`,
    rows: [
      { label: 'Spent in those months', value: formatMoney(spent) },
      { label: 'Whole months averaged over', value: String(whole.length) },
    ],
    understood: understoodList(INTENT_LABELS.average, parsed.subjects, [period], parsed.weekdayFilter, [`per ${unit}`, 'whole months only']),
    note: notes.join(' '),
    ...spendingEvidence(context, scope, transactions, range),
  };
}

/* ---------- biggest: "biggest purchase this year" ---------- */

function answerBiggest(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const purchases = purchasesAmong(transactions, parsed.subjects)
    .sort((a, b) => b.amount - a.amount || (a.transaction.sortKey < b.transaction.sortKey ? 1 : -1));
  const where = subjectWords(parsed.subjects, 'chip');
  const when = whenWords(scope.period, parsed.weekdayFilter);
  const understood = understoodList(INTENT_LABELS.biggest, parsed.subjects, [scope.period], parsed.weekdayFilter);

  if (!purchases.length) {
    return { headline: `There were no purchases${where}${when}.`, understood, note: notesFor(context, scope) };
  }

  const shown = purchases.slice(0, BIGGEST_PURCHASES_LISTED);
  const top = shown[0];
  const merchantIsKnown = onlyMerchants(parsed.subjects);
  return {
    headline: `Your biggest purchase${where}${when} was ${formatMoney(top.amount)}${atMerchant(top.transaction, merchantIsKnown)} on ${formatDateWithYear(top.transaction.date)}.`,
    rows: shown.slice(1).map((purchase) => ({ label: `${merchantIsKnown ? '' : `${purchase.transaction.merchant}, `}${formatShortDate(purchase.transaction.date)}`, value: formatMoney(purchase.amount) })),
    understood,
    note: notesFor(context, scope),
    transactionIds: shown.map((purchase) => purchase.transaction.id),
    matchCount: transactions.length,
    activityHref: spendingEvidence(context, scope, transactions).activityHref,
  };
}

/* ---------- last: "when did I last go to Uber?" ---------- */

function answerLast(context) {
  const { database, parsed, today } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const purchases = purchasesAmong(transactions, parsed.subjects); // newest first, like the database
  const where = subjectWords(parsed.subjects, 'chip');
  const when = scope.period.isAllTime ? '' : whenWords(scope.period, parsed.weekdayFilter);
  const understood = understoodList(INTENT_LABELS.last, parsed.subjects, [scope.period], parsed.weekdayFilter);

  if (!purchases.length) {
    return { headline: `I can’t find a purchase${where}${scope.period.isAllTime ? ' in your history' : when}.`, understood, note: notesFor(context, scope) };
  }

  const latest = purchases[0];
  const merchantIsKnown = onlyMerchants(parsed.subjects);
  const daysAgo = daysBetween(latest.transaction.date, today);
  const ago = daysAgo === 0 ? 'today' : daysAgo === 1 ? 'yesterday' : `${daysAgo} days ago`;
  const rows = [];
  if (purchases.length > 1) {
    const before = purchases[1];
    rows.push({ label: 'The one before', value: `${formatMoney(before.amount)}${atMerchant(before.transaction, merchantIsKnown)}, ${formatShortDate(before.transaction.date)}` });
  }
  return {
    headline: `Your last purchase${where}${when} was ${formatMoney(latest.amount)}${atMerchant(latest.transaction, merchantIsKnown)} on ${formatDateWithYear(latest.transaction.date)} (${ago}).`,
    rows,
    understood,
    note: notesFor(context, scope),
    transactionIds: [latest.transaction.id],
    matchCount: transactions.length,
    activityHref: spendingEvidence(context, scope, transactions).activityHref,
  };
}

/* ---------- top: "where did my money go?" ---------- */

/**
 * Spending per merchant, counting only the parts of each transaction that the subjects include, so a split
 * purchase isn't counted in full under "groceries" and the shares add up to the total. Same shape as
 * spendingByMerchant: [{ merchant, total }], with the name as spelled on the first transaction seen.
 */
function merchantTotalsForSubjects(transactions, subjects) {
  const byMerchant = new Map();
  for (const transaction of transactions) {
    const key = merchantKey(transaction.merchant);
    if (!byMerchant.has(key)) byMerchant.set(key, { merchant: transaction.merchant, total: 0 });
    byMerchant.get(key).total += wantedSpending(transaction, subjects);
  }
  return [...byMerchant.values()].map((entry) => ({ merchant: entry.merchant, total: roundToCents(entry.total) }));
}

function answerTop(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = spendingTransactionsIn(database, scope, parsed.subjects, parsed.weekdayFilter);
  const total = totalSpending(database, transactions, parsed.subjects);
  const kind = parsed.options.topKind || 'categories';
  const rowCount = parsed.options.topCount || DEFAULT_TOP_ROWS;
  const where = subjectWords(parsed.subjects, 'chip');
  const when = whenWords(scope.period, parsed.weekdayFilter);
  const understood = understoodList(INTENT_LABELS.top, parsed.subjects, [scope.period], parsed.weekdayFilter, [kind === 'merchants' ? 'by merchant' : 'by category']);

  // One line per merchant or per category, biggest first. Only those with money left after refunds.
  let entries;
  if (kind === 'merchants') {
    const merchants = parsed.subjects.length ? merchantTotalsForSubjects(transactions, parsed.subjects) : spendingByMerchant(database, transactions);
    entries = merchants
      .filter((merchant) => merchant.total > 0)
      .map((merchant) => ({ label: merchant.merchant, amount: merchant.total, href: merchantHref(merchant.merchant) }))
      .sort((a, b) => b.amount - a.amount);
  } else {
    const byCategory = new Map();
    for (const transaction of transactions) {
      for (const part of transaction.parts) {
        if (!isAskedSpending(transaction, part, parsed.subjects) || !partIsWanted(transaction, part, parsed.subjects)) continue;
        byCategory.set(part.category, (byCategory.get(part.category) || 0) + -part.amount);
      }
    }
    entries = [...byCategory.entries()]
      .map(([category, amount]) => ({ label: category, amount: roundToCents(amount), href: categoryActivityHref(category, scope.from, scope.to) }))
      .filter((entry) => entry.amount > 0)
      .sort((a, b) => b.amount - a.amount);
  }

  if (!entries.length) {
    return { headline: `There was no spending${where}${when}.`, understood, note: notesFor(context, scope) };
  }

  const leader = entries[0];
  const share = total > 0 ? Math.round((leader.amount / total) * 100) : 0;
  const preposition = kind === 'merchants' ? 'at' : 'on';
  const verb = scope.underWay ? 'You’ve spent' : 'You spent';
  const rows = entries.slice(0, rowCount).map((entry) => ({
    label: entry.label,
    value: total > 0 ? `${formatMoney(entry.amount)} · ${Math.round((entry.amount / total) * 100)}%` : formatMoney(entry.amount),
    href: entry.href,
  }));
  const extraNote = parsed.options.topKind ? '' : ' Ask for “top merchants” to see places instead.';
  return {
    headline: `${verb} the most ${preposition} ${leader.label}${where}${soFar(scope)}${when}: ${formatMoney(leader.amount)}, ${share}% of the ${formatMoney(total)} in all.${plusSetApart(context, scope)}`,
    rows,
    understood,
    note: `${notesFor(context, scope)}${entries.length > rowCount ? ` Showing the top ${rowCount} of ${entries.length}.` : ''}${extraNote}`.trim(),
    ...spendingEvidence(context, scope, transactions),
  };
}

/* ---------- compare ---------- */

/** How a sum differs from another, in words: "$30.00 less (25% lower)". */
function differenceWords(first, second) {
  const change = roundToCents(second - first);
  if (Math.abs(change) < 0.005) return { text: 'the same amount', change: 0 };
  const percent = percentChange(first, change);
  const direction = change > 0 ? 'more' : 'less';
  const percentText = percent === null ? '' : ` (${Math.abs(percent)}% ${change > 0 ? 'higher' : 'lower'})`;
  return { text: `${formatMoney(Math.abs(change))} ${direction}${percentText}`, change, direction };
}

function answerCompare(context) {
  const { database, parsed, historyStart, today } = context;

  // Two periods ("March vs April"), or two subjects over one period ("coffee vs dining out this year").
  const comparingPeriods = parsed.periods.length === 2;
  const periods = comparingPeriods ? parsed.periods : [parsed.periods[0] || allTimePeriod(historyStart, today)];
  const scopes = periods.map((period) => scopeOf(period, historyStart, today));
  const outside = scopes.find((scope) => scope.status !== 'ok');
  if (outside) return noDataAnswer(outside, historyStart, today);

  const sides = comparingPeriods
    ? scopes.map((scope) => ({ scope, subjects: parsed.subjects, name: scope.period.noun, phrase: `${scope.period.inPhrase}${soFar(scope)}` }))
    : parsed.subjects.map((subject) => ({ scope: scopes[0], subjects: [subject], name: subject.short, phrase: subject.onPhrase }));
  if (sides.length !== 2) return { status: 'not-understood', message: 'To compare, give me two periods (“March vs April”) or two things (“coffee vs dining out this year”).', suggestions: [] };

  for (const side of sides) {
    side.transactions = spendingTransactionsIn(database, side.scope, side.subjects, parsed.weekdayFilter);
    side.spent = totalSpending(database, side.transactions, side.subjects);
  }
  const [first, second] = sides;
  const difference = differenceWords(first.spent, second.spent);

  const days = parsed.weekdayFilter ? ` (${parsed.weekdayFilter.only})` : '';
  const where = comparingPeriods ? subjectWords(parsed.subjects) : '';
  const periodWords = comparingPeriods ? '' : ` ${periods[0].inPhrase}${soFar(scopes[0])}`;
  const percentOf = (base, change) => {
    const percent = percentChange(base, change);
    return percent === null ? '' : `, ${Math.abs(percent)}% ${change > 0 ? 'higher' : 'lower'}`;
  };

  let headline;
  if (parsed.options.whichWay && difference.change === 0) {
    headline = `You spent the same on both: ${formatMoney(first.spent)}${where}${periodWords}${days}.`;
  } else if (parsed.options.whichWay) {
    // The straight answer to "did I spend more on X or Y": the side that wins, then the other for comparison.
    const direction = parsed.options.whichWay;
    const winner = (direction === 'more') === (second.spent > first.spent) ? second : first;
    const other = winner === first ? second : first;
    const gap = roundToCents(Math.abs(second.spent - first.spent));
    const change = roundToCents(winner.spent - other.spent);
    headline = `You spent ${direction} ${winner.phrase}${where}: ${formatMoney(winner.spent)}, against ${formatMoney(other.spent)} ${other.phrase}${periodWords}${days} (${formatMoney(gap)} ${change > 0 ? 'more' : 'less'}${percentOf(other.spent, change)}).`;
  } else if (difference.change === 0) {
    headline = `You spent ${formatMoney(first.spent)}${where} ${first.phrase} and the same ${second.phrase}${periodWords}${days}.`;
  } else {
    headline = `You spent ${formatMoney(first.spent)}${where} ${first.phrase} and ${formatMoney(second.spent)} ${second.phrase}${periodWords}${days}: ${difference.text} ${second.phrase} than ${first.phrase}.`;
  }
  if (comparingPeriods) headline += plusSetApartInBoth(context, first, second);

  const rows = [
    { label: capitalize(first.name), value: formatMoney(first.spent) },
    { label: capitalize(second.name), value: formatMoney(second.spent) },
    { label: 'Difference', value: difference.change === 0 ? 'None' : `${difference.change > 0 ? '+' : '−'}${formatMoney(Math.abs(difference.change))}` },
  ];

  // For two whole months or semesters (or one of each) the Compare page shows everything side by side,
  // so the rows link to it, with each period written the way Compare's address bar takes it.
  const compareTexts = comparingPeriods ? periods.map((period) => period.month || period.semester) : [];
  const notes = [];
  if (compareTexts.length === 2 && compareTexts.every(Boolean)) {
    const href = compareHref(compareTexts[0], compareTexts[1]);
    rows[0].href = href;
    rows[1].href = href;
    // A summer isn't a semester (finance/semesters.js), so two periods with a summer among them are "periods".
    const allSemesters = periods.every((period) => period.semester && !period.semester.startsWith('summer-'));
    const kinds = periods.every((period) => period.month) ? 'months' : allSemesters ? 'semesters' : 'periods';
    if (parsed.subjects.length) notes.push(`The Compare page shows all spending for those ${kinds}, not only the part you asked about.`);
  }
  if (comparingPeriods) {
    for (const scope of scopes) {
      if (scope.startsBeforeHistory) notes.push(`Your history starts ${formatShortDate(historyStart)}, so ${scope.period.noun} covers ${rangeInWords(scope.from, scope.to)}.`);
    }
    for (const scope of scopes) {
      if (scope.underWay) notes.push(`${capitalize(scope.period.noun)} isn’t over yet, so it covers only ${rangeInWords(scope.from, scope.to)}, and the two periods aren’t the same length.`);
    }
  } else {
    if (scopes[0].startsBeforeHistory || scopes[0].underWay) notes.push(...coverageNotes(scopes[0], historyStart));
    const overlap = first.transactions.some((transaction) => second.transactions.includes(transaction));
    if (overlap) notes.push('Some spending belongs to both, so the two overlap.');
    if (scopes[0].period.isAllTime) notes.push(`All time means everything since your history starts, on ${formatDateWithYear(historyStart)}.`);
  }

  return {
    headline,
    rows,
    understood: understoodList(INTENT_LABELS.compare, comparingPeriods ? parsed.subjects : [], periods, parsed.weekdayFilter, comparingPeriods ? [] : [`${first.name} against ${second.name}`]),
    note: notes.filter(Boolean).join(' '),
  };
}

/**
 * " Plus $389.00 one-time in March and $0.00 in April, not counted." under a comparison of two periods,
 * when either had one-time purchases (a period with none is still named, so the sentence is easy to read).
 * Housing gets the same, joined with "and": " Plus $389.00 one-time in March and $0.00 in April, and $1,200.00
 * housing in March and $1,200.00 in April, not counted."
 */
function plusSetApartInBoth(context, first, second) {
  const firstAmounts = setApartOfPeriod(context, first.scope);
  const secondAmounts = setApartOfPeriod(context, second.scope);
  // Refunds can outweigh them in a period; that period adds nothing, not a negative amount.
  const inBoth = (word, amountFirst, amountSecond) => {
    const firstAmount = Math.max(amountFirst, 0);
    const secondAmount = Math.max(amountSecond, 0);
    if (firstAmount < 0.004 && secondAmount < 0.004) return '';
    return `${formatMoney(firstAmount)} ${word} ${first.phrase} and ${formatMoney(secondAmount)} ${second.phrase}`;
  };
  const parts = [inBoth('one-time', firstAmounts.oneTime, secondAmounts.oneTime), inBoth('housing', firstAmounts.housing, secondAmounts.housing)].filter(Boolean);
  return parts.length ? ` Plus ${parts.join(', and ')}, not counted.` : '';
}

/* ---------- money in, invested, saved ---------- */

/**
 * Puts the period at the front of a money-in sentence, which avoids "came in in March":
 *   "In March 2026, $1,000.00 came in."   "So far this month, $1,000.00 has come in."
 */
function moneyInSentence(scope, pastSentence, underWaySentence) {
  const when = scope.period.inPhrase;
  if (scope.underWay) return `So far ${when}, ${underWaySentence}.`;
  return `${capitalize(when)}, ${pastSentence}.`;
}

function answerMoneyIn(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = database.transactions.filter((transaction) => transaction.date >= scope.from && transaction.date <= scope.to);
  const totals = summarizeTransactions(database, transactions);
  const understood = understoodList(INTENT_LABELS.moneyIn, parsed.subjects, [scope.period], null);

  // Narrowed to a category (Family Support, Interest...): add up only those.
  if (parsed.subjects.length) {
    const names = new Set(parsed.subjects.flatMap((subject) => [...subject.categoryNames]));
    const amount = roundToCents(sumBy([...names], (name) => totals.moneyInByCategory.get(name) || 0));
    const matching = transactions.filter((transaction) => transaction.parts.some((part) => names.has(part.category) && (part.kind === 'family' || part.kind === 'income')));
    return {
      headline: `${moneyInSentence(scope, `${formatMoney(amount)} came in${subjectWords(parsed.subjects, 'chip')}`, `${formatMoney(amount)} has come in${subjectWords(parsed.subjects, 'chip')}`)}`,
      understood,
      note: notesFor(context, scope),
      transactionIds: matching.map((transaction) => transaction.id),
      matchCount: matching.length,
      activityHref: buildActivityHref({ subjects: parsed.subjects, from: scope.from, to: scope.to, weekdayFilter: null, extraTerms: ['type:in', ''], expectedIds: matching.map((transaction) => transaction.id) }, database),
    };
  }

  const matching = transactions.filter((transaction) => transaction.parts.some((part) => part.kind === 'family' || part.kind === 'income'));
  const otherIncome = roundToCents(totals.moneyIn - totals.familySupport);
  return {
    headline: moneyInSentence(scope, `${formatMoney(totals.moneyIn)} came in`, `${formatMoney(totals.moneyIn)} has come in`),
    rows: [
      { label: 'Family Support', value: formatMoney(totals.familySupport) },
      { label: 'Other money in', value: formatMoney(otherIncome) },
    ],
    understood,
    note: notesFor(context, scope, ['Money in is family support and income. Transfers between your accounts, tuition passed through and refunds aren’t counted.']),
    transactionIds: matching.map((transaction) => transaction.id),
    matchCount: matching.length,
    activityHref: buildActivityHref({ subjects: [], from: scope.from, to: scope.to, weekdayFilter: null, extraTerms: ['type:in'], expectedIds: matching.map((transaction) => transaction.id) }, database),
  };
}

function answerInvested(context) {
  const { database } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = database.transactions.filter((transaction) => transaction.date >= scope.from && transaction.date <= scope.to);
  const invested = summarizeTransactions(database, transactions).invested;
  const matching = transactions.filter((transaction) => transaction.parts.some((part) => part.kind === 'invest'));
  const when = whenWords(scope.period, null);

  return {
    headline: invested === 0 && !matching.length
      ? `You didn’t move any money to investments${when}.`
      : `${scope.underWay ? 'You’ve moved' : 'You moved'} ${formatMoney(invested)} to investments${soFar(scope)}${when}.`,
    understood: understoodList(INTENT_LABELS.invested, [], [scope.period], null),
    note: notesFor(context, scope, ['Money moved to investments isn’t counted as spending.']),
    transactionIds: matching.map((transaction) => transaction.id),
    matchCount: matching.length,
    activityHref: buildActivityHref({ subjects: [], from: scope.from, to: scope.to, weekdayFilter: null, extraTerms: ['type:invest'], expectedIds: matching.map((transaction) => transaction.id) }, database),
  };
}

function answerSaved(context) {
  const { database, parsed } = context;
  const { scope, failure } = singleScope(context);
  if (failure) return failure;

  const transactions = database.transactions.filter((transaction) => transaction.date >= scope.from && transaction.date <= scope.to);
  const totals = summarizeTransactions(database, transactions);
  const when = whenWords(scope.period, null);

  let headline;
  const left = formatMoney(Math.abs(totals.net));
  // "Went out" is everything: one-time purchases and housing are money out too, so the sum adds up.
  const wentOut = formatMoney(totals.spent + totals.oneTime + totals.housing);
  if (parsed.options.yesNo) {
    headline = totals.net < 0
      ? `Yes. You spent ${left} more than came in${when}.`
      : `No. ${formatMoney(totals.moneyIn)} came in and ${wentOut} went out${when}, so ${left} was left over.`;
  } else if (totals.net >= 0) {
    headline = `${scope.underWay ? 'You’re' : 'You were'} ${left} ahead${soFar(scope)}${when}: ${formatMoney(totals.moneyIn)} came in and ${wentOut} went out.`;
  } else {
    headline = `You spent ${left} more than came in${soFar(scope)}${when}: ${formatMoney(totals.moneyIn)} came in and ${wentOut} went out.`;
  }

  return {
    headline,
    rows: [
      { label: 'Money in', value: formatMoney(totals.moneyIn) },
      { label: 'Spending', value: formatMoney(totals.spent) },
      ...(totals.oneTime > 0.004 ? [{ label: 'One-time', value: formatMoney(totals.oneTime) }] : []),
      ...(totals.housing > 0.004 ? [{ label: 'Housing', value: formatMoney(totals.housing) }] : []),
      { label: totals.net >= 0 ? 'Left over' : 'Short by', value: left },
    ],
    understood: understoodList(INTENT_LABELS.saved, [], [scope.period], null),
    note: notesFor(context, scope, [savedNote(totals)]),
  };
}

/** The explanation under a "saved / left over" answer. One-time purchases and housing are in it, and it says so. */
function savedNote(totals) {
  let setApartSentence = '';
  if (totals.oneTime > 0.004 && totals.housing > 0.004) setApartSentence = ' One-time purchases and housing count here too.';
  else if (totals.oneTime > 0.004) setApartSentence = ' One-time purchases count here too.';
  else if (totals.housing > 0.004) setApartSentence = ' Housing counts here too.';
  return `“Saved” here means money in minus spending.${setApartSentence} Tuition passed through, transfers between your accounts and money moved to investments aren’t counted either way.`;
}

/* ---------- spendable, subscriptions, budget ---------- */

function answerSpendable(context) {
  const { database } = context;
  const money = spendableMoney(database);
  return {
    headline: `You can spend about ${formatMoney(money.spendable)} and still pay every card off in full.`,
    rows: [
      { label: 'Cash in your bank accounts', value: formatMoney(money.cash), href: '/spendable' },
      { label: 'Owed on your cards', value: formatMoney(money.owed), href: '/spendable' },
    ],
    understood: [INTENT_LABELS.spendable, 'right now'],
    note: 'Spendable is the cash in your bank accounts minus what your cards owe. It’s as of your last sync.',
  };
}

function answerSubscriptions(context) {
  const { database, today } = context;
  const recurring = findRecurring(database, { today });
  const active = recurring.filter((item) => !item.isLapsed);
  const lapsed = recurring.length - active.length;
  const understood = [INTENT_LABELS.subscriptions, 'across all your history'];

  if (!active.length) {
    return { headline: 'I haven’t found any subscriptions or regular bills in your history yet.', understood, note: 'They show up once a charge has come back on a schedule a couple of times.' };
  }

  const perMonth = roundToCents(sumBy(active, (item) => item.monthlyCost));
  const perYear = roundToCents(sumBy(active, (item) => item.yearlyCost));
  const rows = active.slice(0, SUBSCRIPTION_ROWS_LISTED).map((item) => ({
    label: item.merchant,
    value: `${formatMoney(item.typicalAmount)} ${item.cadence}`,
    href: merchantHref(item.merchant),
  }));
  const notes = ['Found from charges that keep coming back at a steady rhythm, so a brand-new subscription may be missing.'];
  if (lapsed) notes.push(`Not counting ${countOf(lapsed, 'charge')} that ${lapsed === 1 ? 'has' : 'have'} probably been cancelled.`);
  if (active.length > SUBSCRIPTION_ROWS_LISTED) notes.push(`Showing the biggest ${SUBSCRIPTION_ROWS_LISTED} of ${active.length}.`);

  return {
    headline: `You have ${active.length} ${active.length === 1 ? 'subscription or regular bill' : 'subscriptions or regular bills'}, about ${formatMoney(perMonth)} a month or ${formatMoney(perYear)} a year.`,
    rows,
    understood,
    note: notes.join(' '),
  };
}

function answerBudget(context) {
  const { database, parsed, budgets, today } = context;
  const period = parsed.periods[0];
  if (period && !period.month) {
    return { status: 'not-understood', message: 'Budgets are monthly, so ask about one month, like “this month” or “in September”.', suggestions: [] };
  }
  const month = period ? period.month : today.slice(0, 7);
  const monthLabel = period ? period.inPhrase : 'this month';
  const understood = [INTENT_LABELS.budget, ...parsed.subjects.map((subject) => subject.chip), `for ${formatMonthAndYear(month)}`];

  const hasTotal = Number(budgets?.total) > 0;
  const hasCategory = Object.values(budgets?.categories || {}).some((limit) => Number(limit) > 0);
  if (!hasTotal && !hasCategory) {
    return { headline: 'You haven’t set any budgets yet, so there’s nothing to check against.', understood, note: 'Set a monthly limit from the Budgets card on Overview.' };
  }

  const progress = budgetProgress(database, budgets, month, { today });
  const describeRow = (row) => {
    const status = { over: 'over budget', 'heading-over': 'heading over', close: 'close to the limit', fine: 'within budget' }[row.status];
    return `${formatMoney(row.spent)} of ${formatMoney(row.limit)}, ${status}`;
  };

  if (parsed.subjects.length) {
    const name = parsed.subjects[0].name;
    const row = progress.categories.find((candidate) => candidate.name === name);
    if (!row) return { headline: `You haven’t set a budget for ${name}.`, understood, note: 'Set one from the Budgets card on Overview.' };
    const pace = row.projected === null ? '' : `, and you’re on pace for ${formatMoney(row.projected)}`;
    const subjectVerdict = parsed.options.yesNo ? (row.left < 0 ? 'Yes. ' : 'No. ') : '';
    return {
      headline: subjectVerdict + (row.left < 0
        ? `You’re ${formatMoney(-row.left)} over your ${name} budget ${monthLabel}: ${formatMoney(row.spent)} of ${formatMoney(row.limit)}.`
        : `You’ve spent ${formatMoney(row.spent)} of your ${formatMoney(row.limit)} ${name} budget ${monthLabel}, with ${formatMoney(row.left)} left${pace}.`),
      understood,
      note: progress.isCurrentMonth ? `Day ${progress.dayOfMonth} of ${progress.daysInMonth}.` : '',
    };
  }

  const rows = [progress.total, ...progress.categories].filter(Boolean);
  const over = rows.filter((row) => row.status === 'over');
  const verdict = parsed.options.yesNo ? (over.length ? 'Yes. ' : 'No. ') : '';
  // Categories that are over, said by name and amount: "Groceries is $12.00 over".
  const overCategories = progress.categories.filter((row) => row.status === 'over');
  const categoriesOverWords = overCategories.length
    ? `${joinWithAnd(overCategories.map((row) => `${row.name} ${overCategories.length === 1 ? 'is' : 'are'} ${formatMoney(-row.left)} over`))}`
    : '';
  let headline;
  if (progress.total) {
    const totalIsOver = progress.total.left < 0;
    if (totalIsOver) {
      headline = `You’re ${formatMoney(-progress.total.left)} over your ${formatMoney(progress.total.limit)} budget ${monthLabel}${categoriesOverWords ? `, and ${categoriesOverWords}` : ''}.`;
    } else if (categoriesOverWords) {
      // The total is fine but a category is not: say both, so "Yes." isn't followed by a sentence that sounds like "No."
      headline = `Your overall budget is fine, but ${categoriesOverWords} ${monthLabel}.`;
    } else {
      headline = `You’ve spent ${formatMoney(progress.total.spent)} of your ${formatMoney(progress.total.limit)} budget ${monthLabel}, with ${formatMoney(progress.total.left)} left.`;
    }
  } else {
    headline = over.length
      ? `You’re over budget on ${joinWithAnd(over.map((row) => row.name))} ${monthLabel}.`
      : `You’re within all ${countOf(rows.length, 'budget')} ${monthLabel}.`;
  }
  return {
    headline: `${verdict}${headline}`,
    rows: rows.map((row) => ({ label: row.name, value: describeRow(row) })),
    understood,
    note: progress.isCurrentMonth ? `Day ${progress.dayOfMonth} of ${progress.daysInMonth}.` : '',
  };
}

/* -------------------------------------------------------------------------- */
/* Example questions                                                          */
/* -------------------------------------------------------------------------- */

const EXAMPLES_SHOWN = 6;

/**
 * Questions built from this person's own top merchant, top category and recent months. They aren't checked
 * (see exampleQuestions); this is also what "I didn’t understand" offers as things to try.
 */
function candidateExamples(database, today) {
  const history = firstTransactionDate(database);
  const historyEnd = today;
  const transactions = history ? database.transactions.filter((transaction) => transaction.date <= historyEnd) : [];

  const merchants = spendingByMerchant(database, transactions).filter((merchant) => merchant.total > 0);
  const topMerchant = merchants[0]?.merchant;
  const secondMerchant = merchants[1]?.merchant || topMerchant;

  const byCategory = [...summarizeTransactions(database, transactions).spentByCategory.entries()].filter(([, amount]) => amount > 0).sort((a, b) => b[1] - a[1]);
  const topCategory = byCategory[0]?.[0];
  const secondCategory = byCategory[1]?.[0];

  const months = [...new Set(transactions.map((transaction) => transaction.month))].sort();
  const latestMonth = months[months.length - 1];
  const previousMonth = months.length > 1 ? months[months.length - 2] : null;

  const examples = [];
  if (topCategory) examples.push(`How much did I spend on ${topCategory} this year?`);
  if (topMerchant && previousMonth && latestMonth) examples.push(`${topMerchant} in ${formatMonthName(previousMonth)} vs ${formatMonthName(latestMonth)}`);
  if (secondMerchant) examples.push(`When did I last go to ${secondMerchant}?`);
  if (previousMonth) examples.push(`Where did my money go in ${formatMonthName(previousMonth)}?`);
  if (topCategory && secondCategory) examples.push(`Did I spend more on ${topCategory} or ${secondCategory}?`);
  if (topMerchant) examples.push(`How many times did I go to ${topMerchant}?`);
  examples.push('What was my biggest purchase this year?');
  if (topCategory) examples.push(`Average spend on ${topCategory} per week`);
  examples.push('How much can I spend?');
  examples.push('What subscriptions do I have?');
  examples.push('How much did I spend this month?');
  return examples;
}

/**
 * Six example questions for this person, each one checked to be answerable with their data.
 * exampleQuestions(database, { today }) → ['How much did I spend on Dining Out this year?', 'Campus Burrito in September vs October', …]
 */
export function exampleQuestions(database, { today = referenceDate(database) } = {}) {
  const chosen = [];
  for (const question of candidateExamples(database, today)) {
    if (answerQuestion(question, database, { today }).status === 'answered') chosen.push(question);
    if (chosen.length === EXAMPLES_SHOWN) break;
  }
  return chosen;
}
