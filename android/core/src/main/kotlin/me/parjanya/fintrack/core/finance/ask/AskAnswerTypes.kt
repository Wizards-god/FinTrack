// What "Ask your money" gives back for a question. Every answer has a status:
//   answered         an intent, a headline, what was understood, rows, the transactions used, a link and a note
//   no-match         a word in the question matches nothing in the history (with suggestions)
//   not-understood   it can't tell what is being asked (with suggestions)
//   no-data          the period is outside the history, so $0 would be a lie
// The same as the result shapes described at the top of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

/** A question to try, shown as a link: the website turns each into /ask?q=<question>. */
data class AskSuggestion(
    val label: String,
    val question: String,
)

/** One line of an answer's table: "Spent in total" and "$184.00", with a link to the page it is about when there is one. */
data class AskRow(
    val label: String,
    val value: String,
    val href: String? = null,
)

/** What a question got back. */
sealed interface AskAnswer {
    /** "answered", "no-match", "not-understood" or "no-data". */
    val status: String
}

/**
 * A question that was answered.
 *   intent          what was asked
 *   headline        the sentence that answers it: "You spent $184.00 at Uber in March 2026."
 *   understood      what the question was read as, one short piece at a time: ["Spending", "at Uber", "in March 2026"]
 *   rows            a small table of details (can be empty)
 *   transactionIds  the transactions the answer is made of
 *   matchCount      how many transactions matched
 *   activityHref    a link to Activity showing those transactions, or null when the search language can't say it
 *   note            extra sentences (what the period covers, what isn't counted), or ""
 */
data class AskAnswered(
    val intent: AskIntent,
    val headline: String,
    val understood: List<String>,
    val rows: List<AskRow> = emptyList(),
    val transactionIds: List<String> = emptyList(),
    val matchCount: Int = 0,
    val activityHref: String? = null,
    val note: String = "",
) : AskAnswer {
    override val status: String get() = "answered"
}

/** A question that couldn't be answered as asked: it says why, and offers questions to try instead. */
sealed interface AskIssue : AskAnswer {
    val message: String
    val suggestions: List<AskSuggestion>
}

/** It can't tell what is being asked. */
data class AskNotUnderstood(
    override val message: String,
    override val suggestions: List<AskSuggestion>,
) : AskIssue {
    override val status: String get() = "not-understood"
}

/** A word in the question matches nothing in the history. */
data class AskNoMatch(
    override val message: String,
    override val suggestions: List<AskSuggestion>,
) : AskIssue {
    override val status: String get() = "no-match"
}

/** The period is outside the history (before it starts, or not yet happened), or there is nothing to work from. */
data class AskNoData(
    val message: String,
) : AskAnswer {
    override val status: String get() = "no-data"
}
