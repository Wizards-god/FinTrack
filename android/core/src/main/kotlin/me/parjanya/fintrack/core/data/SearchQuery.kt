// The Activity search box: turns what you type ("coffee >5 -starbucks month:2026-09") into a list of
// conditions, and checks each transaction against them. The same as public/js/data/search-query.js.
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
// A [ParsedSearch]: { terms, usesDates, problems }. Each [SearchTerm] is one piece of the search:
//   { field, operator, negated, label, …the details for its field }
// field     what it looks at: text, amount, category, merchant, account, type, is, has, date or weekday
// operator  the filter's full name ("category", "on", "from"…), or "" for plain text and amounts
// label     a few words for people: "over $50", "in food", "on Sep 5"
//
// The website has no "query string" form of a saved search ("q=brew&cat=Food") in this module, so there
// is nothing of that kind to port here.

package me.parjanya.fintrack.core.data

import me.parjanya.fintrack.core.finance.EXCLUDED_KINDS
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortDate
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** The short names you can type for each filter, and the filter they stand for. */
private val OPERATOR_NAMES: Map<String, String> = linkedMapOf(
    "cat" to "category",
    "category" to "category",
    "merchant" to "merchant",
    "m" to "merchant",
    "acct" to "account",
    "account" to "account",
    "type" to "type",
    "kind" to "type",
    "is" to "is",
    "has" to "has",
    "on" to "on",
    "from" to "from",
    "to" to "to",
    "month" to "month",
    "day" to "day",
)

/** What one type: value finds and how it reads. */
private class TypeValue(val kinds: List<Kind>, val label: String)

/** type: values, the transaction kinds each one finds (see finance/Kinds.kt), and how it reads. */
private val TYPE_VALUES: Map<String, TypeValue> = linkedMapOf(
    // Refunds count as negative spending, as everywhere else (finance/Kinds.kt).
    "spend" to TypeValue(listOf(Kind.SPEND, Kind.REFUND), "spending"),
    "refund" to TypeValue(listOf(Kind.REFUND), "refunds"),
    "in" to TypeValue(listOf(Kind.FAMILY, Kind.INCOME), "money in"),
    "family" to TypeValue(listOf(Kind.FAMILY), "Family Support"),
    "income" to TypeValue(listOf(Kind.INCOME), "income"),
    "transfer" to TypeValue(listOf(Kind.TRANSFER), "transfers"),
    "card" to TypeValue(listOf(Kind.CARD_PAYMENT), "card payments"),
    "tuition" to TypeValue(listOf(Kind.TUITION), "tuition"),
    "invest" to TypeValue(listOf(Kind.INVEST), "invested"),
    "void" to TypeValue(listOf(Kind.VOID), "cancelled"),
    "onetime" to TypeValue(listOf(Kind.ONE_OFF), "one-time"), // type:onetime or type:one-time (the hyphen is dropped below)
    "housing" to TypeValue(listOf(Kind.HOUSING), "housing"), // only while housing is set apart (data/DatabaseBuilder.kt)
)

/** A yes-or-no question about a transaction, for is: and has:. */
private class Condition(
    val label: String,
    /** How it reads when negated, when "not <label>" would be clumsy. Null means "not <label>" is fine. */
    val negatedLabel: String?,
    val test: (Transaction) -> Boolean,
)

/** is: values: a yes-or-no question about the transaction. */
private val IS_CONDITIONS: Map<String, Condition> = linkedMapOf(
    "flagged" to Condition("flagged", null) { transaction -> transaction.flag != null },
    "pending" to Condition("pending", null) { transaction -> transaction.status == TransactionStatus.PENDING },
    "excluded" to Condition("left out of totals", null) { transaction -> transaction.isExcluded },
    // The direction money moved in its own account, whatever the kind: a refund or a transfer in is "in" too.
    "in" to Condition("incoming", null) { transaction -> transaction.amount > 0 },
    "out" to Condition("outgoing", null) { transaction -> transaction.amount < 0 },
)

/** has: values. These read better as "with…" and "without…" than as "not with…". */
private val HAS_CONDITIONS: Map<String, Condition> = linkedMapOf(
    "receipt" to Condition("with a receipt", "without a receipt") { transaction -> transaction.receipt != null },
    "note" to Condition("with a note", "without a note") { transaction -> transaction.note.isNotEmpty() },
    "time" to Condition("with a time", "without a time") { transaction -> transaction.time != null },
)

/** Weekdays in the order JavaScript's Date.getDay() counts them: Sunday is 0. */
private val WEEKDAY_NAMES = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")

/** "mon", "tue"… Two letters would mix up Tuesday and Thursday. */
private const val SHORTEST_WEEKDAY_NAME = 3

/** A short example of each filter, for the "needs something after it" message. */
private val FILTER_EXAMPLES: Map<String, String> = mapOf(
    "category" to "cat:food",
    "merchant" to "merchant:target",
    "account" to "acct:card",
    "type" to "type:spend",
    "is" to "is:flagged",
    "has" to "has:receipt",
    "on" to "on:2026-09-05",
    "from" to "from:2026-09-01",
    "to" to "to:2026-09-30",
    "month" to "month:2026-09",
    "day" to "day:mon",
)

/** What a [SearchTerm] looks at. */
enum class SearchField(val wireName: String) {
    TEXT("text"),
    AMOUNT("amount"),
    CATEGORY("category"),
    MERCHANT("merchant"),
    ACCOUNT("account"),
    TYPE("type"),
    IS("is"),
    HAS("has"),
    DATE("date"),
    WEEKDAY("weekday"),
}

/**
 * One piece of the search. Which of the detail fields is filled depends on `field`; the rest keep
 * their empty defaults (the website simply leaves them off).
 *
 *   text      value (lower-cased)
 *   amount    minimumCents, maximumCents (POSITIVE_INFINITY = no upper limit)
 *   category, merchant, account   value (lower-cased)
 *   type      kinds
 *   is, has   condition (the word you typed, lower-cased), negatedLabel (only has: has one)
 *   date      from, to (null = no limit on that end)
 *   weekday   weekday (Sunday is 0)
 */
data class SearchTerm(
    val field: SearchField,
    /** The filter's full name ("category", "on", "from"…), or "" for plain text and amounts. */
    val operator: String = "",
    /** True when the piece had a minus in front: it keeps what it would otherwise drop. */
    val negated: Boolean = false,
    /** A few words for people: "over $50", "in food", "on Sep 5". */
    val label: String,
    val value: String = "",
    /** Amounts are stored as the smallest and largest size allowed, in cents (a Double, as in JavaScript). */
    val minimumCents: Double = 0.0,
    val maximumCents: Double = 0.0,
    val kinds: List<Kind> = emptyList(),
    val condition: String = "",
    val negatedLabel: String? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val weekday: Int = 0,
)

/** What [parseSearch] gives back. */
data class ParsedSearch(
    val terms: List<SearchTerm>,
    /** True when any term is a date filter (the Activity page then stops limiting itself to one month). */
    val usesDates: Boolean,
    /** Messages for the pieces that couldn't be read, shown under the search box. */
    val problems: List<String>,
)

/** A piece of the search that couldn't be read. Its message is shown to you under the search box. */
private class SearchProblem(message: String) : Exception(message)

/* -------------------------------------------------------------------------- */
/* JavaScript's rules for spaces and numbers                                  */
/* -------------------------------------------------------------------------- */

// The website's regular expressions and trim() count a few more characters as spaces than Kotlin's
// own functions do (a non-breaking space, for one), so the same list is spelled out here.
private const val JAVASCRIPT_WHITESPACE =
    "\t\n\u000B\u000C\r              " +
        "    　﻿"

private fun isSpace(character: Char): Boolean = JAVASCRIPT_WHITESPACE.indexOf(character) >= 0

/** JavaScript's String.trim(). */
private fun trimSpaces(text: String): String {
    var start = 0
    var end = text.length
    while (start < end && isSpace(text[start])) start++
    while (end > start && isSpace(text[end - 1])) end--
    return text.substring(start, end)
}

/** JavaScript's Math.round: halves go up. Works on any Double, however large. */
private fun roundHalfUp(number: Double): Double = floor(number + 0.5)

/**
 * JavaScript's String(number): 12.5 → "12.5", 1200.0 → "1200", 1.0E21 → "1e+21", 1.5E-7 → "1.5e-7".
 * (Kotlin would write "1200.0", so the amount-as-text search can't use Double.toString.)
 */
private fun javascriptNumberText(number: Double): String {
    if (number == 0.0) return "0"

    // The shortest digits that read back as the same number, and where the decimal point goes:
    // value = 0.<digits> × 10^pointPosition.
    val shortest = BigDecimal(java.lang.Double.toString(number)).stripTrailingZeros()
    val digits = shortest.unscaledValue().toString()
    val pointPosition = digits.length - shortest.scale()

    return when {
        pointPosition in digits.length..21 -> digits + "0".repeat(pointPosition - digits.length)
        pointPosition in 1..21 -> digits.substring(0, pointPosition) + "." + digits.substring(pointPosition)
        pointPosition in -5..0 -> "0." + "0".repeat(-pointPosition) + digits
        else -> {
            val exponent = pointPosition - 1
            val sign = if (exponent < 0) "-" else "+"
            val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
            "${mantissa}e$sign${abs(exponent)}"
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Reading the search box                                                     */
/* -------------------------------------------------------------------------- */

/**
 * Reads the search box into terms (see the top of this file).
 *
 * parseSearch("coffee >5 -is:pending")
 *   → terms: [text, amount, is (negated)], usesDates: false, problems: []
 * parseSearch("cat: day:funday")
 *   → terms: [], usesDates: false, problems: ["\"cat:\" needs something after it, like cat:food", …]
 */
fun parseSearch(text: String): ParsedSearch {
    val terms = mutableListOf<SearchTerm>()
    val problems = mutableListOf<String>()

    for (piece in splitIntoPieces(text)) {
        try {
            val term = readPiece(piece)
            if (term != null) terms.add(term)
        } catch (problem: SearchProblem) {
            problems.add(problem.message.orEmpty())
        }
    }

    if (datesCannotOverlap(terms)) problems.add("Those dates don’t overlap, so nothing can match.")

    return ParsedSearch(
        terms = terms,
        usesDates = terms.any { term -> term.field == SearchField.DATE },
        problems = problems,
    )
}

/**
 * Splits the search box at spaces, keeping anything inside double quotes together:
 * 'cat:"dining out" -"gas station" >20' → ['cat:"dining out"', '-"gas station"', '>20'].
 * The quotes stay on the piece so readPiece can tell a quoted phrase from a filter.
 * A quote that's never closed runs to the end, since you may still be typing it.
 */
private fun splitIntoPieces(text: String): List<String> {
    val pieces = mutableListOf<String>()
    var currentPiece = StringBuilder()
    var insideQuotes = false

    for (character in text) {
        if (character == '"') insideQuotes = !insideQuotes

        val endsThePiece = isSpace(character) && !insideQuotes
        if (endsThePiece) {
            if (currentPiece.isNotEmpty()) pieces.add(currentPiece.toString())
            currentPiece = StringBuilder()
        } else {
            currentPiece.append(character)
        }
    }
    if (currentPiece.isNotEmpty()) pieces.add(currentPiece.toString())

    return pieces
}

/** "-12.50", "-$12.50", "-1,200", "-.5": a minus followed by something that is wholly an amount. */
private val MINUS_THEN_AMOUNT = Regex("""-\$?(\d[\d,]*(\.\d*)?|\.\d+)""")

/** Turns one piece of the search into a term, or null when there's nothing in it to search for. */
private fun readPiece(piece: String): SearchTerm? {
    // A minus on its own is someone about to type "-something" (or "-$" about to be "-$12"). Nothing to search for yet.
    if (piece == "-" || piece == "-$") return null

    var body = piece
    var negated = false

    // "-coffee" means "without coffee". But "-12.50" is an amount, written the way the list shows it.
    // Only when the whole piece is an amount, though: "-7eleven" still means "without 7-Eleven".
    val startsWithMinus = body.startsWith("-") && body.length > 1
    val minusIsPartOfAnAmount = MINUS_THEN_AMOUNT.matches(body)
    if (startsWithMinus && minusIsPartOfAnAmount) {
        body = body.substring(1)
    } else if (startsWithMinus) {
        negated = true
        body = body.substring(1)
    }

    val term = readBody(body) ?: return null
    return term.copy(negated = negated)
}

/** An amount range like 10..50: digits, "$", "," and "." with a ".." somewhere in it. */
private val AMOUNT_RANGE = Regex("""[\d$,.]*\.\.[\d$,.]*""")

/**
 * Letters, a colon, then the rest: "cat:food". The rest can't contain a line break (as with "." in
 * JavaScript's regular expressions), so a quoted value with a line break in it is not a filter.
 */
private val FILTER_PIECE = Regex("""([a-z]+):([^\n\r  ]*)""", RegexOption.IGNORE_CASE)

/** The ways an amount comparison can start, longest first so ">=" isn't read as ">". */
private val COMPARISONS = listOf(">=", "<=", ">", "<", "=")

/** Works out what kind of piece this is (phrase, amount, filter or plain word) and reads it. */
private fun readBody(body: String): SearchTerm? {
    // Anything in quotes is text to look for, even if it looks like a filter or an amount.
    if (body.startsWith("\"")) return readText(withoutQuotes(body), wasQuoted = true)

    if (COMPARISONS.any { comparison -> body.startsWith(comparison) }) return readAmountComparison(body)
    if (AMOUNT_RANGE.matches(body)) return readAmountRange(body)

    // A filter is letters followed by a colon: "cat:food". "12:30" doesn't count, it starts with digits.
    val filterMatch = FILTER_PIECE.matchEntire(body)
    if (filterMatch != null) {
        val name = filterMatch.groupValues[1].lowercase(Locale.ROOT)
        return readFilter(name, withoutQuotes(filterMatch.groupValues[2]), body)
    }

    return readText(withoutQuotes(body), wasQuoted = false)
}

private fun withoutQuotes(text: String): String = text.replace("\"", "")

/* -------------------------------------------------------------------------- */
/* Words, phrases and amounts                                                 */
/* -------------------------------------------------------------------------- */

private fun readText(text: String, wasQuoted: Boolean): SearchTerm? {
    val trimmed = trimSpaces(text)
    if (trimmed.isEmpty()) return null
    return SearchTerm(
        field = SearchField.TEXT,
        value = trimmed.lowercase(Locale.ROOT),
        label = if (wasQuoted) "\"$trimmed\"" else trimmed,
    )
}

/**
 * ">50", ">=50", "<20", "<=20", "=12.50". Every comparison is stored as the smallest and largest
 * amount allowed, in whole cents, so ">50" becomes 5001 cents and up: $50.00 itself isn't over $50.
 */
private fun readAmountComparison(body: String): SearchTerm {
    val comparison = COMPARISONS.first { candidate -> body.startsWith(candidate) }
    val amountText = body.substring(comparison.length)
    val cents = readCents(amountText)
        ?: throw SearchProblem("Couldn’t read the amount in \"$body\". Write it like >50 or <=12.50")

    val amount = shortMoney(cents)
    return when (comparison) {
        ">" -> SearchTerm(SearchField.AMOUNT, minimumCents = cents + 1, maximumCents = Double.POSITIVE_INFINITY, label = "over $amount")
        ">=" -> SearchTerm(SearchField.AMOUNT, minimumCents = cents, maximumCents = Double.POSITIVE_INFINITY, label = "$amount or more")
        "<" -> SearchTerm(SearchField.AMOUNT, minimumCents = 0.0, maximumCents = cents - 1, label = "under $amount")
        "<=" -> SearchTerm(SearchField.AMOUNT, minimumCents = 0.0, maximumCents = cents, label = "$amount or less")
        else -> SearchTerm(SearchField.AMOUNT, minimumCents = cents, maximumCents = cents, label = "exactly $amount") // "="
    }
}

/** "10..50" (both ends included), "50.." (50 or more), "..50" (50 or less). Backwards ranges are flipped. */
private fun readAmountRange(body: String): SearchTerm {
    val ends = body.split("..")
    val cantRead = SearchProblem("Couldn’t read the amounts in \"$body\". Write a range like 10..50")
    if (ends.size != 2 || (ends[0].isEmpty() && ends[1].isEmpty())) throw cantRead
    val lowText = ends[0]
    val highText = ends[1]

    // An empty end means "no limit" on that side.
    var low = 0.0
    if (lowText.isNotEmpty()) low = readCents(lowText) ?: throw cantRead
    var high = Double.POSITIVE_INFINITY
    if (highText.isNotEmpty()) high = readCents(highText) ?: throw cantRead
    if (low > high) {
        val earlier = low
        low = high
        high = earlier
    }

    val label = when {
        high == Double.POSITIVE_INFINITY -> "${shortMoney(low)} or more"
        lowText.isEmpty() -> "${shortMoney(high)} or less"
        else -> "${shortMoney(low)} to ${shortMoney(high)}"
    }

    return SearchTerm(SearchField.AMOUNT, minimumCents = low, maximumCents = high, label = label)
}

private val DOLLAR_SIGN_OR_COMMA = Regex("""[$,]""")

/** What can be left once "$" and "," are gone, for an amount: "12", "12.", "12.5" or ".5". */
private val NUMBER_TEXT = Regex("""(\d+\.?\d*|\.\d+)""")

/** "12.50", "$12.5", "1,200" → whole cents (1250, 1250, 120000). Anything else → null. */
private fun readCents(text: String): Double? {
    val digits = text.replace(DOLLAR_SIGN_OR_COMMA, "")
    val looksLikeANumber = NUMBER_TEXT.matches(digits)
    if (!looksLikeANumber) return null
    return roundHalfUp(digits.toDouble() * 100)
}

/** 5000 cents → "$50", 1250 → "$12.50". Whole dollars don't need ".00" in a short label. */
private fun shortMoney(cents: Double): String = formatMoney(cents / 100).removeSuffix(".00")

/* -------------------------------------------------------------------------- */
/* Filters ("cat:food", "on:2026-09-05" …)                                     */
/* -------------------------------------------------------------------------- */

/**
 * Reads one filter. `name` is what you typed before the colon (lower-cased), `value` what came
 * after it without quotes, and `body` the whole piece, for messages.
 */
private fun readFilter(name: String, value: String, body: String): SearchTerm {
    val operator = OPERATOR_NAMES[name]
        ?: throw SearchProblem("\"$name:\" isn’t a search filter. To look for the text itself, put it in \"quotes\"")

    val trimmedValue = trimSpaces(value)
    if (trimmedValue.isEmpty()) throw SearchProblem("\"$name:\" needs something after it, like ${exampleFor(operator)}")

    val lowerValue = trimmedValue.lowercase(Locale.ROOT)
    val term = readFilterValue(operator, trimmedValue, lowerValue, body)
    return term.copy(operator = operator)
}

/** A short example of each filter, for the "needs something after it" message. */
private fun exampleFor(operator: String): String = FILTER_EXAMPLES.getValue(operator)

/** The details for each filter. `value` keeps your capitals for the label; `lowerValue` is for matching. */
private fun readFilterValue(operator: String, value: String, lowerValue: String, body: String): SearchTerm {
    return when (operator) {
        "category" -> SearchTerm(SearchField.CATEGORY, value = lowerValue, label = "in $value")
        "merchant" -> SearchTerm(SearchField.MERCHANT, value = lowerValue, label = "at $value")
        "account" -> SearchTerm(SearchField.ACCOUNT, value = lowerValue, label = "$value account")
        "type" -> readType(lowerValue)
        "is" -> readCondition(SearchField.IS, IS_CONDITIONS, lowerValue)
        "has" -> readCondition(SearchField.HAS, HAS_CONDITIONS, lowerValue)
        "on", "from", "to", "month" -> readDateFilter(operator, lowerValue, body)
        else -> readWeekday(lowerValue) // "day"
    }
}

private fun readType(value: String): SearchTerm {
    // "type:refunds" and "type:transfers" read naturally too, so a plural is fine.
    val typeName = if (TYPE_VALUES.containsKey(value)) value else value.removeSuffix("s").replace(Regex("[-_ ]"), "")
    val type = TYPE_VALUES[typeName]
        ?: throw SearchProblem("\"type:$value\" isn’t a type. Try spend, refund, in, family, income, transfer, card, tuition, invest, void, onetime or housing")
    return SearchTerm(SearchField.TYPE, kinds = type.kinds, label = type.label)
}

/** is: and has: work the same way: look the value up in a table of yes-or-no questions. */
private fun readCondition(field: SearchField, conditions: Map<String, Condition>, value: String): SearchTerm {
    val condition = conditions[value]
    if (condition == null) {
        val choices = conditions.keys.toList()
        val choicesText = "${choices.dropLast(1).joinToString(", ")} or ${choices.last()}"
        throw SearchProblem("\"${field.wireName}:$value\" isn’t something it can check. Try $choicesText")
    }
    return SearchTerm(field, condition = value, label = condition.label, negatedLabel = condition.negatedLabel)
}

private fun readWeekday(value: String): SearchTerm {
    val weekday = WEEKDAY_NAMES.indexOfFirst { fullName ->
        value.length >= SHORTEST_WEEKDAY_NAME && (fullName.startsWith(value) || value == "${fullName}s")
    }
    if (weekday == -1) throw SearchProblem("\"day:$value\" isn’t a day of the week. Try day:mon … day:sun")

    val dayName = WEEKDAY_NAMES[weekday]
    val capitalized = dayName.substring(0, 1).uppercase(Locale.ROOT) + dayName.substring(1)
    return SearchTerm(SearchField.WEEKDAY, weekday = weekday, label = "on ${capitalized}s")
}

/**
 * on:, from:, to: and month:. Each becomes a range of calendar days, from and to, where a
 * null end means "no limit".
 */
private fun readDateFilter(operator: String, value: String, body: String): SearchTerm {
    val dates = readDayOrMonth(value)
        ?: throw SearchProblem("Couldn’t read the date in \"$body\". Write it like 2026-09-05, or 2026-09 for a month")

    if (operator == "month" && dates.month == null) {
        throw SearchProblem("\"$body\" needs a month, like month:2026-09")
    }

    // A whole month reads better as "in September 2026" than as a range of days.
    val wholeMonthLabel = if (dates.month != null) "in ${formatMonthAndYear(dates.month)}" else ""

    return when (operator) {
        "from" -> SearchTerm(SearchField.DATE, from = dates.firstDay, to = null, label = "from ${formatShortDate(dates.firstDay)}")
        "to" -> SearchTerm(SearchField.DATE, from = null, to = dates.lastDay, label = "until ${formatShortDate(dates.lastDay)}")
        else -> SearchTerm( // "on" and "month"
            SearchField.DATE,
            from = dates.firstDay,
            to = dates.lastDay,
            label = wholeMonthLabel.ifEmpty { "on ${formatShortDate(dates.firstDay)}" },
        )
    }
}

/** The first and last day a day or a month covers; `month` is set only when a whole month was written. */
private class DayOrMonth(val firstDay: LocalDate, val lastDay: LocalDate, val month: YearMonth?)

/** "2026-09-05", "2026-9-5" or "2026-09": a four-digit year, then a month, then (maybe) a day. */
private val DAY_OR_MONTH = Regex("""(\d{4})-(\d{1,2})(?:-(\d{1,2}))?""")

/**
 * Reads a day or a whole month, and gives the first and last day it covers:
 *   "2026-09-05" → 2026-09-05 to 2026-09-05, no month
 *   "2026-09"    → 2026-09-01 to 2026-09-30, month 2026-09
 * Single digits are fine ("2026-9-5"). A date that doesn't exist (2026-02-30, 2026-13) gives null.
 */
private fun readDayOrMonth(text: String): DayOrMonth? {
    val match = DAY_OR_MONTH.matchEntire(text) ?: return null

    val year = match.groupValues[1].toInt()
    val monthNumber = match.groupValues[2].toInt()
    val dayText = match.groups[3]?.value
    if (monthNumber < 1 || monthNumber > 12) return null

    val month = YearMonth.of(year, monthNumber)
    val lastDayNumber = month.lengthOfMonth()

    if (dayText == null) {
        return DayOrMonth(month.atDay(1), month.atDay(lastDayNumber), month)
    }

    val dayNumber = dayText.toInt()
    if (dayNumber < 1 || dayNumber > lastDayNumber) return null
    val day = month.atDay(dayNumber)
    return DayOrMonth(day, day, null)
}

/**
 * True when the date filters can't all be met at once, like from:2026-10-01 to:2026-09-01.
 * Only filters without a minus count: "-on:2026-09-05" leaves a day out rather than picking one.
 */
private fun datesCannotOverlap(terms: List<SearchTerm>): Boolean {
    var latestStart: LocalDate? = null
    var earliestEnd: LocalDate? = null

    for (term in terms) {
        if (term.field != SearchField.DATE || term.negated) continue
        val start = term.from
        val end = term.to
        if (start != null && (latestStart == null || start > latestStart)) latestStart = start
        if (end != null && (earliestEnd == null || end < earliestEnd)) earliestEnd = end
    }

    return latestStart != null && earliestEnd != null && latestStart > earliestEnd
}

/* -------------------------------------------------------------------------- */
/* Checking a transaction                                                     */
/* -------------------------------------------------------------------------- */

/**
 * True when the transaction matches every term of the search. An empty search matches everything.
 *
 * val search = parseSearch("cat:food >20")
 * database.transactions.filter { transaction -> matchesSearch(transaction, search, database) }
 */
fun matchesSearch(transaction: Transaction, parsedSearch: ParsedSearch, database: Database): Boolean {
    for (term in parsedSearch.terms) {
        // A term with a minus keeps exactly what the term on its own would drop, and drops what it would keep.
        val termMatches = matchesTerm(transaction, term, database)
        if (termMatches == term.negated) return false
    }
    return true
}

private fun matchesTerm(transaction: Transaction, term: SearchTerm, database: Database): Boolean {
    return when (term.field) {
        SearchField.TEXT -> matchesText(transaction, term.value)

        SearchField.AMOUNT -> {
            val cents = roundHalfUp(abs(transaction.amount) * 100)
            cents >= term.minimumCents && cents <= term.maximumCents
        }

        SearchField.CATEGORY -> matchesCategory(transaction, term.value, database)

        SearchField.MERCHANT -> transaction.merchant.lowercase(Locale.ROOT).contains(term.value)

        SearchField.ACCOUNT -> {
            val nameOfAccount = database.accountName(transaction.accountId).lowercase(Locale.ROOT)
            nameOfAccount.contains(term.value) || transaction.accountId.lowercase(Locale.ROOT) == term.value
        }

        SearchField.TYPE -> transaction.parts.any { part -> part.kind in term.kinds }

        SearchField.IS -> IS_CONDITIONS.getValue(term.condition).test(transaction)

        SearchField.HAS -> HAS_CONDITIONS.getValue(term.condition).test(transaction)

        SearchField.DATE -> {
            val start = term.from
            val end = term.to
            (start == null || transaction.date >= start) && (end == null || transaction.date <= end)
        }

        SearchField.WEEKDAY -> weekdayOf(transaction.date) == term.weekday
    }
}

/** A "+" or a real minus sign in front of a number is ignored when a word is read as an amount. */
private val LEADING_SIGN = Regex("^[+−]")

/** Only digits and dots: what a word has to be made of to count as an amount. */
private val DIGITS_AND_DOTS = Regex("""[\d.]+""")

private val ANY_DIGIT = Regex("""\d""")

/**
 * A word or phrase appears in the transaction's text (merchant, bank text, note, category,
 * receipt, account; see searchText in Records.kt). A word made of digits can also be the
 * amount: "12.5" and "12.50" both find $12.50, and "$1,200" finds $1,200.00.
 */
private fun matchesText(transaction: Transaction, value: String): Boolean {
    if (transaction.searchText.contains(value)) return true

    val digits = value.replace(LEADING_SIGN, "").replace(DOLLAR_SIGN_OR_COMMA, "") // "−$1,200.00" → "1200.00"
    val looksLikeAnAmount = DIGITS_AND_DOTS.matches(digits) && ANY_DIGIT.containsMatchIn(digits)
    if (!looksLikeAnAmount) return false

    val size = abs(transaction.amount)
    return javascriptNumberText(size).contains(digits) || twoDecimals(size).contains(digits)
}

/** From this size up, JavaScript's toFixed gives up and writes the number the ordinary way ("1e+21"). */
private const val TO_FIXED_LIMIT = 1e21

/** JavaScript's size.toFixed(2): the exact value of the number, rounded half up to cents. */
private fun twoDecimals(size: Double): String {
    if (size >= TO_FIXED_LIMIT) return javascriptNumberText(size)
    return BigDecimal(size).setScale(2, RoundingMode.HALF_UP).toPlainString()
}

/** The category, or its group, contains the text. For a split, any part's category will do. */
private fun matchesCategory(transaction: Transaction, value: String, database: Database): Boolean {
    val categoryNames = listOf(transaction.category) + transaction.parts.map { part -> part.category }

    for (categoryName in categoryNames) {
        // A category with no group of its own falls back to the transaction's group.
        val listedGroup = database.categories[categoryName]?.group.orEmpty()
        val group = listedGroup.ifEmpty { groupOfTransaction(transaction) }
        if (categoryName.lowercase(Locale.ROOT).contains(value)) return true
        if (group.lowercase(Locale.ROOT).contains(value)) return true
    }
    return false
}

/**
 * The transaction's group. The website treats a listed category whose group is empty as having none
 * ("Other", or "Excluded" for an excluded kind); the builder keeps the empty text, so this fills it in.
 */
private fun groupOfTransaction(transaction: Transaction): String {
    if (transaction.group.isNotEmpty()) return transaction.group
    return if (transaction.kind in EXCLUDED_KINDS) EXCLUDED_GROUP else OTHER_GROUP
}

/** 2026-09-05 → 6 (Saturday). Sunday is 0, as in JavaScript's getDay(). */
private fun weekdayOf(date: LocalDate): Int = date.dayOfWeek.value % 7

/* -------------------------------------------------------------------------- */
/* Describing a search                                                        */
/* -------------------------------------------------------------------------- */

/**
 * A short description of the search, one phrase per term, for a saved search's name:
 * describeSearch(parseSearch("cat:food >20 -starbucks month:2026-09"))
 *   → "In food · over $20 · not starbucks · in September 2026"
 * An empty search gives "".
 */
fun describeSearch(parsedSearch: ParsedSearch): String {
    val phrases = parsedSearch.terms.map { term -> describeTerm(term) }
    val description = phrases.joinToString(" · ")
    if (description.isEmpty()) return ""
    return description.substring(0, 1).uppercase(Locale.ROOT) + description.substring(1)
}

/** One term in a few words: "over $50", "not flagged", "without a receipt". */
private fun describeTerm(term: SearchTerm): String {
    if (!term.negated) return term.label
    return term.negatedLabel ?: "not ${term.label}"
}
