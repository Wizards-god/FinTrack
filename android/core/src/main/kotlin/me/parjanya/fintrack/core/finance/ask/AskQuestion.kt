// Reading a question: what is being asked (an intent), about what (subjects), in which period, on which days of
// the week, and the words that couldn't be placed. No numbers are worked out here; AskAnswer.kt does that.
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
//   3. extractPeriods     find "last month", "in March", "since Sep 5", "between March and May"...
//   4. extractWeekdays    find "on weekends", "on Saturdays"
//   5. detectIntent       decide what is being asked: a total, a comparison, a count, an average...
//   6. leftover words     whatever remains (after small filler words like "the" and "did") is the SUBJECT:
//                         a category, a merchant, or a word in a note. If it can't be found, we say so.
//
// The same as the "Reading words" end of public/js/finance/ask.js: its days of the week, intents, and parseQuestion.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Database
import java.time.LocalDate

/** What is being asked. */
enum class AskIntent(
    /** The word the website uses for it. */
    val wireName: String,
    /** What the "understood" list says first. */
    val label: String,
) {
    TOTAL("total", "Spending"),
    COMPARE("compare", "Comparing spending"),
    COUNT("count", "Number of purchases"),
    AVERAGE("average", "Average spending"),
    BIGGEST("biggest", "Biggest purchase"),
    TOP("top", "Top spending"),
    LAST("last", "Latest purchase"),
    MONEY_IN("moneyIn", "Money in"),
    ONE_TIME("oneTime", "One-time purchases"),
    INVESTED("invested", "Money invested"),
    SAVED("saved", "Money in minus spending"),
    SPENDABLE("spendable", "What you can spend"),
    BUDGET("budget", "Budget"),
    SUBSCRIPTIONS("subscriptions", "Subscriptions and regular bills"),
    SHOW("show", "List of transactions"),
}

/** Questions about spending that can be narrowed to a subject (a category, a merchant, a word in a note). */
private val INTENTS_WITH_SUBJECTS: Set<AskIntent> = setOf(
    AskIntent.TOTAL, AskIntent.COMPARE, AskIntent.COUNT, AskIntent.AVERAGE, AskIntent.BIGGEST, AskIntent.TOP,
    AskIntent.LAST, AskIntent.SHOW, AskIntent.BUDGET, AskIntent.MONEY_IN,
)

/** Questions that can be narrowed to some days of the week. */
private val INTENTS_WITH_WEEKDAYS: Set<AskIntent> = setOf(
    AskIntent.TOTAL, AskIntent.COMPARE, AskIntent.COUNT, AskIntent.AVERAGE, AskIntent.BIGGEST, AskIntent.TOP,
    AskIntent.LAST, AskIntent.SHOW,
)

/** "Did I spend MORE on X or Y?" wants a straight answer about which; "LESS" asks the other way round. */
enum class WhichWay(val word: String) {
    MORE("more"),
    LESS("less"),
}

/** What a "top" question lists: places or categories. */
enum class TopKind(val wireName: String) {
    MERCHANTS("merchants"),
    CATEGORIES("categories"),
}

/**
 * Extras some intents use. They are set while the question is read, so the properties can change
 * until parseQuestion returns.
 */
class AskOptions {
    /** "when did I go to Uber": a question about a day. */
    var whenQuestion: Boolean = false

    /** The answer starts with "Yes." or "No.". */
    var yesNo: Boolean = false

    /** For a comparison of "more or less". */
    var whichWay: WhichWay? = null

    /** "per week": the average is per this. */
    var perUnit: AskUnit? = null

    /** "typical purchase": the average of one purchase. */
    var perPurchase: Boolean = false
    var topKind: TopKind? = null

    /** "top 8". */
    var topCount: Int? = null

    /** The question had words like "how much" or "spent" in it. */
    var isSpoken: Boolean = false

    /** The question had no question words at all, only a subject and/or a period: "coffee last month". */
    var isImplicit: Boolean = false
}

/** Some days of the week: "on weekends", "on Saturdays". days are numbered like the website: Sunday is 0. */
data class WeekdayFilter(
    val days: List<Int>,
    /** "on weekends". */
    val label: String,
    /** "weekends only". */
    val only: String,
)

/**
 * What a question was understood to mean (see [parseQuestion]):
 *   intent          what is asked (null when it can't tell)
 *   subjects        what the spending is narrowed to: empty means all spending
 *   periods         the periods named, in the order typed (empty means all time)
 *   weekdayFilter   null, or the days of the week asked about
 *   unknownWords    words that couldn't be placed
 *   options         extras some intents use
 *   issue           set when the question can't be answered as asked: the not-understood / no-match answer to give
 */
class ParsedQuestion(
    val original: String,
    var intent: AskIntent?,
    val options: AskOptions,
    var subjects: List<AskSubject>,
    val periods: List<AskPeriod>,
    val weekdayFilter: WeekdayFilter?,
    var unknownWords: List<String>,
    val statedAllTime: Boolean,
    var issue: AskIssue?,
    val today: LocalDate,
)

/* -------------------------------------------------------------------------- */
/* Days of the week                                                           */
/* -------------------------------------------------------------------------- */

/** The text of a question while it is being read, and what has been found in it so far. */
internal class QuestionState(var text: String) {
    val periods = mutableListOf<AskPeriod>()
    var weekdayFilter: WeekdayFilter? = null
    var statedAllTime = false
}

/**
 * Finds "on weekends", "on weekdays", "on Saturdays" and takes the words out of state.text.
 * Sets state.weekdayFilter to the days found (and how to say them) or leaves it null.
 */
internal fun extractWeekdays(state: QuestionState) {
    val days = LinkedHashSet<Int>()
    val labels = mutableListOf<String>()

    fun use(matchedDays: List<Int>, label: String) {
        days.addAll(matchedDays)
        labels.add(label)
    }

    state.text = wholeWords("weekends?").replace(state.text) { use(WEEKEND_DAYS, "weekends"); " " }
    state.text = wholeWords("weekdays?").replace(state.text) { use(WEEKDAY_DAYS, "weekdays"); " " }
    for ((dayNumber, name) in WEEKDAY_NAMES.withIndex()) {
        state.text = wholeWords("${name}s?").replace(state.text) { use(listOf(dayNumber), "${capitalize(name)}s"); " " }
    }

    if (days.isEmpty()) return
    state.weekdayFilter = WeekdayFilter(
        days = days.sorted(),
        label = "on ${joinWithAnd(labels)}",
        only = "${joinWithAnd(labels)} only",
    )
}

/** True when a day passes the weekday filter (or there is none). */
internal fun passesWeekdays(date: LocalDate, weekdayFilter: WeekdayFilter?): Boolean {
    if (weekdayFilter == null) return true
    return dayOfWeekNumber(date) in weekdayFilter.days
}

/* -------------------------------------------------------------------------- */
/* What is being asked                                                        */
/* -------------------------------------------------------------------------- */

/** Takes the first match of `regex` out of the question's text and returns it (or null when it isn't there). */
private fun take(state: QuestionState, regex: Regex): MatchResult? {
    val match = regex.find(state.text) ?: return null
    state.text = state.text.substring(0, match.range.first) + " ".repeat(match.value.length) + state.text.substring(match.range.last + 1)
    return match
}

/** Takes every match of `regex` out of the question's text. */
private fun takeAll(state: QuestionState, regex: Regex) {
    state.text = regex.replace(state.text) { match -> " ".repeat(match.value.length) }
}

private fun peek(state: QuestionState, regex: Regex): Boolean = regex.containsMatchIn(state.text)

/** "when did I go to Uber", "when was my biggest purchase": a question about a day. */
private val WHEN_QUESTION = Regex("""\bwhen (?:did|do|does|have|was|were|is)\b""")

/** "where did I buy coffee", "where do I shop": a question about places. */
private val WHERE_BOUGHT = Regex("""\bwhere (?:did|do|does|have) (?:i|we) (?:last )?(?:buy|bought|get|got|spend|spent|shop|shopped|pay|paid|order|ordered|go|went)\b""")

/** "one-time" (its hyphen is already gone by now, see normalizeText). */
private val ONE_TIME_WORDS = Regex("""\bone time\b""")

private val MORE_THAN_I_MADE = Regex("""\bmore than (?:i|we) (?:made|make|earned|earn|got|get|received|receive|bring in|brought in)\b""")
private val MENTIONS_COMPARING = Regex("""\b(?:vs|versus|against|compare[ds]?|comparing|comparison|difference)\b""")
private val MORE_OR_LESS_WORDS = Regex("""\b(?:more|less|higher|lower|bigger|fewer|greater)\b""")
private val OR_OR_THAN = Regex("""\b(?:or|than)\b""")
private val LESS_WORDS = Regex("""\b(?:less|fewer|lower)\b""")
private val MORE_WORDS = Regex("""\b(?:more|higher|bigger|greater)\b""")
private val COMPARING_WORDS = Regex("""\b(?:compare[ds]?|comparing|comparison|difference|more|less|higher|lower|bigger|fewer|greater)\b""")

private val BUDGET_WORDS = Regex("""\bbudgets?\b""")
private val LEFT_ON = Regex("""\b(?:left|remaining) (?:on|in|for|of)\b""")
private val AM_I = Regex("""\b(?:am|are) (?:i|we)\b""")
private val OVER_WORD = Regex("""\bover\b""")
private val BUDGET_TAKEN_WORDS = Regex("""\b(?:budgets?|left|remaining|over|under|within|on track|track)\b""")

private val CAN_SPEND = Regex("""\bhow much (?:money |cash )?(?:can|could|should|may) (?:i|we) (?:still |safely |actually )?(?:spend|afford)\b""")
private val DO_I_HAVE = Regex("""\bhow much (?:money |cash )?(?:do|have) (?:i|we) (?:have|got)(?: left| available)?(?: to spend)?\b""")
private val WHAT_CAN_I_SPEND = Regex("""\bwhat can (?:i|we) (?:spend|afford)\b""")
private val LEFT_TO_SPEND = Regex("""\b(?:left|available) to spend\b""")
private val SPENDABLE_WORDS = Regex("""\b(?:spendable|balances?)\b""")

private val MENTIONS_RECURRING = Regex("""\b(?:subscriptions?|recurring|memberships?)\b""")
private val SPENT_ON_SUBSCRIPTIONS_VS = Regex("""\b(?:spent|spend|spending) (?:on|for)\b.*\b(?:subscriptions?|recurring)\b.*\b(?:vs|versus)\b""")

private val SAVING_WORDS = Regex("""\b(?:save|saved|saving|savings|net|left over|leftover|overspend|overspent|in the red|break even)\b""")
private val INVEST_WORDS = Regex("""\binvest(?:ed|ing|ment|ments)?\b""")

private val FAMILY_SUPPORT = Regex("""\bfamily support\b""")
private val MONEY_IN_WORDS = Regex("""\b(?:incomes?|earn(?:ed|ing|ings)?|receive[ds]?|receiving|deposit(?:s|ed)?|salary|paychecks?|money in|paid me)\b""")
private val CAME_IN = Regex("""\b(?:came|come|comes|coming) in\b""")
private val HOW_MUCH_DID_I_GET = Regex("""\bhow much (?:did|do|have|will) (?:i|we) (?:get|got|make|made)\b""")
private val GET_PAID = Regex("""\b(?:get|got|getting) paid\b""")

private val BIGGEST_WORDS = Regex("""\b(?:biggest|largest|most expensive|priciest|costliest|highest)\b""")
private val LAST_WORD = Regex("""\blast\b""")
private val MOST_RECENT_WORDS = Regex("""\b(?:most recent|latest)\b""")
private val LAST_WORDS = Regex("""\b(?:last|most recent|latest)\b""")
private val WHERE_WORD = Regex("""\bwhere\b""")

private val HOW_MANY = Regex("""\bhow many\b""")
private val HOW_OFTEN = Regex("""\bhow often\b""")
private val NUMBER_OF = Regex("""\b(?:number|count) of\b""")
private val COUNT_WORDS = Regex("""\b(?:how many|how often|number of|count of)\b""")

private val UNIT_MATCH = Regex("""\b(?:per|a|each|every) (day|week|month|year)\b|\b(daily|weekly|monthly|yearly)\b""")
private val MENTIONS_AVERAGE = Regex("""\b(?:average|averaged|averages|avg|mean|typical|usual|usually|normally|median)\b""")
private val HOW_MUCH = Regex("""\bhow much\b""")
private val PER_UNIT_WORDS = Regex("""\b(?:per|a|each|every) (?:day|week|month|year)\b|\b(?:daily|weekly|monthly|yearly)\b""")
private val PER_PURCHASE_WORDS = Regex("""\b(?:purchase|purchases|ticket|transaction|transactions|order|orders|visit|visits|bill|charge|charges)\b""")
private val TYPICAL_WORDS = Regex("""\b(?:typical|usual|median)\b""")
private val AVERAGE_WORDS = Regex("""\b(?:average|averaged|averages|avg|mean|typical|usual|usually|normally|median|on average)\b""")

private val TOP_MATCH = Regex("""\btop(?: (\d{1,2}))?\b""")
private val WHERE_MONEY_WENT = Regex("""\bwhere (?:did|does|do|has) (?:all )?(?:my|the) money (?:go|went|gone)\b""")
private val WHERE_DO_I_SPEND_MOST = Regex("""\bwhere (?:do|did|does) (?:i|we) (?:spend|shop|buy) (?:the )?most\b""")
private val WHAT_DO_I_SPEND_MOST = Regex("""\bwhat (?:do|did|does) (?:i|we) spend (?:the )?most\b""")
private val MOST_CATEGORIES = Regex("""\b(?:most|biggest) (?:money )?(?:categories|category|merchants?|places|stores|shops)\b""")
private val SPEND_THE_MOST = Regex("""\bspend(?:ing)? (?:the )?most\b""")
private val BREAKDOWN = Regex("""\bbreakdown\b""")
private val PLACE_WORDS = Regex("""\b(?:merchants?|places|stores|shops|vendors)\b""")
private val WHERE_SHOP_OR_BUY_MOST = Regex("""\bwhere (?:do|did|does) (?:i|we) (?:shop|buy) (?:the )?most\b""")
private val TOP_WORDS = Regex(
    """\btop(?: \d{1,2})?\b|\bwhere (?:did|does|do|has) (?:all )?(?:my|the) money (?:go|went|gone)\b""" +
        """|\bwhere (?:do|did|does) (?:i|we) (?:spend|shop|buy) (?:the )?most\b""" +
        """|\bwhat (?:do|did|does) (?:i|we) spend (?:the )?most(?: money)?(?: on| at)?\b""" +
        """|\b(?:most|biggest) (?:money )?(?:on|at)?\b|\bspend(?:ing)? (?:the )?most\b|\bbreakdown\b|\bby (?:category|merchant)\b""" +
        """|\bwhere (?:did|do|does|have) (?:i|we) (?:buy|bought|get|got|spend|spent|shop|shopped|pay|paid|order|ordered|go|went)\b""",
)
private val TOP_KIND_WORDS = Regex("""\b(?:merchants?|places|stores|shops|vendors|categories|category)\b""")

private val BIGGEST_SINGLE_WORDS = Regex("""\b(?:biggest|largest|most expensive|priciest|costliest|highest)(?: single)?\b""")

/** "What did I buy at Target?" asks for the things bought, so it's a list, not a sum. */
private val LIST_WORDS = Regex("""\b(?:show|list|display)\b|\bwhat (?:did|have) (?:i|we) (?:buy|bought|purchase|purchased|order|ordered)\b""")

private val SPOKEN_WORDS = Regex("""\b(?:how much|spend|spent|spending|pay|paid|cost|costs|bought|buy|purchase|purchases|what did)\b""")

/** The intent found in a question, and the extras that came with it. */
internal class DetectedIntent(val intent: AskIntent?, val options: AskOptions)

/**
 * Works out what is being asked, in a fixed order (the more specific questions first), and takes the
 * words that made it clear out of state.text. The intent is null when it can't tell.
 *
 *   detectIntent over "how much did i spend on uber"      → TOTAL
 *   detectIntent over "when did i last go to uber"         → LAST
 *   detectIntent over "did i spend more than i made"       → SAVED, with options.yesNo
 */
internal fun detectIntent(state: QuestionState): DetectedIntent {
    val options = AskOptions()
    fun done(intent: AskIntent) = DetectedIntent(intent, options)

    // "When did I go to Uber?" asks for a day, not a total. The word is taken out and remembered: such a question
    // is answered as "your last purchase" (below), and checkShape refuses it for kinds of answer with no day to give.
    if (peek(state, WHEN_QUESTION)) {
        options.whenQuestion = true
        takeAll(state, Regex("""\bwhen\b"""))
    }
    // "Where did I buy coffee?" asks for places. "Where did my money go?" is handled with the top lists below.
    val asksWhereBought = peek(state, WHERE_BOUGHT)

    // One-time purchases ("how much one-time this month", "one-time purchases", "how much on One-time"). They are
    // not part of regular spending, so they have a question of their own rather than being a subject of "total".
    if (peek(state, ONE_TIME_WORDS)) {
        takeAll(state, ONE_TIME_WORDS)
        return done(AskIntent.ONE_TIME)
    }

    // "Did I spend more than I made?" is about saving, not about comparing two things.
    if (take(state, MORE_THAN_I_MADE) != null) {
        options.yesNo = true
        return done(AskIntent.SAVED)
    }

    // Comparing: "March vs April", "compare X and Y", "did I spend more on X or Y".
    val mentionsComparing = peek(state, MENTIONS_COMPARING)
    val asksMoreOrLess = peek(state, MORE_OR_LESS_WORDS) && peek(state, OR_OR_THAN)
    if (mentionsComparing || asksMoreOrLess) {
        if (asksMoreOrLess && !mentionsComparing) {
            val asksLess = peek(state, LESS_WORDS) && !peek(state, MORE_WORDS)
            options.whichWay = if (asksLess) WhichWay.LESS else WhichWay.MORE
        }
        takeAll(state, COMPARING_WORDS)
        return done(AskIntent.COMPARE)
    }

    // Budgets come before "how much do I have": "how much do I have left on groceries" is about the budget.
    if (peek(state, BUDGET_WORDS) || peek(state, LEFT_ON)) {
        // Only "am I over budget?" gets a Yes or No: for "am I on track?" a bare "No." could mean either thing.
        options.yesNo = peek(state, AM_I) && peek(state, OVER_WORD)
        takeAll(state, BUDGET_TAKEN_WORDS)
        return done(AskIntent.BUDGET)
    }

    // What can I spend: the money in the bank minus what the cards owe (finance/spendable.js).
    val asksWhatCanBeSpent = take(state, CAN_SPEND) != null ||
        take(state, DO_I_HAVE) != null ||
        take(state, WHAT_CAN_I_SPEND) != null ||
        take(state, LEFT_TO_SPEND) != null ||
        take(state, SPENDABLE_WORDS) != null
    if (asksWhatCanBeSpent) return done(AskIntent.SPENDABLE)

    // Subscriptions. If a period was given too ("subscriptions last month"), it's a spending question on that category instead.
    val mentionsRecurring = peek(state, MENTIONS_RECURRING)
    if (mentionsRecurring && state.periods.isEmpty() && !peek(state, SPENT_ON_SUBSCRIPTIONS_VS)) {
        takeAll(state, MENTIONS_RECURRING)
        return done(AskIntent.SUBSCRIPTIONS)
    }

    // Saving: money in minus spending.
    if (peek(state, SAVING_WORDS)) {
        takeAll(state, SAVING_WORDS)
        return done(AskIntent.SAVED)
    }

    if (peek(state, INVEST_WORDS)) {
        takeAll(state, INVEST_WORDS)
        return done(AskIntent.INVESTED)
    }

    // Money coming in. "family support" stays in the text: it names a category, and the category is the subject.
    val keepsFamilySupport = peek(state, FAMILY_SUPPORT)
    val asksMoneyIn = take(state, MONEY_IN_WORDS) != null ||
        take(state, CAME_IN) != null ||
        take(state, HOW_MUCH_DID_I_GET) != null ||
        take(state, GET_PAID) != null ||
        keepsFamilySupport
    if (asksMoneyIn) return done(AskIntent.MONEY_IN)

    // When did I last...: "last" is still in the text because "last month/week/year" was taken as a period already.
    val asksBiggest = peek(state, BIGGEST_WORDS)
    if (peek(state, LAST_WORD) || peek(state, MOST_RECENT_WORDS) || (options.whenQuestion && !asksBiggest)) {
        takeAll(state, LAST_WORDS)
        if (asksWhereBought) takeAll(state, WHERE_WORD) // "where did I last buy coffee": the answer names the place
        return done(AskIntent.LAST)
    }

    if (peek(state, HOW_MANY) || peek(state, HOW_OFTEN) || peek(state, NUMBER_OF)) {
        takeAll(state, COUNT_WORDS)
        return done(AskIntent.COUNT)
    }

    // Averages: "per week", "a month", "typical purchase".
    val unitMatch = UNIT_MATCH.find(state.text)
    val mentionsAverage = peek(state, MENTIONS_AVERAGE)
    if (mentionsAverage || (unitMatch != null && peek(state, HOW_MUCH))) {
        if (unitMatch != null) {
            val unitText = unitMatch.groups[1]?.value ?: when (unitMatch.groups[2]!!.value) {
                "daily" -> "day"
                "weekly" -> "week"
                "monthly" -> "month"
                else -> "year"
            }
            options.perUnit = AskUnit.fromWord(unitText)
            takeAll(state, PER_UNIT_WORDS)
        } else if (peek(state, PER_PURCHASE_WORDS) || peek(state, TYPICAL_WORDS)) {
            options.perPurchase = true
        }
        takeAll(state, AVERAGE_WORDS)
        return done(AskIntent.AVERAGE)
    }

    // Top lists: "top merchants", "where did my money go", "what do I spend the most on".
    val topMatch = TOP_MATCH.find(state.text)
    val asksWhereMoneyWent = peek(state, WHERE_MONEY_WENT) ||
        peek(state, WHERE_DO_I_SPEND_MOST) ||
        peek(state, WHAT_DO_I_SPEND_MOST) ||
        peek(state, MOST_CATEGORIES) ||
        peek(state, SPEND_THE_MOST) ||
        peek(state, BREAKDOWN)
    if (topMatch != null || asksWhereMoneyWent || asksWhereBought) {
        val typedCount = topMatch?.groups?.get(1)?.value
        if (typedCount != null) options.topCount = minOf(typedCount.toInt(), MOST_TOP_ROWS)
        val asksForPlaces = peek(state, PLACE_WORDS) || (asksWhereBought && !asksWhereMoneyWent) || peek(state, WHERE_SHOP_OR_BUY_MOST)
        options.topKind = if (asksForPlaces) TopKind.MERCHANTS else TopKind.CATEGORIES
        takeAll(state, TOP_WORDS)
        takeAll(state, TOP_KIND_WORDS)
        return done(AskIntent.TOP)
    }

    // Biggest single purchase.
    if (peek(state, BIGGEST_WORDS)) {
        takeAll(state, BIGGEST_SINGLE_WORDS)
        return done(AskIntent.BIGGEST)
    }

    // "What did I buy at Target?" asks for the things bought, so it's a list, not a sum.
    if (peek(state, LIST_WORDS)) {
        takeAll(state, LIST_WORDS)
        return done(AskIntent.SHOW)
    }

    // Anything else is "how much did I spend...", spoken or not. Whether it was spoken matters: a bare word
    // like "ubr" might be a typo, and a bare word with nothing else around it is a weaker question.
    options.isSpoken = peek(state, SPOKEN_WORDS)
    return DetectedIntent(if (options.isSpoken) AskIntent.TOTAL else null, options)
}

/* -------------------------------------------------------------------------- */
/* Reading a whole question                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Reads a question and says what was understood, without working out any numbers.
 *
 * parseQuestion("how much on uber in march vs april", database, today)
 *   → intent COMPARE, subjects [uber], periods [March 2026, April 2026], …
 *
 * @param today the day the question is asked on (the website uses referenceDate(database))
 * @param catalog what the database contains that a question could name; build it once per database
 */
fun parseQuestion(
    text: String,
    database: Database,
    today: LocalDate,
    catalog: AskCatalog = buildAskCatalog(database),
): ParsedQuestion {
    val original = trimLikeJavaScript(text).take(MAX_QUESTION_LENGTH)
    val protectedQuestion = protectNames(normalizeText(original), catalog)
    val state = QuestionState(protectedQuestion.text)

    extractPeriods(state, today)
    extractWeekdays(state)
    val detected = detectIntent(state)

    val parsed = ParsedQuestion(
        original = original, intent = detected.intent, options = detected.options, subjects = emptyList(),
        periods = state.periods, weekdayFilter = state.weekdayFilter, unknownWords = emptyList(),
        statedAllTime = state.statedAllTime, issue = null, today = today,
    )

    // What is left, once filler words are dropped, is the subject (or, for questions with none, unknown words).
    val joiningWords = if (detected.intent == AskIntent.COMPARE) JOINING_WORDS_WHEN_COMPARING else JOINING_WORDS_WHEN_ADDING
    val leftoverWords = state.text.split(' ').filter { word -> word.isNotEmpty() && word !in FILLER_WORDS }
    val groups = splitIntoGroups(leftoverWords, joiningWords)

    if (detected.intent == null && groups.isEmpty() && state.periods.isEmpty()) {
        val message = if (original.isNotEmpty()) {
            "I’m not sure what you’re asking in ${quoted(original)}, so I haven’t guessed."
        } else {
            "Type a question to get an answer."
        }
        parsed.issue = notUnderstood(message, database, today)
        return parsed
    }

    if (detected.intent == null) {
        // No question words at all, only a subject and/or a period: "coffee last month", "Uber".
        parsed.intent = AskIntent.TOTAL
        parsed.options.isImplicit = true
    }

    val problem = checkShape(parsed, groups)
    if (problem != null) {
        parsed.issue = notUnderstood(problem, database, today)
        return parsed
    }

    if (parsed.intent !in INTENTS_WITH_SUBJECTS) {
        // These questions take no subject, so any leftover word is something we couldn't place.
        val strays = groups.flatten().flatMap { word -> wordsBehind(word, protectedQuestion.spans) }
        if (strays.isNotEmpty()) {
            parsed.unknownWords = strays
            val explanation = parsed.intent?.let { intent -> EXPLAIN_NO_SUBJECT[intent] } ?: ""
            val message = "I couldn’t place ${joinWithAnd(strays.map(::quoted))} in that question, so I haven’t guessed. $explanation"
            parsed.issue = notUnderstood(trimLikeJavaScript(message), database, today)
        }
        return parsed
    }

    findSubjects(parsed, groups, protectedQuestion.spans, catalog, database, today)
    return parsed
}

/** What to tell someone who adds a subject to a question that can't take one. */
private val EXPLAIN_NO_SUBJECT: Map<AskIntent, String> = mapOf(
    AskIntent.ONE_TIME to "I can only total all your one-time purchases for a period.",
    AskIntent.SPENDABLE to "This one is about your balance right now.",
    AskIntent.SUBSCRIPTIONS to "I can list all your subscriptions, but not narrow them down.",
    AskIntent.INVESTED to "I can only total everything you moved to investments.",
    AskIntent.SAVED to "I can only work out money in minus spending for a period.",
)

/** Splits the leftover words at "and", "or"...: ["coffee", "and", "uber", "eats"] → [["coffee"], ["uber", "eats"]]. */
private fun splitIntoGroups(words: List<String>, joiningWords: Set<String>): List<List<String>> {
    val groups = mutableListOf<List<String>>()
    var current = mutableListOf<String>()
    for (word in words) {
        if (word in joiningWords || word == "vs" || word == "versus" || word == "against") {
            if (current.isNotEmpty()) groups.add(current)
            current = mutableListOf()
        } else {
            current.add(word)
        }
    }
    if (current.isNotEmpty()) groups.add(current)
    return groups
}

/** Checks the parts of the question fit together. Returns a sentence saying what's wrong, or null. */
private fun checkShape(parsed: ParsedQuestion, groups: List<List<String>>): String? {
    val intent = parsed.intent
    val periods = parsed.periods
    val weekdayFilter = parsed.weekdayFilter
    val options = parsed.options

    if (weekdayFilter != null && intent !in INTENTS_WITH_WEEKDAYS) {
        return "I can’t narrow that to ${weekdayFilter.label.removePrefix("on ")}, so I haven’t guessed."
    }
    if (options.whenQuestion && intent != AskIntent.LAST && intent != AskIntent.BIGGEST) {
        return "I can tell you when your last purchase was, or the date of your biggest one, but I can’t say when other things happened, so I haven’t guessed."
    }
    if (intent == AskIntent.COMPARE) {
        val sidesAreSubjects = groups.size == 2 && periods.size <= 1
        val sidesArePeriods = periods.size == 2 && groups.size <= 1
        if (!sidesAreSubjects && !sidesArePeriods) {
            return "To compare, give me two periods (“March vs April”) or two things (“coffee vs dining out this year”)."
        }
        return null
    }
    if (periods.size > 1) {
        return "That names more than one period. To compare two, try “March vs April”. For one stretch of time, try “between March and May”."
    }
    if (intent == AskIntent.SPENDABLE && periods.isNotEmpty()) {
        return "What you can spend is about your balance right now, not a period."
    }
    if (intent == AskIntent.SUBSCRIPTIONS && periods.isNotEmpty()) {
        return "Regular charges are found across your whole history, not within a period."
    }
    if (intent == AskIntent.AVERAGE && options.perUnit == null && !options.perPurchase) {
        return "Average per what? Add “per week”, “per month”, “per day” or “per purchase”."
    }
    return null
}

/** A group of leftover words that matched nothing: all its words, and the ones to blame. */
private class NotFound(val words: List<String>, val lostWords: List<String>)

private val NUMBER_OR_AMOUNT = Regex("""[$]?\d[\d.]*%?""")

/** Turns the leftover groups into subjects, or into the "no match" answer when a group can't be found. */
private fun findSubjects(
    parsed: ParsedQuestion,
    groups: List<List<String>>,
    spans: List<String>,
    catalog: AskCatalog,
    database: Database,
    today: LocalDate,
) {
    val moneyIn = parsed.intent == AskIntent.MONEY_IN
    val subjects = mutableListOf<AskSubject>()
    val notFound = mutableListOf<NotFound>() // each: a group nothing matched

    for (group in groups) {
        val words = group.flatMap { word -> wordsBehind(word, spans) }
        val isWholeSpending = words.size == 1 && words[0] in WHOLE_SPENDING_WORDS
        if (isWholeSpending) continue

        // "over $50" or "5 percent": amounts and numbers can't narrow a question here, and saying so beats a "no match".
        // Words that came from a protected name ("7-Eleven", "Forever 21") are part of that name, not an amount.
        val typedWords = group.filter { word -> !PLACEHOLDER_PATTERN.matches(word) }
        val number = typedWords.firstOrNull { word -> NUMBER_OR_AMOUNT.matches(word) }
        if (number != null) {
            parsed.unknownWords = listOf(number)
            parsed.issue = notUnderstood(
                "I can’t narrow a question by an amount or a number yet, so I haven’t guessed at ${quoted(number)}. Search Activity for that, like “>50”.",
                database, today,
            )
            return
        }

        // "grocery bill" means groceries: a closing "bill" is dropped when the whole phrase matches nothing.
        val subject = findSubject(words, catalog, database, moneyIn)
            ?: if (words.size > 1 && words.last() in TRAILING_NOUNS) findSubject(words.dropLast(1), catalog, database, moneyIn) else null
        if (subject != null) {
            subjects.add(subject)
            continue
        }
        // Which words are the problem? Those that don't match on their own. If each does, the pair is.
        val lost = words.filter { word -> findSubject(listOf(word), catalog, database, moneyIn) == null }
        notFound.add(NotFound(words, if (lost.isNotEmpty() && lost.size < words.size) lost else words))
    }

    parsed.subjects = uniqueSubjects(subjects)

    if (parsed.intent == AskIntent.COMPARE && notFound.isEmpty() && parsed.periods.size < 2 && groups.size == 2 && parsed.subjects.size < 2) {
        parsed.issue = notUnderstood("Those two are the same thing, so there is nothing to compare.", database, today)
        return
    }
    if (notFound.isNotEmpty()) {
        parsed.unknownWords = notFound.flatMap { entry -> entry.lostWords }
        parsed.issue = noMatch(parsed, notFound, subjects, catalog, database, today)
        return
    }
    if (parsed.intent == AskIntent.BUDGET) {
        val notACategory = parsed.subjects.firstOrNull { subject -> subject.kind != "category" }
        if (notACategory != null || parsed.subjects.size > 1) {
            parsed.issue = notUnderstood("Budgets are set for the whole month or for one category, so I can only check those.", database, today)
        }
    }
}

/** Drops a subject that was named twice ("coffee and coffee"). */
private fun uniqueSubjects(subjects: List<AskSubject>): List<AskSubject> {
    val seen = HashSet<String>()
    val unique = mutableListOf<AskSubject>()
    for (subject in subjects) {
        val identity = when (subject) {
            is CategorySubject -> subject.name
            is GroupSubject -> subject.name
            is TextSubject -> subject.phrase
            is MerchantSubject -> subject.keys.sorted().joinToString(",")
        }
        if (seen.add("${subject.kind}:$identity")) unique.add(subject)
    }
    return unique
}

/* -------------------------------------------------------------------------- */
/* Questions that can't be answered                                           */
/* -------------------------------------------------------------------------- */

/** The answer when it can't tell what is being asked: a message and a few real questions to try. */
internal fun notUnderstood(message: String, database: Database, today: LocalDate): AskNotUnderstood {
    val suggestions = candidateExamples(database, today).take(MOST_SUGGESTIONS + 1)
        .map { question -> AskSuggestion(label = question, question = question) }
    return AskNotUnderstood(message, suggestions)
}

/**
 * The answer when words in the question match nothing in the history. If they look like a misspelling,
 * it offers what they might have meant (as links; nothing is applied for you).
 */
private fun noMatch(
    parsed: ParsedQuestion,
    notFound: List<NotFound>,
    foundSubjects: List<AskSubject>,
    catalog: AskCatalog,
    database: Database,
    today: LocalDate,
): AskIssue {
    val typed = notFound.map { entry -> entry.lostWords.joinToString(" ") }

    // Money in can be narrowed to a category (Family Support, Interest...), but not to who sent it.
    if (parsed.intent == AskIntent.MONEY_IN) {
        return notUnderstood(
            "I can total all money in, or money in a category like Family Support, but I can’t narrow it by ${joinWithAnd(typed.map(::quoted))} yet.",
            database, today,
        )
    }

    // Words like "most" or "next" belong to questions, not to merchants, so "nothing matches" would be the wrong thing to say.
    val allQuestionWords = notFound.all { entry -> entry.lostWords.all { word -> word in RESERVED_WORDS } }
    if (allQuestionWords) {
        return notUnderstood("I couldn’t place ${joinWithAnd(typed.map(::quoted))} in that question, so I haven’t guessed.", database, today)
    }

    val lists = notFound.map { entry -> entry to didYouMean(entry.lostWords, catalog) }
    val anySuggestion = lists.any { (_, options) -> options.isNotEmpty() }

    // A bare word with no question around it and nothing close to it is more likely gibberish than a merchant.
    if (parsed.options.isImplicit && !anySuggestion) {
        return notUnderstood("I’m not sure what ${joinWithAnd(typed.map(::quoted))} means, so I haven’t guessed.", database, today)
    }

    var message = "Nothing in your history matches ${joinWithAnd(typed.map(::quoted))}."

    // What was fine on its own, which we deliberately didn't answer for.
    val fineAlone = foundSubjects.map { subject -> subject.short }.toMutableList()
    for (entry in notFound) {
        val fine = entry.words.filter { word -> word !in entry.lostWords }
        if (fine.isNotEmpty()) fineAlone.add(fine.joinToString(" "))
    }
    if (fineAlone.isNotEmpty()) message += " I haven’t answered for ${joinWithAnd(fineAlone)} alone, because that would leave out what you asked."

    val suggestions = mutableListOf<AskSuggestion>()
    for ((entry, options) in lists) {
        if (options.isEmpty()) continue
        val names = options.map { option -> option.display }
        val namesInWords = if (names.size > 1) "${names.dropLast(1).joinToString(", ")} or ${names.last()}" else names[0]
        message += " Did you mean $namesInWords?"
        for (option in options) {
            suggestions.add(AskSuggestion(label = option.display, question = replacePhrase(parsed.original, entry.lostWords, option.replacement)))
        }
    }
    if (!anySuggestion) {
        for (question in candidateExamples(database, today).take(MOST_SUGGESTIONS)) suggestions.add(AskSuggestion(label = question, question = question))
    }
    return AskNoMatch(message, suggestions)
}

/** Puts `replacement` where the unmatched words were in the question the person typed. */
private fun replacePhrase(question: String, words: List<String>, replacement: String): String {
    val lowerQuestion = question.lowercase()
    val phrase = words.joinToString(" ")
    val index = lowerQuestion.indexOf(phrase)
    if (index == -1) return "How much did I spend on $replacement?"
    return "${question.substring(0, index)}$replacement${question.substring(index + phrase.length)}"
}
