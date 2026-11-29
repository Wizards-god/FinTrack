// Example questions built from this person's own data: their top merchant, top category and recent months.
// The same as the "Example questions" part of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.formatMonthName
import java.time.LocalDate
import java.time.YearMonth

private const val EXAMPLES_SHOWN = 6

/** Like JavaScript's "if (text)": there is a text, and it isn't empty. */
private fun hasText(text: String?): Boolean = text != null && text.isNotEmpty()

/**
 * Questions built from this person's own top merchant, top category and recent months. They aren't checked
 * (see exampleQuestions); this is also what "I didn’t understand" offers as things to try.
 */
internal fun candidateExamples(database: Database, today: LocalDate): List<String> {
    val history = firstTransactionDate(database)
    val historyEnd = today
    val transactions = if (history != null) database.transactions.filter { transaction -> transaction.date <= historyEnd } else emptyList()

    val merchants = spendingByMerchant(database, transactions).filter { merchant -> merchant.total > 0 }
    val topMerchant = merchants.firstOrNull()?.merchant
    val secondMerchant = merchants.getOrNull(1)?.merchant.takeIf { name -> hasText(name) } ?: topMerchant

    val byCategory = summarizeTransactions(database, transactions).spentByCategory.entries
        .filter { (_, amount) -> amount > 0 }
        .sortedByDescending { (_, amount) -> amount }
    val topCategory = byCategory.firstOrNull()?.key
    val secondCategory = byCategory.getOrNull(1)?.key

    val months: List<YearMonth> = transactions.map { transaction -> transaction.month }.distinct().sorted()
    val latestMonth = months.lastOrNull()
    val previousMonth = if (months.size > 1) months[months.size - 2] else null

    val examples = mutableListOf<String>()
    if (hasText(topCategory)) examples.add("How much did I spend on $topCategory this year?")
    if (hasText(topMerchant) && previousMonth != null && latestMonth != null) {
        examples.add("$topMerchant in ${formatMonthName(previousMonth)} vs ${formatMonthName(latestMonth)}")
    }
    if (hasText(secondMerchant)) examples.add("When did I last go to $secondMerchant?")
    if (previousMonth != null) examples.add("Where did my money go in ${formatMonthName(previousMonth)}?")
    if (hasText(topCategory) && hasText(secondCategory)) examples.add("Did I spend more on $topCategory or $secondCategory?")
    if (hasText(topMerchant)) examples.add("How many times did I go to $topMerchant?")
    examples.add("What was my biggest purchase this year?")
    if (hasText(topCategory)) examples.add("Average spend on $topCategory per week")
    examples.add("How much can I spend?")
    examples.add("What subscriptions do I have?")
    examples.add("How much did I spend this month?")
    return examples
}

/**
 * Six example questions for this person, each one checked to be answerable with their data.
 * exampleQuestions(database, today) → ["How much did I spend on Dining Out this year?", "Campus Burrito in September vs October", …]
 *
 * @param today the day the questions are asked on (the website uses referenceDate(database))
 * @param catalog what the database contains that a question could name; build it once per database
 */
fun exampleQuestions(database: Database, today: LocalDate, catalog: AskCatalog = buildAskCatalog(database)): List<String> {
    val chosen = mutableListOf<String>()
    for (question in candidateExamples(database, today)) {
        if (answerQuestion(question, database, today, catalog = catalog) is AskAnswered) chosen.add(question)
        if (chosen.size == EXAMPLES_SHOWN) break
    }
    return chosen
}
