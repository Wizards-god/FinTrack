// Periods: the "last month", "in March", "since Sep 5", "between March and May" and "this semester" of a question. A period is a
// range of calendar days with the words to describe it, and this file finds them in the text of a question.
// The same as the "Periods" part of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.finance.previousSemester
import me.parjanya.fintrack.core.finance.semesterFromKey
import me.parjanya.fintrack.core.finance.semesterOf
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import java.time.LocalDate
import java.time.YearMonth

/** What kind of stretch of time a period is. */
enum class AskPeriodKind(val wireName: String) {
    MONTH("month"),
    YEAR("year"),
    DAY("day"),
    ALL("all"),

    /** "this month", "last week", "yesterday's week"...: named with a few words. */
    NAMED("named"),

    /** A run of days ending today: "the last 30 days". */
    ROLLING("rolling"),

    /** "between March and May". */
    RANGE("range"),

    /** "since September". */
    SINCE("since"),
}

/**
 * A period is a range of calendar days with the words to describe it:
 *   from, to    the days it covers; `to` may be in the future for a month still under way
 *   month       the month when it is exactly one calendar month, else null (it lets Compare link to its page)
 *   semester    "fall-2026" when it is exactly one semester (Semesters.kt), else null (the same, for semesters)
 *   calendar    true for a calendar unit (a month, a week, a year, a range of dates) that can still be under way
 *   chip        what the "understood" list says: "in March 2026"
 *   inPhrase    how a sentence says it: "You spent $50 in March 2026" / "this month"
 *   noun        the period on its own: "March", "last week" (for "nothing for March")
 *
 * The last three fields are only set on a period found in a question (see extractPeriods):
 *   position         where in the question's text it was found, so periods can be put in the order typed
 *   isBareMonth      a month typed without a year ("march")
 *   isMonthWithYear  a month typed with its year ("march 2025")
 */
data class AskPeriod(
    val kind: AskPeriodKind,
    val from: LocalDate,
    val to: LocalDate,
    val month: YearMonth? = null,
    val calendar: Boolean = false,
    val chip: String,
    val inPhrase: String,
    val noun: String,
    val isAllTime: Boolean = false,
    val position: Int = 0,
    val isBareMonth: Boolean = false,
    val isMonthWithYear: Boolean = false,
    val semester: String? = null,
)

/** The units "last 3 months" and "a week ago" count in. */
enum class AskUnit(val word: String) {
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year"),
    ;

    companion object {
        fun fromWord(word: String): AskUnit = entries.first { unit -> unit.word == word }
    }
}

/* -------------------------------------------------------------------------- */
/* Dates the way the website writes them                                      */
/* -------------------------------------------------------------------------- */

// The website builds dates with JavaScript's Date. That reads a year from 0 to 99 as 1900 to 1999, and writes a
// year below 1000 without its leading zeros. Only a month typed with an odd year ("march 0050") can reach it,
// but the answer then says "March 1950", so the same rule is followed here.

/** The year JavaScript's Date uses for this one: 0 to 99 mean 1900 to 1999. */
private fun webYear(year: Int): Int = if (year in 0..99) 1900 + year else year

/** "March 2026", or what the website writes for a year below 1000. */
internal fun webMonthAndYear(month: YearMonth): String {
    if (month.year >= 1000) return formatMonthAndYear(month)
    return "${formatMonthName(month)} ${webYear(month.year)}"
}

/** "Oct 31, 2026". */
private fun webDateWithYear(date: LocalDate): String {
    if (date.year >= 1000) return formatDateWithYear(date)
    return "${formatShortDate(date)}, ${webYear(date.year)}"
}

/** "Sep 1 – Oct 15, 2026". */
private fun webDateRange(from: LocalDate, to: LocalDate): String {
    if (from.year >= 1000 && to.year >= 1000) return formatDateRange(from, to)
    if (from == to) return webDateWithYear(from)
    val start = if (from.year == to.year) formatShortDate(from) else webDateWithYear(from)
    return "$start – ${webDateWithYear(to)}"
}

/** The last day of a month, counting days the way the website does (see above). */
private fun lastDayOfMonth(month: YearMonth): LocalDate {
    val dayCount = YearMonth.of(webYear(month.year), month.monthValue).lengthOfMonth()
    return month.atDay(dayCount)
}

/** Moves a day by whole months, staying inside the month: Mar 31 minus a month is Feb 28. */
internal fun shiftMonths(date: LocalDate, count: Int): LocalDate = date.plusMonths(count.toLong())

/** The Monday of the week a day is in. Weeks start on Monday. */
internal fun mondayOf(date: LocalDate): LocalDate {
    val daysSinceMonday = date.dayOfWeek.value - 1 // Monday is 1 and Sunday is 7
    return date.minusDays(daysSinceMonday.toLong())
}

/** The day of the week as the website numbers it: Sunday is 0 and Saturday is 6. */
internal fun dayOfWeekNumber(date: LocalDate): Int = date.dayOfWeek.value % MOST_DAYS_IN_A_WEEK

/** The earliest year the website can write as a real day: before this its Date reads the year differently. */
private const val FIRST_YEAR_THAT_IS_A_REAL_DAY = 1000
private const val LAST_MONTH_NUMBER = 12

/** The day for this year, month and day number, or null when it isn't a real day ("2026-02-31" is not). */
internal fun realDayOrNull(year: Int, month: Int, day: Int): LocalDate? {
    if (year < FIRST_YEAR_THAT_IS_A_REAL_DAY) return null
    if (month < 1 || month > LAST_MONTH_NUMBER) return null
    if (day < 1 || day > YearMonth.of(year, month).lengthOfMonth()) return null
    return LocalDate.of(year, month, day)
}

/* -------------------------------------------------------------------------- */
/* Making periods                                                             */
/* -------------------------------------------------------------------------- */

internal fun makePeriod(
    kind: AskPeriodKind,
    from: LocalDate,
    to: LocalDate,
    chip: String,
    inPhrase: String,
    noun: String,
    month: YearMonth? = null,
    calendar: Boolean = false,
    isAllTime: Boolean = false,
    semester: String? = null,
): AskPeriod {
    return AskPeriod(kind, from, to, month, calendar, chip, inPhrase, noun, isAllTime, semester = semester)
}

internal fun monthPeriod(month: YearMonth, today: LocalDate): AskPeriod {
    val label = webMonthAndYear(month)
    val isThisYear = month.year == today.year
    return makePeriod(
        kind = AskPeriodKind.MONTH, from = month.atDay(1), to = lastDayOfMonth(month), month = month, calendar = true,
        chip = "in $label", inPhrase = "in $label", noun = if (isThisYear) formatMonthName(month) else label,
    )
}

internal fun yearPeriod(year: Int): AskPeriod {
    return makePeriod(
        kind = AskPeriodKind.YEAR, from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31), calendar = true,
        chip = "in $year", inPhrase = "in $year", noun = year.toString(),
    )
}

internal fun dayPeriod(day: LocalDate): AskPeriod {
    val label = formatDateWithYear(day)
    return makePeriod(AskPeriodKind.DAY, day, day, chip = "on $label", inPhrase = "on $label", noun = label)
}

/** Everything in the history: the default when no period is given. */
internal fun allTimePeriod(historyStart: LocalDate, today: LocalDate): AskPeriod {
    return makePeriod(
        kind = AskPeriodKind.ALL, from = historyStart, to = today, isAllTime = true,
        chip = "all time (${formatDateRange(historyStart, today)})", inPhrase = "across all your history", noun = "all time",
    )
}

/** "this month", "last week"... with the dates it covers, so the "understood" list leaves no doubt. */
internal fun namedPeriod(
    words: String,
    from: LocalDate,
    to: LocalDate,
    month: YearMonth? = null,
    calendar: Boolean = true,
    inPhrase: String = words,
): AskPeriod {
    val dates = if (month != null) formatMonthAndYear(month) else formatDateRange(from, to)
    return makePeriod(AskPeriodKind.NAMED, from, to, month = month, calendar = calendar, chip = "$words ($dates)", inPhrase = inPhrase, noun = words)
}

/** A run of days ending today: "the last 30 days". */
internal fun rollingPeriod(count: Int, unit: AskUnit, today: LocalDate): AskPeriod {
    val from = when (unit) {
        AskUnit.DAY -> today.minusDays(count - 1L)
        AskUnit.WEEK -> today.minusDays(count * MOST_DAYS_IN_A_WEEK - 1L)
        AskUnit.MONTH -> shiftMonths(today, -count).plusDays(1)
        AskUnit.YEAR -> shiftMonths(today, -count * 12).plusDays(1)
    }
    val words = "the last ${if (count == 1) unit.word else "$count ${unit.word}s"}"
    return makePeriod(
        kind = AskPeriodKind.ROLLING, from = from, to = today, chip = "$words (${formatDateRange(from, today)})",
        inPhrase = "in $words", noun = words,
    )
}

/* -------------------------------------------------------------------------- */
/* Dates typed in a question                                                  */
/* -------------------------------------------------------------------------- */

/** A date read from text by [readDateText]: a day, a month or a year, as the range of days it stands for. */
internal data class ReadDate(
    val from: LocalDate,
    val to: LocalDate,
    val kind: AskPeriodKind,
    /** For a month. */
    val month: YearMonth? = null,
    /** For a year. */
    val year: Int? = null,
)

private val ISO_DAY = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""")
private val ISO_MONTH = Regex("""(\d{4})-(\d{1,2})""")
private val MONTH_THEN_DAY = Regex("""($MONTH_PATTERN) (\d{1,2})(?:st|nd|rd|th)?(?: (\d{4}))?""")
private val DAY_THEN_MONTH = Regex("""(\d{1,2})(?:st|nd|rd|th)?(?: of)? ($MONTH_PATTERN)(?: (\d{4}))?""")
private val MONTH_THEN_YEAR = Regex("""($MONTH_PATTERN) (\d{4})""")
private val MONTH_ALONE = Regex(MONTH_PATTERN)
private val YEAR_ALONE = Regex("""\d{4}""")

/** A month typed with its year ("2026-10", "sep 2026"): the whole month. */
private fun wholeMonth(year: Int, monthNumber: Int): ReadDate {
    val month = YearMonth.of(year, monthNumber)
    return ReadDate(from = month.atDay(1), to = lastDayOfMonth(month), kind = AskPeriodKind.MONTH, month = month)
}

/**
 * A date written the short way, as the range it stands for. Used for the pieces of "between March and May"
 * and "since Sep 5". Returns null when it isn't a real date.
 *   "march"         → the most recent March that isn't in the future
 *   "sep 2026"      → September 2026
 *   "oct 5"         → the most recent Oct 5 that isn't in the future
 *   "2026-10-05"    → that day;  "2026-10" → that month;  "2026" → that year
 */
internal fun readDateText(text: String, today: LocalDate): ReadDate? {
    val todayYear = today.year
    val todayMonth = today.monthValue

    ISO_DAY.matchEntire(text)?.let { match ->
        val day = realDayOrNull(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
        return if (day != null) ReadDate(from = day, to = day, kind = AskPeriodKind.DAY) else null
    }
    ISO_MONTH.matchEntire(text)?.let { match ->
        val monthNumber = match.groupValues[2].toInt()
        if (monthNumber < 1 || monthNumber > LAST_MONTH_NUMBER) return null
        return wholeMonth(match.groupValues[1].toInt(), monthNumber)
    }
    MONTH_THEN_DAY.matchEntire(text)?.let { match ->
        return dayFromMonthAndNumber(MONTH_NUMBERS.getValue(match.groupValues[1]), match.groupValues[2].toInt(), match.groups[3]?.value, today)
    }
    DAY_THEN_MONTH.matchEntire(text)?.let { match ->
        return dayFromMonthAndNumber(MONTH_NUMBERS.getValue(match.groupValues[2]), match.groupValues[1].toInt(), match.groups[3]?.value, today)
    }
    MONTH_THEN_YEAR.matchEntire(text)?.let { match ->
        return wholeMonth(match.groupValues[2].toInt(), MONTH_NUMBERS.getValue(match.groupValues[1]))
    }
    MONTH_ALONE.matchEntire(text)?.let { match ->
        val monthNumber = MONTH_NUMBERS.getValue(match.value)
        val year = if (monthNumber <= todayMonth) todayYear else todayYear - 1 // never a month that hasn't happened yet
        return wholeMonth(year, monthNumber)
    }
    YEAR_ALONE.matchEntire(text)?.let { match ->
        val year = match.value.toInt()
        if (year < FIRST_YEAR_ALLOWED || year > LAST_YEAR_ALLOWED) return null
        return ReadDate(from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31), kind = AskPeriodKind.YEAR, year = year)
    }
    return null
}

/** "oct 5" (no year): the most recent Oct 5 that isn't in the future. With a year, exactly that day. */
private fun dayFromMonthAndNumber(monthNumber: Int, dayNumber: Int, yearText: String?, today: LocalDate): ReadDate? {
    var year = if (yearText != null) yearText.toInt() else today.year
    var day = realDayOrNull(year, monthNumber, dayNumber) ?: return null
    if (yearText == null && day > today) {
        year -= 1
        day = realDayOrNull(year, monthNumber, dayNumber) ?: return null // Feb 29 in a year with no Feb 29
    }
    return ReadDate(from = day, to = day, kind = AskPeriodKind.DAY)
}

/** A date read by readDateText as a period of its own: "in March 2026", "on Oct 5, 2026", "in 2026". */
private fun periodFromDate(date: ReadDate, today: LocalDate): AskPeriod {
    return when (date.kind) {
        AskPeriodKind.MONTH -> monthPeriod(date.month!!, today)
        AskPeriodKind.YEAR -> yearPeriod(date.year!!)
        else -> dayPeriod(date.from)
    }
}

/** Wraps a pattern so it only matches whole words. */
internal fun wholeWords(source: String): Regex = Regex("(?<![a-z0-9$.-])(?:$source)(?![a-z0-9$])")

// One date as typed: "2026-10-05", "2026-10", "oct 5", "5th oct", "sep 2026", "september", "2026".
private val DATE_PATTERN = listOf(
    "\\d{4}-\\d{1,2}-\\d{1,2}",
    "\\d{4}-\\d{1,2}",
    "(?:$MONTH_PATTERN) \\d{1,2}(?:st|nd|rd|th)?(?![0-9])(?: \\d{4})?",
    "\\d{1,2}(?:st|nd|rd|th)?(?: of)? (?:$MONTH_PATTERN)(?: \\d{4})?",
    "(?:$MONTH_PATTERN) \\d{4}",
    "(?:$MONTH_PATTERN)",
    "(?:19|20)\\d{2}",
).joinToString("|")

private const val UNIT_PATTERN = "day|week|month|year"
private val COUNT_PATTERN = "\\d{1,4}|${NUMBER_WORDS.keys.joinToString("|")}"

/** The words that say "everything in the history" out loud. */
private const val ALL_TIME_WORDS = "all time|alltime|of all time|ever|to date|since the beginning|since the start|since i started"

/** A count typed as digits or as a word ("3", "two"): the number, or null for 0 and anything beyond MOST_UNITS_BACK. */
private fun countFrom(text: String): Int? {
    val count = if (text.all { character -> character in '0'..'9' }) text.toInt() else NUMBER_WORDS.getValue(text)
    if (count == 0 || count > MOST_UNITS_BACK) return null
    return count
}

private val AFTER_MAY_VERB = Regex("^ (?:i|we|you|be|have|not|also|still|just)\\b")
private val LAST_MONTH_NAME_PERIOD = wholeWords("last ($MONTH_PATTERN)")

/**
 * Finds every period in the question and takes its words out of state.text. Each one is added to
 * state.periods in the order it was typed. "may" is only a month when it isn't the verb ("may I spend").
 */
internal fun extractPeriods(state: QuestionState, today: LocalDate) {
    // Spaces take the place of what was used, so positions in the text stay the same and periods can be sorted.
    fun consume(regex: Regex, makeIt: (MatchResult, String) -> AskPeriod?) {
        for (match in regex.findAll(state.text).toList()) {
            val start = match.range.first
            val end = match.range.last + 1
            if (state.text.substring(start, end) != match.value) continue // an earlier pattern already used these words
            val made = makeIt(match, state.text.substring(end)) ?: continue
            state.periods.add(made.copy(position = start))
            state.text = state.text.substring(0, start) + " ".repeat(match.value.length) + state.text.substring(end)
        }
    }

    // "between March and May", "from Sep 1 to Oct 15": one range.
    consume(wholeWords("(?:between|from) ($DATE_PATTERN) (?:and|to|until|till|through|thru) ($DATE_PATTERN)")) { match, _ ->
        val first = readDateText(match.groupValues[1], today)
        val second = readDateText(match.groupValues[2], today)
        if (first == null || second == null) return@consume null
        var from = first.from
        val to = second.to
        // "from December to March" written in March means last December: the range can't run backwards.
        if (from > to && first.kind != AskPeriodKind.DAY && !Regex("[0-9]{4}").containsMatchIn(match.groupValues[1])) {
            from = shiftMonths(from, -12)
        }
        if (from > to) return@consume null
        val label = webDateRange(from, to)
        makePeriod(
            kind = AskPeriodKind.RANGE, from = from, to = to, calendar = true, chip = label,
            inPhrase = "from ${label.replace(" – ", " to ")}", noun = label,
        )
    }

    // "since September", "since Sep 5": from then until today.
    consume(wholeWords("since ($DATE_PATTERN)")) { match, _ ->
        val start = readDateText(match.groupValues[1], today)
        if (start == null || start.from > today) return@consume null
        val label = webDateWithYear(start.from)
        makePeriod(AskPeriodKind.SINCE, start.from, today, chip = "since $label", inPhrase = "since $label", noun = "since $label")
    }

    // "a week ago", "3 days ago", "two months ago": one day, one week or one calendar month, not a rolling stretch.
    consume(wholeWords("($COUNT_PATTERN) ($UNIT_PATTERN)s? ago")) { match, _ ->
        val count = countFrom(match.groupValues[1]) ?: return@consume null
        agoPeriod(count, AskUnit.fromWord(match.groupValues[2]), today)
    }

    // "this weekend", "last weekend", "past weekend": the Saturday and Sunday of a Monday-to-Sunday week.
    consume(wholeWords("(this|current|last|previous|past|prior) weekend")) { match, _ -> weekendPeriod(match.groupValues[1], today) }

    // "last saturday", "this saturday": one named day.
    consume(wholeWords("(this|current|last|previous|past|prior) (${WEEKDAY_NAMES.joinToString("|")})")) { match, _ ->
        namedDayPeriod(match.groupValues[1], match.groupValues[2], today)
    }

    // "last 30 days", "past two weeks", "previous 3 months".
    consume(wholeWords("(?:last|past|previous|prior) ($COUNT_PATTERN) ($UNIT_PATTERN)s?")) { match, _ ->
        val count = countFrom(match.groupValues[1]) ?: return@consume null
        rollingPeriod(count, AskUnit.fromWord(match.groupValues[2]), today)
    }

    // "this month", "last week", "previous year", "past month". "past" with no number is a rolling single unit.
    consume(wholeWords("(this|current|last|previous|past|prior) ($UNIT_PATTERN)")) { match, _ ->
        calendarUnit(match.groupValues[1], AskUnit.fromWord(match.groupValues[2]), today)
    }
    consume(wholeWords("year to date|ytd")) { _, _ -> calendarUnit("this", AskUnit.YEAR, today) }

    // "this semester", "last semester", and a semester by name: "fall 2026", "fall semester 2026", "summer of
    // 2026" ("autumn" is another word for fall). Before the dates, which would otherwise take "2026" for the year.
    consume(wholeWords("(this|current|last|previous|past|prior) semester")) { match, _ -> semesterPeriod(match.groupValues[1], today) }
    consume(wholeWords("($SEASON_PATTERN)(?: semester| of)? ([0-9]{4})")) { match, _ -> namedSemesterPeriod(match.groupValues[1], match.groupValues[2]) }
    // "this fall", "last spring semester", "in the summer", "in fall", "the fall semester": a season with no
    // year. A bare "fall" or "spring" is left alone, since "did my spending fall" and "Spring Street Deli"
    // aren't periods: it takes "this", "last", "in" (or "over", "during") or "semester" beside it. Never
    // with a year after it: "in fall 1850" is a year a question can't name, not this fall and a stray 1850.
    val noYearAfter = "(?!(?: semester| of)? [0-9]{4})"
    consume(wholeWords("(this|current|last|previous|past|prior) ($SEASON_PATTERN)$noYearAfter(?: semester)?")) { match, _ ->
        seasonPeriod(match.groupValues[1], match.groupValues[2], today)
    }
    consume(
        wholeWords("(?:(?:in|over|during) )?(?:the )?($SEASON_PATTERN)$noYearAfter semester|(?:in|over|during) (?:the )?($SEASON_PATTERN)$noYearAfter"),
    ) { match, _ -> seasonPeriod("the", match.groupValues[1].ifEmpty { match.groupValues[2] }, today) }

    consume(wholeWords("today")) { _, _ ->
        val label = formatDateWithYear(today)
        makePeriod(AskPeriodKind.DAY, today, today, chip = "today ($label)", inPhrase = "today", noun = "today")
    }
    consume(wholeWords("yesterday")) { _, _ ->
        val day = today.minusDays(1)
        makePeriod(AskPeriodKind.DAY, day, day, chip = "yesterday (${formatDateWithYear(day)})", inPhrase = "yesterday", noun = "yesterday")
    }

    // "last march": the most recent March before this month.
    consume(LAST_MONTH_NAME_PERIOD) { match, _ ->
        val monthNumber = MONTH_NUMBERS.getValue(match.groupValues[1])
        val thisMonth = YearMonth.from(today)
        var month = YearMonth.of(today.year, monthNumber)
        if (month >= thisMonth) month = month.minusMonths(12)
        monthPeriod(month, today)
    }

    // Dates: "march", "sep 2026", "oct 5", "2026-10-05", "2026".
    consume(wholeWords(DATE_PATTERN)) { match, textAfter ->
        val date = readDateText(match.value, today) ?: return@consume null
        // "may I spend" is a verb, not the month.
        if (match.value == "may" && AFTER_MAY_VERB.containsMatchIn(textAfter)) return@consume null
        // Remember how a month was typed, so "march vs april 2025" can give the bare month the other one's year.
        val typedYear = Regex("[0-9]{4}").containsMatchIn(match.value)
        periodFromDate(date, today).copy(
            isBareMonth = date.kind == AskPeriodKind.MONTH && !typedYear,
            isMonthWithYear = date.kind == AskPeriodKind.MONTH && typedYear,
        )
    }

    // "all time", "ever", "in total": said out loud, so the answer doesn't need to guess it.
    consume(wholeWords(ALL_TIME_WORDS)) { _, _ ->
        state.statedAllTime = true
        null
    }
    // consume() only removes words when it returns a period, so remove the all-time words here.
    state.text = wholeWords(ALL_TIME_WORDS).replace(state.text, " ")

    state.periods.sortBy { period -> period.position }

    // "march vs april 2025": a bare month beside a month that names its year means the same year, not
    // "the most recent March". (Two bare months, or two months with years, are left as typed.)
    if (state.periods.size == 2) {
        val withYear = state.periods.firstOrNull { period -> period.isMonthWithYear }
        val bare = state.periods.firstOrNull { period -> period.isBareMonth }
        if (withYear != null && bare != null) {
            val sameYear = monthPeriod(YearMonth.of(withYear.month!!.year, bare.month!!.monthValue), today)
            state.periods[state.periods.indexOf(bare)] = sameYear.copy(position = bare.position)
        }
    }
}

/**
 * "a day ago", "3 weeks ago", "two months ago": the day, the Monday-to-Sunday week, the calendar month
 * or the calendar year that far back. It is a period, never "per week", so it is never read as an average.
 */
internal fun agoPeriod(count: Int, unit: AskUnit, today: LocalDate): AskPeriod {
    val words = "${if (count == 1) "a" else count} ${unit.word}${if (count == 1) "" else "s"} ago"

    if (unit == AskUnit.DAY) {
        val day = today.minusDays(count.toLong())
        val label = formatDateWithYear(day)
        return makePeriod(AskPeriodKind.DAY, day, day, chip = "$words ($label)", inPhrase = "on $label", noun = label)
    }
    if (unit == AskUnit.WEEK) {
        val monday = mondayOf(today.minusDays(count.toLong() * MOST_DAYS_IN_A_WEEK))
        val weekOf = "the week of ${formatShortDate(monday)}"
        return namedPeriod(words, monday, monday.plusDays(MOST_DAYS_IN_A_WEEK - 1L), inPhrase = "in $weekOf")
    }
    if (unit == AskUnit.MONTH) {
        val month = YearMonth.from(today).minusMonths(count.toLong())
        return namedPeriod(words, month.atDay(1), month.atEndOfMonth(), month = month, inPhrase = "in ${formatMonthAndYear(month)}")
    }
    val year = today.year - count
    return makePeriod(
        kind = AskPeriodKind.NAMED, from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31), calendar = true,
        chip = "$words ($year)", inPhrase = "in $year", noun = year.toString(),
    )
}

/**
 * "this weekend" is the Saturday and Sunday of today's Monday-to-Sunday week, "last weekend" the pair a week
 * earlier. (So on a Saturday or Sunday, "last weekend" is the previous week's pair.) The dates shown stop
 * at today; days that haven't happened yet have no spending to count.
 */
internal fun weekendPeriod(word: String, today: LocalDate): AskPeriod {
    val isThis = word == "this" || word == "current"
    val monday = mondayOf(today).plusDays(if (isThis) 0 else -MOST_DAYS_IN_A_WEEK.toLong())
    val saturday = monday.plusDays(5)
    val sunday = monday.plusDays(6)
    val words = "${if (isThis) "this" else "last"} weekend"
    val shownEnd = if (sunday < today) sunday else today
    val dates = if (shownEnd < saturday) formatDateRange(saturday, sunday) else formatDateRange(saturday, shownEnd)
    return makePeriod(
        kind = AskPeriodKind.NAMED, from = saturday, to = sunday, calendar = true, chip = "$words ($dates)",
        inPhrase = "over $words", noun = words,
    )
}

/**
 * "this saturday" is that day of today's Monday-to-Sunday week (it may be ahead of us). "last saturday" is the
 * most recent one before today, so on a Saturday it means the one a week ago.
 */
internal fun namedDayPeriod(word: String, dayName: String, today: LocalDate): AskPeriod {
    val isThis = word == "this" || word == "current"
    val daysFromMonday = (WEEKDAY_NAMES.indexOf(dayName) + 6) % MOST_DAYS_IN_A_WEEK
    val dayThisWeek = mondayOf(today).plusDays(daysFromMonday.toLong())
    val day = if (isThis || dayThisWeek < today) dayThisWeek else dayThisWeek.minusDays(MOST_DAYS_IN_A_WEEK.toLong())
    val words = "${if (isThis) "this" else "last"} ${capitalize(dayName)}"
    return makePeriod(
        kind = AskPeriodKind.DAY, from = day, to = day, chip = "$words (${formatDateWithYear(day)})",
        inPhrase = "on $words", noun = words,
    )
}

/** "this month", "last week", "previous year", "past month": see extractPeriods. */
internal fun calendarUnit(word: String, unit: AskUnit, today: LocalDate): AskPeriod? {
    val isThis = word == "this" || word == "current"
    val isRolling = word == "past" // "past month" means the last month's worth of days, not the calendar month
    val offset = if (isThis) 0 else -1
    val thisOrLast = if (isThis) "this" else "last"

    if (isRolling) return rollingPeriod(1, unit, today)

    if (unit == AskUnit.WEEK) {
        val from = mondayOf(today).plusDays(offset * MOST_DAYS_IN_A_WEEK.toLong())
        return namedPeriod("$thisOrLast week", from, from.plusDays(MOST_DAYS_IN_A_WEEK - 1L))
    }
    if (unit == AskUnit.MONTH) {
        val month = YearMonth.from(today).plusMonths(offset.toLong())
        return namedPeriod("$thisOrLast month", month.atDay(1), month.atEndOfMonth(), month = month)
    }
    if (unit == AskUnit.YEAR) {
        val year = today.year + offset
        return makePeriod(
            kind = AskPeriodKind.NAMED, from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31), calendar = true,
            chip = "$thisOrLast year ($year)", inPhrase = "$thisOrLast year", noun = "$thisOrLast year",
        )
    }
    // "this day" / "last day" aren't a thing people say.
    return null
}

/**
 * "this semester" is the semester today is in, "last semester" the one before it in the school year
 * (Semesters.kt: Spring is January to May, Summer June and July, Fall August to December, and the
 * semester before a Fall or a Summer is that year's Spring). "past semester" means last semester:
 * there's no rolling semester's worth of days.
 */
private fun semesterPeriod(word: String, today: LocalDate): AskPeriod {
    val isThis = word == "this" || word == "current"
    val current = semesterOf(today)
    val semester = if (isThis) current else previousSemester(current)
    val words = "${if (isThis) "this" else "last"} semester"
    return makePeriod(
        kind = AskPeriodKind.NAMED, from = semester.from, to = semester.to, calendar = true, semester = semester.key,
        chip = "$words (${semester.label})", inPhrase = words, noun = words,
    )
}

/** "fall 2026" (or "autumn 2026"): that semester, by name. Null for a year outside the ones a question can name. */
private fun namedSemesterPeriod(seasonWord: String, yearText: String): AskPeriod? {
    val year = yearText.toInt()
    if (year < FIRST_YEAR_ALLOWED || year > LAST_YEAR_ALLOWED) return null
    val semester = semesterFromKey("${SEASON_KEYS.getValue(seasonWord)}-$yearText") ?: return null
    return makePeriod(
        kind = AskPeriodKind.NAMED, from = semester.from, to = semester.to, calendar = true, semester = semester.key,
        chip = "in ${semester.label}", inPhrase = "in ${semester.label}", noun = semester.label,
    )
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
private fun seasonPeriod(word: String, seasonWord: String, today: LocalDate): AskPeriod? {
    val season = SEASON_KEYS.getValue(seasonWord)
    val current = semesterOf(today)
    val isThis = word == "this" || word == "current"
    var year = current.year
    val thisYears = semesterFromKey("$season-$year") ?: return null
    if (word == "the") {
        if (thisYears.from > today) year -= 1
    } else if (!isThis) {
        if (thisYears.from >= current.from) year -= 1
    }
    val semester = semesterFromKey("$season-$year") ?: return null
    if (word == "the") {
        return makePeriod(
            kind = AskPeriodKind.NAMED, from = semester.from, to = semester.to, calendar = true, semester = semester.key,
            chip = "in ${semester.label}", inPhrase = "in ${semester.label}", noun = semester.label,
        )
    }
    val words = "${if (isThis) "this" else "last"} $season"
    return makePeriod(
        kind = AskPeriodKind.NAMED, from = semester.from, to = semester.to, calendar = true, semester = semester.key,
        chip = "$words (${semester.label})", inPhrase = words, noun = words,
    )
}
