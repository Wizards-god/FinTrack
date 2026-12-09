// The sums behind an answer, the links to Activity, and the wording shared by every kind of answer: how a period
// sits against the history, which transactions a question covers, and how its parts are put into a sentence.
// The same as the "The sums", "Links to Activity" and "Putting words to a question's parts" parts of
// public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Part
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.core.finance.Purchase
import me.parjanya.fintrack.core.finance.isHousing
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

/* -------------------------------------------------------------------------- */
/* Settings                                                                   */
/* -------------------------------------------------------------------------- */

/** The note every all-time answer ends with, up to the date: see notesFor. */
private const val ALL_TIME_NOTE_START = "All time means everything since your history starts, on "

/* -------------------------------------------------------------------------- */
/* The sums                                                                   */
/* -------------------------------------------------------------------------- */

/** How a period sits against the history. */
internal sealed interface AskScope {
    val period: AskPeriod
}

/**
 * A period that has days with data: the days that really have data (a range is cut to start no earlier than
 * the first transaction and to end no later than today) and how the period relates to them.
 */
internal class UsableScope(
    override val period: AskPeriod,
    val from: LocalDate,
    val to: LocalDate,
    val startsBeforeHistory: Boolean,
    val endsAfterToday: Boolean,
    val underWay: Boolean,
) : AskScope

/** A period with no days that have data: it ended before the history starts, or hasn't started yet. */
internal class UnusableScope(
    override val period: AskPeriod,
    /** True for a period that starts after today; false for one that ended before the history starts. */
    val isInTheFuture: Boolean,
) : AskScope

/**
 * How a period sits against the history, as the days that really have data.
 * A range is cut to start no earlier than the first transaction and to end no later than today.
 */
internal fun scopeOf(period: AskPeriod, historyStart: LocalDate, today: LocalDate): AskScope {
    if (period.to < historyStart) return UnusableScope(period, isInTheFuture = false)
    if (period.from > today) return UnusableScope(period, isInTheFuture = true)
    val from = if (period.from > historyStart) period.from else historyStart
    val to = if (period.to < today) period.to else today
    val startsBeforeHistory = period.from < historyStart && !period.isAllTime
    val endsAfterToday = period.to > today
    return UsableScope(period, from, to, startsBeforeHistory, endsAfterToday, underWay = period.calendar && endsAfterToday)
}

/** The answer when the period is outside the history. */
internal fun noDataAnswer(scope: UnusableScope, historyStart: LocalDate, today: LocalDate): AskNoData {
    if (scope.isInTheFuture) {
        return AskNoData("That hasn’t happened yet: today is ${formatDateWithYear(today)}, so there’s nothing for ${scope.period.noun} yet.")
    }
    return AskNoData("Your history starts ${formatDateWithYear(historyStart)}, so there’s nothing for ${scope.period.noun}.")
}

/** "Oct 1 to 16", "Jul 20 to Aug 31", "Dec 20, 2025 to Jan 5, 2026": a range of days in a sentence. */
internal fun rangeInWords(from: LocalDate, to: LocalDate): String {
    if (from == to) return formatShortDate(from)
    if (from.year != to.year) return "${formatDateWithYear(from)} to ${formatDateWithYear(to)}"
    if (from.month == to.month) return "${formatShortDate(from)} to ${to.dayOfMonth}"
    return "${formatShortDate(from)} to ${formatShortDate(to)}"
}

/** The sentences that say a period is only partly covered by the history, or isn't over yet. */
internal fun coverageNotes(scope: UsableScope, historyStart: LocalDate): List<String> {
    val notes = mutableListOf<String>()
    if (scope.startsBeforeHistory) {
        notes.add("Your history starts ${formatShortDate(historyStart)}, so this covers ${rangeInWords(scope.from, scope.to)}.")
    }
    if (scope.underWay) {
        notes.add(if (scope.startsBeforeHistory) "It isn’t over yet." else "That period isn’t over yet, so this covers ${rangeInWords(scope.from, scope.to)}.")
    }
    return notes
}

/**
 * True when a part counts as spending for this question. Housing set apart from spending (Kinds.kt) stays out of
 * every total, except that a question naming the Housing category ("how much on rent"), a place (the landlord) or
 * some words asked for it, so it counts then. A group ("Living") is a wide net, so it leaves housing out, as the charts do.
 */
internal fun isAskedSpending(transaction: Transaction, part: Part, subjects: List<AskSubject>): Boolean {
    if (part.kind.isSpending) return true
    return part.kind.isHousing && subjects.any { subject -> subject.kind != "group" && subject.test(transaction, part) }
}

/** True when some part of the transaction is spending (or a refund) that the subjects include. */
internal fun hasWantedSpending(transaction: Transaction, subjects: List<AskSubject>): Boolean {
    return transaction.parts.any { part -> isAskedSpending(transaction, part, subjects) && partIsWanted(transaction, part, subjects) }
}

internal fun partIsWanted(transaction: Transaction, part: Part, subjects: List<AskSubject>): Boolean {
    return subjects.isEmpty() || subjects.any { subject -> subject.test(transaction, part) }
}

/** What one transaction added to spending, counting only the parts the subjects include. A refund is negative. */
internal fun wantedSpending(transaction: Transaction, subjects: List<AskSubject>): Double {
    var spent = 0.0
    for (part in transaction.parts) {
        if (isAskedSpending(transaction, part, subjects) && partIsWanted(transaction, part, subjects)) spent += -part.amount
    }
    return roundToCents(spent)
}

/**
 * The transactions (newest first) in a range of days, on the wanted days of the week, that have spending
 * the subjects include. Refunds are in here too: they are part of "how much did I spend".
 */
internal fun spendingTransactionsIn(
    database: Database,
    from: LocalDate,
    to: LocalDate,
    subjects: List<AskSubject>,
    weekdayFilter: WeekdayFilter?,
): List<Transaction> {
    return database.transactions.filter { transaction ->
        transaction.date >= from && transaction.date <= to &&
            passesWeekdays(transaction.date, weekdayFilter) &&
            hasWantedSpending(transaction, subjects)
    }
}

/**
 * Total spending in those transactions, refunds taken off. With no subject it's summarizeTransactions(...).spent,
 * the very sum the rest of the app shows; with one, only the parts the subjects include are added.
 */
internal fun totalSpending(database: Database, transactions: List<Transaction>, subjects: List<AskSubject>): Double {
    if (subjects.isEmpty()) return summarizeTransactions(database, transactions).spent
    var total = 0.0
    for (transaction in transactions) total += wantedSpending(transaction, subjects)
    return roundToCents(total)
}

/** The purchases among them: more than $0 spent, so refunds don't count (and neither does a cancelled charge). */
internal fun purchasesAmong(transactions: List<Transaction>, subjects: List<AskSubject>): List<Purchase> {
    val purchases = mutableListOf<Purchase>()
    for (transaction in transactions) {
        val amount = wantedSpending(transaction, subjects)
        if (amount > 0 && transaction.status != TransactionStatus.REVERSED) purchases.add(Purchase(transaction, amount))
    }
    return purchases
}

/* -------------------------------------------------------------------------- */
/* Links to Activity                                                          */
/* -------------------------------------------------------------------------- */

private val SHORT_WEEKDAYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

/** Characters JavaScript's encodeURIComponent leaves alone besides letters and digits. */
private const val UNESCAPED_PUNCTUATION = "-_.!~*'()"

/**
 * Written the way JavaScript's encodeURIComponent writes it: every character except letters, digits
 * and - _ . ! ~ * ' ( ) becomes %XX bytes (UTF-8), so a space is %20 (not "+", as URLEncoder writes it).
 */
internal fun encodeUriComponent(text: String): String {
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

/** Takes the quotes out of a name and lower-cases it, ready to go inside quotes in a search. */
private fun cleanForSearch(text: String): String = text.replace("\"", "").lowercase()

/** The Activity search terms for one subject (see data/SearchQuery.kt), or null when it can't be written. */
private fun searchTermsFor(subject: AskSubject): String? {
    return when (subject) {
        is CategorySubject -> "cat:\"${cleanForSearch(subject.name)}\""
        is GroupSubject -> "cat:\"${cleanForSearch(subject.name)}\""
        is TextSubject -> "\"${cleanForSearch(subject.phrase)}\""
        is MerchantSubject -> {
            // A merchant search is "the name contains this text". Use what was typed if every merchant's name has it,
            // else the one merchant's own name.
            val lowerNames = subject.names.map { name -> name.lowercase() }
            val candidates = mutableListOf(subject.typedWords.joinToString(" "))
            if (lowerNames.size == 1) candidates.addAll(lowerNames)
            val fits = candidates.firstOrNull { candidate -> lowerNames.all { name -> name.contains(candidate) } }
            if (fits != null) "merchant:\"${cleanForSearch(fits)}\"" else null
        }
    }
}

/**
 * The link to Activity that shows exactly the transactions an answer used, or null when the search
 * language can't say it (two subjects added together, or "on weekends"). As a safeguard it runs the search
 * itself and only offers the link when it finds the very same transactions.
 *
 * buildActivityHref(subjects, from, to, weekdayFilter, extraTerms = ["", "type:spend"], expectedIds, database)
 *   → "/activity?q=merchant%3A%22uber%22%20from%3A2026-03-01%20to%3A2026-03-31"
 */
internal fun buildActivityHref(
    subjects: List<AskSubject>,
    from: LocalDate,
    to: LocalDate,
    weekdayFilter: WeekdayFilter?,
    extraTerms: List<String>,
    expectedIds: List<String>,
    database: Database,
): String? {
    if (subjects.size > 1) return null
    if (weekdayFilter != null && weekdayFilter.days.size > 1) return null

    val pieces = mutableListOf<String>()
    if (subjects.isNotEmpty()) {
        val subjectTerms = searchTermsFor(subjects[0]) ?: return null
        pieces.add(subjectTerms)
    }
    pieces.add("from:$from")
    pieces.add("to:$to")
    if (weekdayFilter != null) pieces.add("day:${SHORT_WEEKDAYS[weekdayFilter.days[0]]}")

    val expected = expectedIds.toSet()
    for (extra in extraTerms) {
        val query = (pieces + extra).filter { piece -> piece.isNotEmpty() }.joinToString(" ")
        val search = parseSearch(query)
        if (search.problems.isNotEmpty()) continue
        val found = database.transactions.filter { transaction -> matchesSearch(transaction, search, database) }
        if (found.size == expected.size && found.all { transaction -> transaction.id in expected }) {
            return "/activity?q=${encodeUriComponent(query)}"
        }
    }
    return null
}

/** A link to Activity for one category over a range (the rows of "top categories"). Not checked against the answer. */
internal fun categoryActivityHref(categoryName: String, from: LocalDate, to: LocalDate): String {
    val query = "cat:\"${cleanForSearch(categoryName)}\" from:$from to:$to type:spend"
    return "/activity?q=${encodeUriComponent(query)}"
}

/* -------------------------------------------------------------------------- */
/* Putting words to a question's parts                                        */
/* -------------------------------------------------------------------------- */

/** The part of a subject's wording to share: "on", "at" and "in" can be said once for several subjects. */
internal enum class SubjectWording { ON_PHRASE, CHIP }

/**
 * The subjects in a sentence: "at Uber", "on Dining Out", "at Uber and on Coffee & Snacks".
 * Subjects that begin with the same word share it: "on Coffee & Snacks and Dining Out".
 * Returns "" for all spending, otherwise the phrase with a leading space.
 */
internal fun subjectWords(subjects: List<AskSubject>, wording: SubjectWording = SubjectWording.ON_PHRASE): String {
    if (subjects.isEmpty()) return ""
    val phrases = subjects.map { subject -> if (wording == SubjectWording.CHIP) subject.chip else subject.onPhrase }
    val firstWords = phrases.map { phrase -> phrase.split(' ')[0] }
    val sharedPreposition = firstWords.all { word -> word == firstWords[0] } && firstWords[0] in listOf("on", "at", "in")
    if (sharedPreposition) return " ${firstWords[0]} ${joinWithAnd(phrases.map { phrase -> phrase.substring(firstWords[0].length + 1) })}"
    return " ${joinWithAnd(phrases)}"
}

/** True when the question already named the place (every subject is a merchant), so an answer needn't repeat it. */
internal fun onlyMerchants(subjects: List<AskSubject>): Boolean {
    if (subjects.size != 1) return false
    val subject = subjects[0]
    return subject is MerchantSubject && subject.names.size == 1
}

/** " at Uber Eats", or nothing when the question already said where. */
internal fun atMerchant(transaction: Transaction, alreadyKnown: Boolean): String {
    return if (alreadyKnown) "" else " at ${transaction.merchant}"
}

/** " in March 2026", " this month", " across all your history", with "(weekends only)" when days are limited. */
internal fun whenWords(period: AskPeriod, weekdayFilter: WeekdayFilter?): String {
    val days = if (weekdayFilter != null) " (${weekdayFilter.only})" else ""
    return " ${period.inPhrase}$days"
}

/** The list at the top of an answer that says what was understood. */
internal fun understoodList(
    label: String,
    subjects: List<AskSubject>,
    periods: List<AskPeriod>,
    weekdayFilter: WeekdayFilter?,
    extras: List<String> = emptyList(),
): List<String> {
    val chips = mutableListOf(label)
    for (subject in subjects) chips.add(subject.chip)
    chips.addAll(extras)
    for (period in periods) chips.add(period.chip)
    if (weekdayFilter != null) chips.add(weekdayFilter.label)
    return chips
}

/** "so far" for a period still under way, else nothing. Goes after "You’ve spent $50 on coffee". */
internal fun soFar(scope: UsableScope): String = if (scope.underWay) " so far" else ""

/** The sentence every all-time answer ends with. */
internal fun allTimeNote(historyStart: LocalDate): String = "$ALL_TIME_NOTE_START${formatDateWithYear(historyStart)}."
