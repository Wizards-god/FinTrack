// The word lists and small text helpers that "Ask your money" reads a question with: which words carry no
// meaning, which words have a job in a question, what a month is called when typed, everyday words for a
// category, and the helpers that turn a text into comparable words.
// The same as the first part of public/js/finance/ask.js (settings, word lists and "Reading words").

package me.parjanya.fintrack.core.finance.ask

import java.text.Normalizer
import java.util.regex.Pattern

/* -------------------------------------------------------------------------- */
/* Settings and word lists                                                    */
/* -------------------------------------------------------------------------- */

/** The question box allows this many characters. */
internal const val MAX_QUESTION_LENGTH = 200

/** "top merchants" lists five... */
internal const val DEFAULT_TOP_ROWS = 5

/** ...or as many as you ask for ("top 8"), up to this. */
internal const val MOST_TOP_ROWS = 10

/** "biggest purchase" shows the winner and two runners-up. */
internal const val BIGGEST_PURCHASES_LISTED = 3
internal const val SUBSCRIPTION_ROWS_LISTED = 8

/** "did you mean" offers at most this many. */
internal const val MOST_SUGGESTIONS = 3

/** Words shorter than this aren't corrected ("ab" could be anything). */
internal const val SHORTEST_WORD_TO_CORRECT = 3

/** "at Uber, Lyft and Via and 2 more". */
internal const val MOST_MERCHANT_NAMES_IN_A_CHIP = 3

/** Merchant names longer than this many words aren't split into pieces. */
internal const val LONGEST_NAME_PHRASE_TO_PROTECT = 6
internal const val MOST_DAYS_IN_A_WEEK = 7

/** A four-digit number counts as a year only between these. */
internal const val FIRST_YEAR_ALLOWED = 1900
internal const val LAST_YEAR_ALLOWED = 2099

/**
 * The words for a season in a question, and the season each one means (Semesters.kt). "autumn" is fall:
 * a semester's key is still "fall-2026", never "autumn-2026".
 */
internal val SEASON_KEYS: Map<String, String> = linkedMapOf("fall" to "fall", "autumn" to "fall", "spring" to "spring", "summer" to "summer")
internal val SEASON_PATTERN: String = SEASON_KEYS.keys.joinToString("|")

/** "last 5000 days" is a typo, not a question. */
internal const val MOST_UNITS_BACK = 1000

/** Words that carry no meaning of their own. They are dropped before we look for the subject. */
internal val FILLER_WORDS: Set<String> = setOf(
    "a", "an", "the", "i", "me", "my", "mine", "we", "our", "us", "you", "your", "ive", "im", "id", "ill", "weve",
    "did", "didnt", "do", "does", "dont", "doesnt", "done", "doing", "have", "has", "had", "havent", "having", "am", "is", "isnt",
    "are", "arent", "was", "wasnt", "were", "be", "been", "being", "to", "of", "for", "on", "at", "in", "from", "with", "by",
    "during", "about", "over", "all", "any", "please", "pls", "hey", "hi", "hello", "ok", "okay", "thanks", "thank", "can",
    "could", "would", "will", "should", "may", "might", "tell", "give", "what", "whats", "which", "how", "hows", "much", "many",
    "there", "that", "thats", "this", "these", "those", "it", "its", "so", "far", "just", "also", "ever", "then", "up", "now",
    "right", "currently", "total", "altogether", "overall", "spend", "spent", "spending", "spends", "pay", "paid", "paying",
    "pays", "buy", "bought", "buying", "buys", "purchase", "purchases", "purchased", "go", "went", "going", "gone", "goes",
    "get", "got", "order", "ordered", "orders", "visit", "visits", "visited", "times", "time", "money", "dollars", "bucks",
    "thing", "things", "stuff", "expense", "expenses", "cost", "costs", "charge", "charges", "payment", "payments",
    "transaction", "transactions", "per", "each", "every", "who", "why", "still", "again",
    "let", "lets", "see", "look", "find", "check", "between", "ago", "wheres", "put", "into",
)

/** A word that can close a subject without changing it: "grocery bill" asks about groceries. */
internal val TRAILING_NOUNS: Set<String> = setOf("bill", "bills")

/** Words that join two subjects ("coffee and dining out") ... */
internal val JOINING_WORDS_WHEN_ADDING: Set<String> = setOf("and", "or", "plus")

/** ...or set them against each other ("coffee vs tea"). */
internal val JOINING_WORDS_WHEN_COMPARING: Set<String> = setOf("and", "or", "plus", "vs", "versus", "against", "than")

/**
 * Words with a job in a question. A merchant called "Top Shop" or "May’s Bakery" must not have these read
 * as part of the question, and a one-word merchant that IS one of these (a shop called "Total") can't be
 * told apart from the question word, so it isn't set aside.
 * "last" and "first" are here so that "Last Call Bar" is protected as a name; "when" and "where" are here
 * (and not in FILLER_WORDS) because they change the question: "when did I go to Uber" is not a total.
 */
internal val QUESTION_WORDS: List<String> = listOf(
    "top", "biggest", "largest", "average", "typical", "budget", "left", "count", "invest", "invested", "save", "saved",
    "net", "income", "week", "weeks", "day", "days", "month", "months", "year", "years", "today", "yesterday", "since",
    "vs", "versus", "more", "less", "balance", "subscription", "subscriptions", "recurring", "weekend", "weekends",
    "weekday", "weekdays", "and", "or", "than", "show", "list", "compare", "most", "least", "recent", "latest", "next",
    "last", "first", "when", "where",
)

/** What each month is called when typed, mapped to its number. */
internal val MONTH_NUMBERS: Map<String, Int> = linkedMapOf(
    "january" to 1, "jan" to 1, "february" to 2, "feb" to 2, "march" to 3, "mar" to 3, "april" to 4, "apr" to 4, "may" to 5,
    "june" to 6, "jun" to 6, "july" to 7, "jul" to 7, "august" to 8, "aug" to 8, "september" to 9, "sept" to 9, "sep" to 9,
    "october" to 10, "oct" to 10, "november" to 11, "nov" to 11, "december" to 12, "dec" to 12,
)

/** The month names as one pattern, longest first so "march" is tried before "mar" (equal lengths keep their order). */
internal val MONTH_PATTERN: String = MONTH_NUMBERS.keys.sortedByDescending { name -> name.length }.joinToString("|")

/** Weekday names in the order the website's Date.getDay() counts them: Sunday is 0. */
internal val WEEKDAY_NAMES: List<String> = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
internal val WEEKEND_DAYS: List<Int> = listOf(0, 6)
internal val WEEKDAY_DAYS: List<Int> = listOf(1, 2, 3, 4, 5)

/** Small number words, so "last two weeks" works as well as "last 2 weeks". */
internal val NUMBER_WORDS: Map<String, Int> = linkedMapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
    "ten" to 10, "eleven" to 11, "twelve" to 12, "a" to 1, "an" to 1, "couple" to 2,
)

/**
 * Everyday words for a category, and the category they mean. Only used when the category exists.
 * A merchant with exactly that name wins over the alias (a café really called "Coffee").
 */
internal val CATEGORY_ALIASES: Map<String, String> = linkedMapOf(
    "eating out" to "Dining Out", "eat out" to "Dining Out", "ate out" to "Dining Out", "restaurants" to "Dining Out",
    "restaurant" to "Dining Out", "dining" to "Dining Out", "takeout" to "Dining Out",
    "take out" to "Dining Out", "fast food" to "Dining Out",
    "coffee" to "Coffee & Snacks", "snacks" to "Coffee & Snacks", "snack" to "Coffee & Snacks", "cafe" to "Coffee & Snacks",
    "rent" to "Housing", "laundry" to "Housing",
    "movies" to "Entertainment", "movie" to "Entertainment", "games" to "Entertainment", "concerts" to "Entertainment",
    "clothes" to "Clothing", "clothing" to "Clothing", "shoes" to "Clothing",
    "gas" to "Transport", "rides" to "Transport", "ride" to "Transport", "bus" to "Transport", "transit" to "Transport",
    "fuel" to "Transport",
    "flights" to "Travel", "flight" to "Travel", "hotel" to "Travel", "hotels" to "Travel", "trips" to "Travel",
    "groceries" to "Groceries", "grocery" to "Groceries", "gym" to "Health & Fitness", "pharmacy" to "Health & Fitness",
    "medicine" to "Health & Fitness",
    "books" to "Education", "textbooks" to "Education", "school" to "Education",
    "subscriptions" to "Bills & Subscriptions", "bills" to "Bills & Subscriptions", "bill" to "Bills & Subscriptions",
    "family" to "Family Support", "interest" to "Interest", "bonus" to "Bonuses & Rewards", "bonuses" to "Bonuses & Rewards",
    "rewards" to "Bonuses & Rewards",
    "paybacks" to "Paybacks",
)

/** Words that mean "everything" when they are the whole subject. */
internal val WHOLE_SPENDING_WORDS: Set<String> = setOf("spending", "everything", "anything", "all")

/** Words with a job in a question, which no name can be made of: see RESERVED_WORDS use in the catalog. */
internal val RESERVED_WORDS: Set<String> = buildSet {
    addAll(FILLER_WORDS)
    addAll(QUESTION_WORDS)
    addAll(MONTH_NUMBERS.keys)
    addAll(WEEKDAY_NAMES)
    addAll(WEEKDAY_NAMES.map { name -> "${name}s" })
    addAll(listOf("vs", "versus", "against"))
}

private const val OPEN_QUOTE = '‘' // ‘
private const val CLOSE_QUOTE = '’' // ’

/** Wraps text in curly single quotes: quoted("whey") → ‘whey’. */
internal fun quoted(text: String): String = "$OPEN_QUOTE$text$CLOSE_QUOTE"

/* -------------------------------------------------------------------------- */
/* Reading words                                                              */
/* -------------------------------------------------------------------------- */

/**
 * What JavaScript's \s (and trim) count as a space. Java's own \s is a shorter list, so the characters are
 * written out: tab, line feed, vertical tab, form feed, carriage return, space, no-break space, and the
 * other Unicode spaces.
 */
private const val JAVASCRIPT_SPACES = "\\t\\n\\u000B\\u000C\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"

// "Oct 5, 2026" → "oct 5 2026": a comma and spaces between a digit and a four-digit year. Written with [0-9] and an
// explicit "not a word character" check (instead of \d and \b) so they mean the same thing for every character.
private val COMMA_BEFORE_YEAR = Regex("([0-9]),[$JAVASCRIPT_SPACES]*([0-9]{4})(?![A-Za-z0-9_])")
private val THOUSANDS_COMMA = Regex("([0-9]),([0-9]{3})(?![A-Za-z0-9_])")
private val ACCENT_MARKS = Regex("[\\u0300-\\u036f]")
private val APOSTROPHES = Regex("[‘’´`']")
private val NOT_A_PLAIN_CHARACTER = Regex("[^a-z0-9\\-.$%]")
private val DOT_NOT_BETWEEN_DIGITS = Regex("(?<![0-9])\\.|\\.(?![0-9])")
private val HYPHEN_NOT_BETWEEN_DIGITS = Regex("(?<![0-9])-|-(?![0-9])")
private val RUNS_OF_SPACES = Regex(" +")

/**
 * Lower-cases the text and keeps only letters and digits, so the same name always reads the same:
 * normalizeText("May’s Bakery?") → "mays bakery". A "-" or "." between digits stays, which keeps
 * dates ("2026-10-05") and decimals together. "&" becomes the word "and", so "Coffee & Snacks" and
 * "coffee and snacks" are the same thing. Accents are dropped ("Café" → "cafe"). A "$" stays, so "$2000" is never mistaken for the year 2000.
 */
fun normalizeText(text: String?): String {
    var cleaned = (text ?: "").lowercase()
    // Strip accents: "é" is split into "e" plus a combining mark (U+0300 to U+036F) and the mark is dropped,
    // so "cafe rio" finds "Café Rio" and "muller" finds "Müller Drogerie".
    cleaned = Normalizer.normalize(cleaned, Normalizer.Form.NFD).replace(ACCENT_MARKS, "")
    cleaned = cleaned.replace(APOSTROPHES, "") // May’s → mays, what’s → whats
    cleaned = cleaned.replace("&", " and ")
    cleaned = cleaned.replace(COMMA_BEFORE_YEAR, "$1 $2") // "Oct 5, 2026" → "oct 5 2026"
    cleaned = cleaned.replace(THOUSANDS_COMMA, "$1$2") // "1,200" → "1200"
    cleaned = cleaned.replace(",", " and ") // "coffee, tea" → "coffee and tea"
    cleaned = cleaned.replace(NOT_A_PLAIN_CHARACTER, " ")
    cleaned = cleaned.replace(DOT_NOT_BETWEEN_DIGITS, " ") // a dot only counts between digits
    cleaned = cleaned.replace(HYPHEN_NOT_BETWEEN_DIGITS, " ") // and so does a hyphen
    return cleaned.replace(RUNS_OF_SPACES, " ").trim(' ')
}

/**
 * True for what JavaScript's trim() takes off the ends of a text: the same spaces as \s (see normalizeText),
 * which Kotlin's own trim() would only partly remove.
 */
private fun isJavaScriptSpace(character: Char): Boolean {
    return character == '\t' || character == '\n' || character == '\u000B' || character == '\u000C' || character == '\r' ||
        character == ' ' || character == '\u00A0' || character == '\u1680' || character in '\u2000'..'\u200A' ||
        character == '\u2028' || character == '\u2029' || character == '\u202F' || character == '\u205F' ||
        character == '\u3000' || character == '\uFEFF'
}

/** The text without the spaces at its ends, the way JavaScript's trim() does it. */
internal fun trimLikeJavaScript(text: String): String = text.trim { character -> isJavaScriptSpace(character) }

/** "restaurants" → "restaurant", "groceries" → "grocery": so singular and plural words match each other. */
internal fun singular(word: String): String {
    if (word.length > 4 && word.endsWith("ies")) return "${word.dropLast(3)}y"
    if (word.length > 3 && word.endsWith("s") && !word.endsWith("ss")) return word.dropLast(1)
    return word
}

/** The words of a text, normalized: "Uber Eats" → ["uber", "eats"]. */
internal fun wordsOf(text: String?): List<String> {
    val normalized = normalizeText(text)
    return if (normalized.isEmpty()) emptyList() else normalized.split(' ')
}

/** Words ready to be compared: singular, and without "and" (so "Coffee & Snacks" equals "coffee snacks"). */
internal fun comparableWords(words: List<String>): List<String> {
    return words.filter { word -> word != "and" }.map(::singular)
}

/** True when `needle` appears in `haystack` as a run of neighbouring words. */
internal fun containsWordRun(haystack: List<String>, needle: List<String>): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    for (start in 0..haystack.size - needle.size) {
        var allMatch = true
        for (offset in needle.indices) {
            if (haystack[start + offset] != needle[offset]) {
                allMatch = false
                break
            }
        }
        if (allMatch) return true
    }
    return false
}

internal fun sameWords(first: List<String>, second: List<String>): Boolean = first == second

/** Makes text safe to put inside a regular expression, so a name like "7-Eleven" or "A.B." means exactly itself. */
internal fun escapeForPattern(text: String): String = Pattern.quote(text)

/** "Uber" and "Uber Eats" → "Uber and Uber Eats"; three or more → "A, B and C". */
internal fun joinWithAnd(names: List<String>): String {
    if (names.size <= 1) return names.joinToString("")
    return "${names.dropLast(1).joinToString(", ")} and ${names.last()}"
}

/** Upper-cases the first letter: "last week" → "Last week". */
internal fun capitalize(text: String): String {
    if (text.isEmpty()) return text
    return text.substring(0, 1).uppercase() + text.substring(1)
}

/**
 * How different two words are: the number of letters to add, remove or change to turn one into the other.
 * Swapping two neighbouring letters ("shpo" for "shop") counts as one change, because it's a common typo.
 */
internal fun editDistance(first: String, second: String): Int {
    val table = Array(first.length + 1) { row -> IntArray(second.length + 1).also { cells -> cells[0] = row } }
    for (column in 1..second.length) table[0][column] = column

    for (row in 1..first.length) {
        for (column in 1..second.length) {
            val cost = if (first[row - 1] == second[column - 1]) 0 else 1
            table[row][column] = minOf(table[row - 1][column] + 1, table[row][column - 1] + 1, table[row - 1][column - 1] + cost)
            val isSwap = row > 1 && column > 1 && first[row - 1] == second[column - 2] && first[row - 2] == second[column - 1]
            if (isSwap) table[row][column] = minOf(table[row][column], table[row - 2][column - 2] + 1)
        }
    }
    return table[first.length][second.length]
}

/* -------------------------------------------------------------------------- */
/* Putting names in the website's order                                       */
/* -------------------------------------------------------------------------- */

// The website sorts "did you mean" names with JavaScript's localeCompare, which orders text the way a dictionary
// does: spaces and punctuation first, then digits, then letters, ignoring case and accents until nothing else
// differs (then a lower-case letter comes before the same upper-case one). Java's own collator orders some
// punctuation differently, so the order is written out here. The punctuation is in the standard Unicode
// collation order.
private const val PUNCTUATION_IN_ORDER = "_-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$"

/** One character as the dictionary order sees it: which group it is in, its place in the group, its case and its accents. */
private class SortKey(val group: Int, val place: Int, val isUpperCase: Boolean) {
    /** The accent marks written after the letter (code points, comma separated), or "" for none. */
    var accents: String = ""
}

private const val SPACE_GROUP = 0
private const val PUNCTUATION_GROUP = 1
private const val DIGIT_GROUP = 2
private const val LETTER_GROUP = 3

/** True for the marks ("é" is an "e" and an accent mark) that sit on the letter before them. */
private fun isAccentMark(codePoint: Int): Boolean {
    val type = Character.getType(codePoint)
    return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt()
}

private fun sortKeysOf(text: String): List<SortKey> {
    val keys = mutableListOf<SortKey>()

    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    var index = 0
    while (index < decomposed.length) {
        val codePoint = decomposed.codePointAt(index)
        index += Character.charCount(codePoint)

        if (isAccentMark(codePoint) && keys.isNotEmpty()) {
            keys.last().accents += "$codePoint,"
            continue
        }

        val character = String(Character.toChars(codePoint))
        val lowerCase = character.lowercase()
        val punctuationPlace = PUNCTUATION_IN_ORDER.indexOf(character)
        val key = when {
            Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) -> SortKey(SPACE_GROUP, 0, false)
            punctuationPlace >= 0 -> SortKey(PUNCTUATION_GROUP, punctuationPlace, false)
            codePoint in '0'.code..'9'.code -> SortKey(DIGIT_GROUP, codePoint, false)
            else -> SortKey(LETTER_GROUP, lowerCase.codePointAt(0), character != lowerCase)
        }
        keys.add(key)
    }
    return keys
}

/**
 * Compares two texts the way JavaScript's a.localeCompare(b) does: negative when `first` sorts before `second`,
 * positive when after, 0 when the dictionary can't tell them apart.
 */
internal fun compareLikeLocaleCompare(first: String, second: String): Int {
    val firstKeys = sortKeysOf(first)
    val secondKeys = sortKeysOf(second)
    val shared = minOf(firstKeys.size, secondKeys.size)

    // 1. The letters themselves (case and accents ignored).
    for (position in 0 until shared) {
        val a = firstKeys[position]
        val b = secondKeys[position]
        if (a.group != b.group) return a.group.compareTo(b.group)
        if (a.place != b.place) return a.place.compareTo(b.place)
    }
    if (firstKeys.size != secondKeys.size) return firstKeys.size.compareTo(secondKeys.size)

    // 2. Accents: a letter without one sorts first.
    for (position in 0 until shared) {
        val a = firstKeys[position].accents
        val b = secondKeys[position].accents
        if (a == b) continue
        if (a.isEmpty()) return -1
        if (b.isEmpty()) return 1
        return a.compareTo(b)
    }

    // 3. Case: a lower-case letter sorts before the same upper-case one.
    for (position in 0 until shared) {
        val a = firstKeys[position].isUpperCase
        val b = secondKeys[position].isUpperCase
        if (a != b) return if (a) 1 else -1
    }
    return 0
}
