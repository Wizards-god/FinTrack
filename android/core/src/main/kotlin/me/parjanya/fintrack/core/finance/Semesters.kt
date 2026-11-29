// Spending by semester: the school year, the way a student plans a budget. Each semester is worked out
// with the same sums as everywhere else (summarizeTransactions), so its numbers can be checked against
// the months it is made of. The "By semester" card on Insights and the Semesters choices on Compare are
// drawn from this. The same as public/js/finance/semesters.js.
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

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

/** The three seasons in the order they come in a calendar year, with the months each one covers. */
enum class Season(
    /** How it is written in a semester's key: "fall" in "fall-2026". */
    val key: String,
    /** How it is written for people: "Fall". */
    val label: String,
    val firstMonth: Int,
    val lastMonth: Int,
) {
    SPRING("spring", "Spring", 1, 5),
    SUMMER("summer", "Summer", 6, 7),
    FALL("fall", "Fall", 8, 12),
}

/**
 * How a semester is written in the address bar: "fall-2026", "spring-2027", "summer-2026". Lower case,
 * a hyphen, and a year of four plain digits (\d in a Kotlin Regex matches 0-9 only, like the website's).
 */
private val SEMESTER_KEY = Regex("""(spring|summer|fall)-(\d{4})""")

/** Like Compare's months and ranges, only years written with four digits count, and the first of them is 1000. */
private const val FIRST_SEMESTER_YEAR = 1000

/** One semester: Fall 2026 is { key "fall-2026", FALL, 2026, "Fall 2026", 2026-08-01, 2026-12-31 }. */
data class Semester(
    val key: String,
    val season: Season,
    val year: Int,
    val label: String,
    val from: LocalDate,
    val to: LocalDate,
)

/** The semester for a season and a year. */
private fun semester(season: Season, year: Int): Semester {
    val from = LocalDate.of(year, season.firstMonth, 1)
    val lastMonthStart = LocalDate.of(year, season.lastMonth, 1)
    return Semester(
        key = "${season.key}-$year",
        season = season,
        year = year,
        label = "${season.label} $year",
        from = from,
        to = lastMonthStart.withDayOfMonth(lastMonthStart.lengthOfMonth()),
    )
}

/**
 * The semester a day falls in: semesterOf(2026-08-01) → Fall 2026, semesterOf(2026-07-31) → Summer 2026,
 * semesterOf(2027-01-01) → Spring 2027. See the top of this file for where each one starts and ends.
 */
fun semesterOf(date: LocalDate): Semester {
    val month = date.monthValue
    val season = when {
        month <= Season.SPRING.lastMonth -> Season.SPRING
        month <= Season.SUMMER.lastMonth -> Season.SUMMER
        else -> Season.FALL
    }
    return semester(season, date.year)
}

/**
 * A semester from how it's written in the address bar, or null when the text isn't exactly one:
 * semesterFromKey("fall-2026") → Fall 2026; "Fall-2026", "fall-26", "winter-2026", "fall-0999" and
 * "fall-2026 " (with a space after it) → null.
 */
fun semesterFromKey(key: String?): Semester? {
    val match = SEMESTER_KEY.matchEntire(key ?: "") ?: return null
    val year = match.groupValues[2].toInt()
    if (year < FIRST_SEMESTER_YEAR) return null
    val season = Season.entries.first { candidate -> candidate.key == match.groupValues[1] }
    return semester(season, year)
}

/**
 * The semester before this one in the school year: Fall 2026 comes after Spring 2026, Spring 2027 after
 * Fall 2026, and a summer is set against the Spring just before it. (Summer is never "the semester
 * before" anything: setting a semester against a summer at home says little.)
 */
fun previousSemester(current: Semester): Semester {
    if (current.season == Season.SPRING) return semester(Season.FALL, current.year - 1)
    return semester(Season.SPRING, current.year) // fall and summer both look back to that year's Spring
}

/** One semester's row on the "By semester" card (see [semesterSummaries]). */
data class SemesterSummary(
    val key: String,
    val season: Season,
    val year: Int,
    val label: String,
    val from: LocalDate,
    val to: LocalDate,
    /** From summarizeTransactions, so one-time purchases are in `oneTime`, not `spent`. */
    val totals: Totals,
    /** The days that count for "per day", by Compare's rule (see [daysWithData]): the semester under way is "so far". */
    val dayCount: Int,
    /** Regular spending (`spent`) over those days, or 0 when no days count yet. */
    val spentPerDay: Double,
    /** True for the semester that today is in. */
    val isCurrent: Boolean,
    /** What its "compare" link sets it against (see [comparedWith]), or null when nothing earlier has any transactions. */
    val previousKey: String?,
)

/**
 * The semester a row's "compare" link sets it against, as a key, or null when there is none:
 *   1. the semester before it in the school year ([previousSemester]), when that one has transactions:
 *      Fall 2026 against Spring 2026, which is the comparison a student means;
 *   2. otherwise the nearest earlier semester that has any, summers included: a first Fall at college
 *      has no Spring before it, but the Summer before it still shows how much campus life costs, and
 *      a link to something says more than no link at all;
 *   3. otherwise null, when nothing earlier has any transactions (the very first semester).
 * [earlier] is the semesters with transactions that start before this one, newest first.
 */
private fun comparedWith(found: Semester, earlier: List<Semester>, semestersByKey: Map<String, Semester>): String? {
    val schoolYearKey = previousSemester(found).key
    if (schoolYearKey in semestersByKey) return schoolYearKey
    return earlier.firstOrNull()?.key
}

/**
 * One row per semester that has any transaction (summers included), newest first.
 *
 * @param today the day the numbers are worked out for (see [referenceDate])
 */
fun semesterSummaries(database: Database, today: LocalDate): List<SemesterSummary> {
    // database.transactions is newest first, so the semesters are found newest first too.
    val semestersByKey = LinkedHashMap<String, Semester>()
    for (transaction in database.transactions) {
        val found = semesterOf(transaction.date)
        if (found.key !in semestersByKey) semestersByKey[found.key] = found
    }
    val semesters = semestersByKey.values.sortedByDescending { found -> found.from }

    return semesters.mapIndexed { index, found ->
        val transactions = database.transactions.filter { transaction -> transaction.date >= found.from && transaction.date <= found.to }
        val totals = summarizeTransactions(database, transactions)
        val dayCount = daysWithData(database, found.from, found.to, today)
        val previousKey = comparedWith(found, semesters.drop(index + 1), semestersByKey)
        SemesterSummary(
            key = found.key,
            season = found.season,
            year = found.year,
            label = found.label,
            from = found.from,
            to = found.to,
            totals = totals,
            dayCount = dayCount,
            spentPerDay = if (dayCount != 0) roundToCents(totals.spent / dayCount) else 0.0,
            isCurrent = found.from <= today && today <= found.to,
            previousKey = previousKey,
        )
    }
}
