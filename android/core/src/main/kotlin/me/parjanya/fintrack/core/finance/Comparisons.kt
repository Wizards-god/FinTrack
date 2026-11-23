// "What could that have been?": turns a spending total into something you can picture,
// like "$412.33 on Dining Out is about 29 movie tickets".
//
// This file is the money logic only (no screen code). It does two jobs:
//   1. comparisonFor picks which everyday thing to compare an amount with.
//   2. comparisonSubjects finds the spending worth comparing: the choices you make, like dining out
//      and shopping, and not rent or groceries.
// The same as public/js/finance/comparisons.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Comparison
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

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
val DEFAULT_COMPARISONS: List<Comparison> = listOf(
    Comparison("movie tickets", 15.0),
    Comparison("burritos", 11.0),
    Comparison("paperbacks", 15.0),
    Comparison("months of a music subscription", 12.0),
    Comparison("nice dinners out", 45.0),
    Comparison("video games", 70.0),
    Comparison("concert tickets", 90.0),
    Comparison("pairs of running shoes", 110.0),
    Comparison("domestic flights", 250.0),
    Comparison("weekend trips", 350.0),
    Comparison("flights home", 1100.0),
    Comparison("new phones", 800.0),
)

/* -------------------------------------------------------------------------- */
/* Numbers that decide what is a good comparison                              */
/* -------------------------------------------------------------------------- */

/** "About 1 movie ticket" is not a picture, so a comparison needs at least this many of the thing. */
const val MINIMUM_COUNT = 2

/** Past this many the number stops meaning anything ("about 400 burritos"), so the comparison is not used. */
const val MAXIMUM_COUNT = 60

/** Counts up to this are preferred: "about 12 movie tickets" is easier to picture than "about 55". */
private const val PREFERRED_MAXIMUM_COUNT = 30

/** Under this many dollars there is nothing worth comparing. */
private const val SMALLEST_AMOUNT = 10.0

/** Spending below this (after refunds) is not worth a sentence of its own. */
private const val SMALLEST_SUBJECT_AMOUNT = 20.0

/** A merchant that makes up at least this share of a category speaks for the whole category. */
private const val DOMINANT_MERCHANT_SHARE = 0.8

/** Before this month the year is too young to say much, so the last 12 months are used instead (3 = March). */
private const val FIRST_MONTH_FOR_THIS_YEAR = 3

/** How many days "the last 12 months" reaches back from today, counting today itself. */
private const val DAYS_IN_LAST_12_MONTHS = 365

/** Absorbs rounding such as 0.1 + 0.2 when working out how many of a thing an amount buys. */
private const val ROUNDING_ALLOWANCE = 0.000001

/** The starting value and the multiplier of the FNV-1a hash (32 bits). */
private const val FNV_OFFSET_BASIS = 0x811C9DC5.toInt() // 2166136261
private const val FNV_PRIME = 16777619

/** Characters JavaScript's encodeURIComponent leaves alone besides letters and digits. */
private const val UNESCAPED_PUNCTUATION = "-_.!~*'()"

/**
 * Written the way JavaScript's encodeURIComponent writes it: every character except letters, digits
 * and - _ . ! ~ * ' ( ) becomes %XX bytes (UTF-8), so a space is %20 (not "+", as URLEncoder writes it).
 */
private fun encodeUriComponent(text: String): String {
    val encoded = StringBuilder()
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val character = code.toChar()
        val isPlainCharacter = code < 128 && (character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9' || character in UNESCAPED_PUNCTUATION)
        if (isPlainCharacter) {
            encoded.append(character)
        } else {
            encoded.append('%').append(code.toString(16).uppercase().padStart(2, '0'))
        }
    }
    return encoded.toString()
}

/* -------------------------------------------------------------------------- */
/* Text the way JavaScript reads it                                           */
/* -------------------------------------------------------------------------- */

/**
 * The characters JavaScript's trim() and the \s in a regular expression count as white space.
 * (Kotlin's trim() differs: it counts a few control characters and misses the byte order mark.)
 */
private fun isJavaScriptWhitespace(character: Char): Boolean {
    return when (character) {
        '\t', '\n', '\u000B', '\u000C', '\r', ' ', ' ', ' ', ' ', ' ', ' ', ' ', '　', '﻿' -> true
        else -> character in ' '..' '
    }
}

/** JavaScript's text.trim(). */
private fun trimLikeJavaScript(text: String): String = text.trim { character -> isJavaScriptWhitespace(character) }

/* -------------------------------------------------------------------------- */
/* Picking a comparison                                                       */
/* -------------------------------------------------------------------------- */

/**
 * A small, stable number for a piece of text, so the same text always gives the same number.
 * (The usual FNV-1a hash: no randomness, so a redraw never changes the answer.)
 * Works on the text's UTF-16 characters, as the website does, and answers a positive whole number.
 */
private fun hashText(text: String): Long {
    var hash = FNV_OFFSET_BASIS
    for (character in text) {
        hash = hash xor character.code
        hash *= FNV_PRIME // wraps around at 32 bits, like Math.imul
    }
    return hash.toLong() and 0xFFFFFFFFL // as a positive whole number
}

/** The comparisons in a list that are usable: a name, and a price above zero. Junk is skipped, not an error. */
private fun usableComparisons(comparisons: List<Comparison>): List<Comparison> {
    return comparisons.filter { item -> trimLikeJavaScript(item.name) != "" && item.price.isFinite() && item.price > 0 }
}

/** What an amount is worth in everyday things. */
data class ComparisonPick(
    /** How many of the thing the amount buys. */
    val count: Int,
    /** The thing, in the plural: "movie tickets". */
    val name: String,
    val price: Double,
)

/**
 * What an amount is worth in everyday things, or null when nothing fits.
 *
 *   comparisonFor(412.33, DEFAULT_COMPARISONS, seed = "Dining Out") → ComparisonPick(count = 27, name = "movie tickets", price = 15.0)
 *
 * Only things where between MINIMUM_COUNT and MAXIMUM_COUNT of them fit are considered, and counts up
 * to PREFERRED_MAXIMUM_COUNT win when there are any. The choice is made from `seed` (say, the name of
 * what was spent on), so asking twice gives the same answer. `offset` steps on to the next candidate,
 * which is what "Another one" does.
 */
fun comparisonFor(amount: Double, comparisons: List<Comparison>, seed: String = "", offset: Int = 0): ComparisonPick? {
    if (!amount.isFinite() || amount < SMALLEST_AMOUNT) return null

    // Every usable thing, with how many of it the amount buys.
    val candidates = mutableListOf<ComparisonPick>()
    for (item in usableComparisons(comparisons)) {
        // Kept as a Double until the range check: a huge amount must not overflow a whole number.
        val count = Math.floor(amount / item.price + ROUNDING_ALLOWANCE)
        if (count >= MINIMUM_COUNT && count <= MAXIMUM_COUNT) {
            candidates.add(ComparisonPick(count = count.toInt(), name = trimLikeJavaScript(item.name), price = item.price))
        }
    }
    if (candidates.isEmpty()) return null

    val preferred = candidates.filter { candidate -> candidate.count <= PREFERRED_MAXIMUM_COUNT }
    val pool = if (preferred.isNotEmpty()) preferred else candidates

    val start = hashText(seed)
    val step = if (offset > 0) offset.toLong() else 0L
    return pool[((start + step) % pool.size).toInt()]
}

/* -------------------------------------------------------------------------- */
/* Typed-in prices                                                            */
/* -------------------------------------------------------------------------- */

/** One row of the "Your comparisons" sheet, read by [parseComparisonRow]. */
data class ComparisonRow(
    /** True for a row left completely blank: skipped, not an error. */
    val isBlank: Boolean,
    val nameIsValid: Boolean,
    val priceIsValid: Boolean,
    val name: String,
    /** The price as a number, or null when it isn't a valid price. */
    val price: Double?,
)

/** A price such as "1100" or "12.5" or "9.99": digits, and at most two decimals. */
private val PRICE_TEXT = Regex("""\d+(\.\d{1,2})?""")

/**
 * Reads one row of the "Your comparisons" sheet. A row left completely blank is skipped (not an error).
 *
 *   parseComparisonRow("flights home", "$1,100") → name "flights home", price 1100.0, both valid
 *   parseComparisonRow("", "")                   → isBlank true
 *   parseComparisonRow("flights home", "")       → priceIsValid false (a price is needed)
 */
fun parseComparisonRow(nameText: String?, priceText: String?): ComparisonRow {
    val name = trimLikeJavaScript(nameText ?: "")
    val priceIsBlank = trimLikeJavaScript(priceText ?: "") == ""
    if (name == "" && priceIsBlank) {
        return ComparisonRow(isBlank = true, nameIsValid = true, priceIsValid = true, name = "", price = null)
    }

    // The price may be typed with spaces, a dollar sign and thousands separators: "$1,100".
    val cleaned = StringBuilder()
    for (character in priceText ?: "") {
        if (!isJavaScriptWhitespace(character) && character != '$' && character != ',') cleaned.append(character)
    }
    val looksLikeAmount = PRICE_TEXT.matches(cleaned) && cleaned.toString().toDouble() > 0
    return ComparisonRow(
        isBlank = false,
        nameIsValid = name != "",
        priceIsValid = looksLikeAmount,
        name = name,
        price = if (looksLikeAmount) cleaned.toString().toDouble() else null,
    )
}

/**
 * Turns the sheet's valid rows into a list to save. Two rows with the same name (ignoring capitals)
 * become one: the last wins. An empty result means "use the built-in list" (null).
 */
fun comparisonListFromRows(rows: List<ComparisonRow>): List<Comparison>? {
    // A LinkedHashMap keeps the place of the first row with a name, and the price of the last.
    val byName = LinkedHashMap<String, Comparison>()
    for (row in rows) {
        // Rows given here are valid ones, so they have a price; a missing one would round to 0 on the website.
        byName[row.name.lowercase()] = Comparison(row.name, roundToCents(row.price ?: 0.0))
    }
    return if (byName.isNotEmpty()) byName.values.toList() else null
}

/* -------------------------------------------------------------------------- */
/* What is worth comparing                                                    */
/* -------------------------------------------------------------------------- */

/**
 * True for spending that is a choice: eating out and coffee (not Groceries), the Fun and Shopping
 * groups, and Travel. Rent, bills, groceries and health are not choices, so they aren't compared.
 * It takes the category's name and group (not the database) so a merchant page can ask about
 * the merchant's category and group too.
 */
fun isCompareCategory(categoryName: String, group: String): Boolean {
    if (categoryName == "Travel") return true
    if (group == "Food") return categoryName != "Groceries"
    return group == "Fun" || group == "Shopping"
}

/** isCompareCategory for a category looked up by name in the database; false for a category that doesn't exist. */
private fun isCompareCategoryInDatabase(database: Database, categoryName: String): Boolean {
    val category = database.categories[categoryName] ?: return false
    return isCompareCategory(category.name, category.group)
}

/** The days the sentences are about, and how to say so. */
data class ComparisonWindow(
    val from: LocalDate,
    val to: LocalDate,
    /** "since Jan 1" or "over the last 12 months" or, when the history is younger than that, "since Jul 20". */
    val label: String,
)

/**
 * The days the sentences are about, and how to say so. Null when there is no history at all.
 * From January 1 of today's year to today; before March 1 the last 12 months instead, because two
 * months of a new year is a thin story.
 */
fun comparisonWindow(database: Database, today: LocalDate): ComparisonWindow? {
    val firstDate = firstTransactionDate(database) ?: return null

    val useThisYear = today.monthValue >= FIRST_MONTH_FOR_THIS_YEAR
    val idealStart = if (useThisYear) LocalDate.of(today.year, 1, 1) else today.plusDays((1 - DAYS_IN_LAST_12_MONTHS).toLong())

    // The history may start later than the ideal window does: say where it really starts.
    val from = if (firstDate > idealStart) firstDate else idealStart
    val label = when {
        from > idealStart -> "since ${formatShortDate(from)}"
        useThisYear -> "since Jan 1"
        else -> "over the last 12 months"
    }
    return ComparisonWindow(from = from, to = today, label = label)
}

/** Whether a subject of a sentence is a whole category or one merchant. */
enum class SubjectKind {
    CATEGORY,
    MERCHANT,
}

/** One piece of spending worth putting a picture to. */
data class ComparisonSubject(
    /** What the sentence calls it: the category's or the merchant's name. */
    val label: String,
    val amount: Double,
    val kind: SubjectKind,
    val name: String,
    /** The website link that lists exactly this spending in Activity. */
    val href: String,
)

/** The spending worth comparing, and how to say which days it covers. */
data class ComparisonSubjects(
    val windowLabel: String,
    val subjects: List<ComparisonSubject>,
)

/**
 * The spending worth putting a picture to, biggest first.
 *
 * Categories come first (the biggest of the choice categories), but a merchant that is nearly all of
 * its category (see DOMINANT_MERCHANT_SHARE) stands in for it, and a big merchant whose category did
 * not make the list can appear on its own. No subject repeats another. Everything is net of refunds
 * and at least SMALLEST_SUBJECT_AMOUNT. A split transaction is counted part by part.
 *
 * @param today the day the numbers are worked out for (see [referenceDate])
 */
fun comparisonSubjects(database: Database, today: LocalDate, limit: Int = 3): ComparisonSubjects {
    val window = comparisonWindow(database, today) ?: return ComparisonSubjects(windowLabel = "", subjects = emptyList())

    // Every link opens Activity with this same date search, so what it lists matches the amount in the sentence.
    val dateSearch = "from:${window.from} to:${window.to}"
    val inWindow = database.transactions.filter { transaction -> transaction.date >= window.from && transaction.date <= window.to }

    // Category totals come from the same function the rest of the app uses.
    val categoryTotals = summarizeTransactions(database, inWindow).spentByCategory

    // Merchant totals, kept per category so a merchant is only counted for the choices inside this list.
    val runningByMerchant = LinkedHashMap<String, RunningMerchant>()
    for (transaction in inWindow) {
        for (part in transaction.parts) {
            if (!part.kind.isSpending || !isCompareCategoryInDatabase(database, part.category)) continue
            val key = merchantKey(transaction.merchant)
            val entry = runningByMerchant.getOrPut(key) { RunningMerchant(key, transaction.merchant) }
            entry.total += -part.amount
            entry.byCategory[part.category] = (entry.byCategory[part.category] ?: 0.0) + -part.amount
        }
    }
    val merchants = runningByMerchant.values.map { entry -> entry.finish() }

    // One candidate per choice category; a dominant merchant stands in for its category.
    val candidates = mutableListOf<Candidate>()
    for ((categoryName, rawAmount) in categoryTotals) {
        if (!isCompareCategoryInDatabase(database, categoryName)) continue
        val amount = roundToCents(rawAmount)

        // The merchant with the most spending in this category (the first one, when several tie).
        val biggestHere = merchants.maxByOrNull { merchant -> merchant.byCategory[categoryName] ?: 0.0 }
        val biggestAmountHere = biggestHere?.byCategory?.get(categoryName) ?: 0.0
        if (biggestHere != null && biggestAmountHere >= amount * DOMINANT_MERCHANT_SHARE && amount > 0) {
            candidates.add(merchantCandidate(biggestHere, roundToCents(biggestAmountHere), categoryName, dateSearch, limitToCategory = true))
        } else {
            val href = "/activity?cat=${encodeUriComponent(categoryName)}&q=${encodeUriComponent(dateSearch)}"
            candidates.add(Candidate(categoryName, amount, SubjectKind.CATEGORY, categoryName, href, categoryName, merchantKey = null))
        }
    }

    // Merchants whose category is not already on the list (as itself or through a dominant merchant) may stand alone.
    val categoryNamesOnList = candidates.map { candidate -> candidate.category }.toSet()
    for (merchant in merchants) {
        if (merchant.mainCategory in categoryNamesOnList) continue
        candidates.add(merchantCandidate(merchant, merchant.total, merchant.mainCategory, dateSearch, limitToCategory = false))
    }

    // Biggest first; the same merchant can't appear twice (a dominant merchant may also be in its own category row).
    val subjects = mutableListOf<ComparisonSubject>()
    val seenMerchants = mutableSetOf<String>()
    for (candidate in candidates.sortedByDescending { candidate -> candidate.amount }) {
        if (candidate.amount < SMALLEST_SUBJECT_AMOUNT) continue
        if (candidate.kind == SubjectKind.MERCHANT) {
            if (!seenMerchants.add(candidate.merchantKey.orEmpty())) continue
        }
        subjects.add(ComparisonSubject(candidate.label, candidate.amount, candidate.kind, candidate.name, candidate.href))
        if (subjects.size >= limit) break
    }
    return ComparisonSubjects(windowLabel = window.label, subjects = subjects)
}

/** What is added up for one merchant while the window's transactions are walked. */
private class RunningMerchant(val key: String, val merchant: String) {
    var total = 0.0

    /** Spending at this merchant in each choice category, in the order the categories were first seen. */
    val byCategory = LinkedHashMap<String, Double>()

    /** The finished merchant: total rounded, and its main category worked out. */
    fun finish(): WindowMerchant {
        // maxByOrNull keeps the first of equals, the same choice the website's sort makes.
        val mainCategory = byCategory.maxByOrNull { (_, amount) -> amount }?.key.orEmpty()
        return WindowMerchant(key, merchant, roundToCents(total), byCategory, mainCategory)
    }
}

/** A merchant's spending inside the window, on choice categories only. */
private class WindowMerchant(
    val key: String,
    val merchant: String,
    val total: Double,
    val byCategory: Map<String, Double>,
    val mainCategory: String,
)

/** A possible subject. `category` and `merchantKey` are only for working out repeats and are dropped in the end. */
private class Candidate(
    val label: String,
    val amount: Double,
    val kind: SubjectKind,
    val name: String,
    val href: String,
    val category: String,
    val merchantKey: String?,
)

/**
 * A merchant as a candidate subject.
 *
 * The link opens Activity, not the merchant page, because the merchant page is all time while the amount
 * is for the window. A merchant standing in for its category (`limitToCategory`) is also limited to that
 * category, since only its spending there was counted.
 */
private fun merchantCandidate(
    merchant: WindowMerchant,
    amount: Double,
    category: String,
    dateSearch: String,
    limitToCategory: Boolean,
): Candidate {
    val search = "merchant:\"${merchant.merchant}\" $dateSearch"
    val categoryPart = if (limitToCategory) "cat=${encodeUriComponent(category)}&" else ""
    val href = "/activity?${categoryPart}q=${encodeUriComponent(search)}"
    return Candidate(merchant.merchant, amount, SubjectKind.MERCHANT, merchant.merchant, href, category, merchant.key)
}
