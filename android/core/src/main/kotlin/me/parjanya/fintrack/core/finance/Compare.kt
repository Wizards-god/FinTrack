// Two periods side by side: two months, two semesters (Semesters.kt), or any two ranges of days
// (the first half of September against the first half of October, say). The totals for each, which categories and places changed the most,
// and where you spent money in one period but not the other. The Compare screen is drawn from this.
// The same as public/js/finance/compare.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.OTHER_GROUP
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** "Biggest changes by merchant" lists the top ten. */
private const val MERCHANT_CHANGES_KEPT = 10

/** Floating-point dust, not a real amount. */
private const val LESS_THAN_HALF_A_CENT = 0.005

/**
 * The website only knows years written with four digits as real days (its dates are turned back into
 * text without padding, so "0050-01-01" would not come back the same). Earlier years are not real here either.
 */
private const val FIRST_YEAR_THAT_IS_A_REAL_DAY = 1000

// How a period is written in the address bar: a month, two days joined by "..", or a semester's key
// ("fall-2026", read by semesterFromKey).
private val MONTH_TEXT = Regex("""\d{4}-\d{2}""") // "2026-09"
private val RANGE_TEXT = Regex("""(\d{4}-\d{2}-\d{2})\.\.(\d{4}-\d{2}-\d{2})""") // "2026-09-01..2026-09-15"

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

/**
 * The link to the Compare page for two periods, each written as a month, a range of days or a semester:
 * compareHref("2026-09", "2026-10") → "/compare?a=2026-09&b=2026-10"
 * compareHref("spring-2026", "fall-2026") → "/compare?a=spring-2026&b=fall-2026"
 * compareHref("2026-09-01..2026-09-15", "2026-10-01..2026-10-15") → "/compare?a=2026-09-01..2026-09-15&b=…"
 */
fun compareHref(periodTextA: String, periodTextB: String): String {
    return "/compare?a=${encodeUriComponent(periodTextA)}&b=${encodeUriComponent(periodTextB)}"
}

/** How a range of days is written in the address bar: rangeText(2026-09-01, 2026-09-15) → "2026-09-01..2026-09-15". */
fun rangeText(from: LocalDate, to: LocalDate): String = "$from..$to"

/**
 * One period to compare, read from how it is written in the address bar (see [periodFromText]).
 * (Named ComparePeriod because [Period] already means "a month or all time" in Totals.kt.)
 */
data class ComparePeriod(
    /** The period as text: "2026-09", "2026-09-01..2026-09-15" or "fall-2026". */
    val text: String,
    val from: LocalDate,
    val to: LocalDate,
    /** The month for a whole month, null otherwise. */
    val month: YearMonth?,
    /** "September 2026", "Sep 1 – Sep 15, 2026" or "Fall 2026". */
    val label: String,
    /** "Sep 2026" for a month (a range or a semester has no shorter name, so it's the label again). */
    val shortLabel: String,
    /** The semester's key ("fall-2026") for a semester, null otherwise. */
    val semester: String? = null,
)

/** True for a day that exists: "2026-02-28" yes, "2026-02-31" no (the website would quietly make it March 3). */
private fun isRealDay(isoDate: String): Boolean {
    val day = parseDateOrNull(isoDate) ?: return false
    return day.year >= FIRST_YEAR_THAT_IS_A_REAL_DAY
}

/**
 * A period from how it's written in the address bar, or null when the text isn't one:
 *   "2026-09"                 → all of September 2026
 *   "2026-09-01..2026-09-15"  → those days, both included (written the other way round, they're swapped)
 *   "fall-2026"               → Fall 2026, August 1 – December 31 (see Semesters.kt)
 */
fun periodFromText(text: String?): ComparePeriod? {
    val periodText = text ?: ""

    // A real month only: "2026-13" would quietly become January 2027.
    if (MONTH_TEXT.matches(periodText) && isRealDay("$periodText-01")) {
        val month = YearMonth.parse(periodText)
        return ComparePeriod(
            text = periodText,
            from = month.atDay(1),
            to = month.atEndOfMonth(),
            month = month,
            label = formatMonthAndYear(month),
            shortLabel = "${formatShortMonthName(month)} ${periodText.substring(0, 4)}",
        )
    }

    // A semester, written exactly as its key: "fall-2026", never "Fall-2026" or "fall-26".
    val semester = semesterFromKey(text)
    if (semester != null) {
        return ComparePeriod(
            text = semester.key,
            from = semester.from,
            to = semester.to,
            month = null,
            label = semester.label,
            shortLabel = semester.label,
            semester = semester.key,
        )
    }

    val range = RANGE_TEXT.matchEntire(periodText) ?: return null
    val firstText = range.groupValues[1]
    val secondText = range.groupValues[2]
    if (!isRealDay(firstText) || !isRealDay(secondText)) return null

    val firstDay = LocalDate.parse(firstText)
    val secondDay = LocalDate.parse(secondText)
    // Written the other way round, the two days are swapped.
    val from = if (firstDay <= secondDay) firstDay else secondDay
    val to = if (firstDay <= secondDay) secondDay else firstDay
    val label = formatDateRange(from, to)
    return ComparePeriod(text = rangeText(from, to), from = from, to = to, month = null, label = label, shortLabel = label)
}

/**
 * A period with its totals, how many of its days have happened, and the spending per day over those days.
 * dayCount only counts days there's data for: not days still to come (October counts 16 days on the 16th),
 * nor days before the very first transaction.
 */
data class ComparedPeriod(
    val text: String,
    val from: LocalDate,
    val to: LocalDate,
    val month: YearMonth?,
    val label: String,
    val shortLabel: String,
    /** The semester's key for a semester ("fall-2026"), null otherwise. */
    val semester: String?,
    val totals: Totals,
    val dayCount: Int,
    val spentPerDay: Double,
)

/** One category's spending in both periods. `change` is B − A. */
data class CategoryChange(
    val category: String,
    val group: String,
    val a: Double,
    val b: Double,
    val change: Double,
    /** The change as a whole percent of A (+25 = a quarter more), or null when A had no spending to compare with. */
    val percentChange: Int?,
)

/** One merchant's spending in both periods. `change` is B − A. */
data class MerchantChange(
    val key: String,
    val merchant: String,
    val a: Double,
    val b: Double,
    val change: Double,
)

/** Period A against period B. */
data class PeriodComparison(
    val a: ComparedPeriod,
    val b: ComparedPeriod,
    /** Spending per category, biggest change first. */
    val categories: List<CategoryChange>,
    /** The ten places whose spending moved the most. */
    val merchants: List<MerchantChange>,
    /** Places with spending (after refunds) in B but not in A, biggest first. */
    val newMerchants: List<MerchantSpending>,
    /** Places with spending (after refunds) in A but not in B, biggest first. */
    val goneMerchants: List<MerchantSpending>,
)

/**
 * Compares period A with period B, e.g. comparePeriods(database, periodFromText("2026-09"), periodFromText("2026-10"), today).
 * `change` is always B − A, so a positive change means more spending in B.
 *
 * @param today the day the numbers are worked out for (see [referenceDate])
 */
fun comparePeriods(database: Database, periodA: ComparePeriod, periodB: ComparePeriod, today: LocalDate): PeriodComparison {
    val transactionsA = transactionsIn(database, periodA)
    val transactionsB = transactionsIn(database, periodB)

    val totalsA = summarizeTransactions(database, transactionsA)
    val totalsB = summarizeTransactions(database, transactionsB)

    val merchantsA = spendingByMerchant(database, transactionsA)
    val merchantsB = spendingByMerchant(database, transactionsB)

    // "Places you spent at" means places with spending left after refunds. A refund for an older
    // purchase, or a purchase returned in the same period, doesn't make a place new or gone.
    val spentAtA = merchantsA.filter { merchant -> merchant.total >= LESS_THAN_HALF_A_CENT }
    val spentAtB = merchantsB.filter { merchant -> merchant.total >= LESS_THAN_HALF_A_CENT }
    val keysInA = spentAtA.map { merchant -> merchant.key }.toSet()
    val keysInB = spentAtB.map { merchant -> merchant.key }.toSet()

    return PeriodComparison(
        a = withTotals(database, periodA, totalsA, today),
        b = withTotals(database, periodB, totalsB, today),
        categories = compareCategories(database, totalsA, totalsB),
        merchants = compareMerchants(merchantsA, merchantsB),
        newMerchants = spentAtB.filter { merchant -> merchant.key !in keysInA },
        goneMerchants = spentAtA.filter { merchant -> merchant.key !in keysInB },
    )
}

/** The transactions dated inside the period, both ends included. */
private fun transactionsIn(database: Database, period: ComparePeriod): List<Transaction> {
    return database.transactions.filter { transaction -> transaction.date >= period.from && transaction.date <= period.to }
}

/**
 * The period with its totals, how many of its days have happened (up to today),
 * and the spending per day over those days. Two periods of different lengths compare fairly per day.
 */
private fun withTotals(database: Database, period: ComparePeriod, totals: Totals, today: LocalDate): ComparedPeriod {
    // Only the days there's data for count: days still to come don't, and neither do days before the
    // very first transaction (the history may start partway through a month). See daysWithData.
    val dayCount = daysWithData(database, period.from, period.to, today)
    return ComparedPeriod(
        text = period.text,
        from = period.from,
        to = period.to,
        month = period.month,
        label = period.label,
        shortLabel = period.shortLabel,
        semester = period.semester,
        totals = totals,
        dayCount = dayCount,
        spentPerDay = if (dayCount != 0) roundToCents(totals.spent / dayCount) else 0.0,
    )
}

/** Spending per category in both periods, biggest change first. Categories with nothing in either period are left out. */
private fun compareCategories(database: Database, totalsA: Totals, totalsB: Totals): List<CategoryChange> {
    // Categories of A first, then the ones only B has: the order they were first seen in.
    val categoryNames = LinkedHashSet<String>()
    categoryNames.addAll(totalsA.spentByCategory.keys)
    categoryNames.addAll(totalsB.spentByCategory.keys)
    val rows = mutableListOf<CategoryChange>()

    for (category in categoryNames) {
        val a = roundToCents(totalsA.spentByCategory[category] ?: 0.0)
        val b = roundToCents(totalsB.spentByCategory[category] ?: 0.0)

        // A purchase and its refund in the same period leave a category at zero: nothing to compare.
        val nothingInEither = abs(a) < LESS_THAN_HALF_A_CENT && abs(b) < LESS_THAN_HALF_A_CENT
        if (nothingInEither) continue

        val change = roundToCents(b - a)
        // A category with no group written (or one the database doesn't list) is "Other".
        val group = database.categories[category]?.group.orEmpty().ifEmpty { OTHER_GROUP }
        rows.add(CategoryChange(category, group, a, b, change, percentChange(a, change)))
    }

    return rows.sortedWith { first, second -> abs(second.change).compareTo(abs(first.change)) }
}

/** Every merchant from either period with what you spent there in each; the ten biggest changes. */
private fun compareMerchants(merchantsA: List<MerchantSpending>, merchantsB: List<MerchantSpending>): List<MerchantChange> {
    val merchantInA = LinkedHashMap<String, MerchantSpending>()
    for (merchant in merchantsA) merchantInA[merchant.key] = merchant
    val merchantInB = LinkedHashMap<String, MerchantSpending>()
    for (merchant in merchantsB) merchantInB[merchant.key] = merchant

    // Merchants of A first, then the ones only B has: the order they were first seen in.
    val allKeys = LinkedHashSet<String>()
    allKeys.addAll(merchantInA.keys)
    allKeys.addAll(merchantInB.keys)
    val rows = mutableListOf<MerchantChange>()

    for (key in allKeys) {
        val a = merchantInA[key]?.total ?: 0.0
        val b = merchantInB[key]?.total ?: 0.0
        val change = roundToCents(b - a)
        if (abs(change) < LESS_THAN_HALF_A_CENT) continue // spent the same in both periods

        // Period B's spelling of the name, when it has one.
        val merchant = (merchantInB[key] ?: merchantInA.getValue(key)).merchant
        rows.add(MerchantChange(key, merchant, a, b, change))
    }

    return rows
        .sortedWith { first, second -> abs(second.change).compareTo(abs(first.change)) }
        .take(MERCHANT_CHANGES_KEPT)
}

/**
 * The change as a whole percent of the starting amount: percentChange(80, 20) → 25.
 * Null when the starting period had no spending (or more refunds than spending): there's nothing to take a percent of.
 */
fun percentChange(startingAmount: Double, change: Double): Int? {
    if (startingAmount < LESS_THAN_HALF_A_CENT) return null
    // Math.round rounds halves up, like JavaScript's.
    return Math.round((change / startingAmount) * 100).toInt()
}
