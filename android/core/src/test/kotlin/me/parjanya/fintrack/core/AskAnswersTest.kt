// Checks "Ask your money" against what the website's own ask.js answers for the same questions:
// web-answers/ask.json (the demo and made-up databases, thousands of questions about periods, weekdays, merchants,
// categories, comparisons, counts, averages, budgets and nonsense, plus the example questions).
//
// Every field of every answer is compared. A difference is reported with the question, the database and the day it
// was asked on, and all the differences found are listed together (up to a limit), so one run shows the pattern.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.ask.AskAnswer
import me.parjanya.fintrack.core.finance.ask.AskAnswered
import me.parjanya.fintrack.core.finance.ask.AskCatalog
import me.parjanya.fintrack.core.finance.ask.AskIssue
import me.parjanya.fintrack.core.finance.ask.AskNoData
import me.parjanya.fintrack.core.finance.ask.AskSuggestion
import me.parjanya.fintrack.core.finance.ask.answerQuestion
import me.parjanya.fintrack.core.finance.ask.buildAskCatalog
import me.parjanya.fintrack.core.finance.ask.exampleQuestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class AskAnswersTest {
    private val web = WebAnswers.load("ask.json")

    /** The budget sets the questions were asked with, by name. */
    private val budgetSets: Map<String, Budgets> = web.list("budgetSets").objects().associate { set ->
        set.text("name") to budgetsOf(set.obj("budgets"))
    }

    /** One database the questions were asked of, with what is needed to ask the Kotlin the same things. */
    private class AskedDatabase(val name: String, val database: Database, val catalog: AskCatalog, val expected: JsonObject)

    private val askedDatabases: List<AskedDatabase> by lazy {
        web.list("datasets").objects().map { dataset ->
            val input = dataset.objOrNull("input")
            val database = if (input == null) DemoDatabase.database else MadeUpDatabase(input).database
            AskedDatabase(dataset.text("name"), database, buildAskCatalog(database), dataset)
        }
    }

    @Test
    fun `the website asked a good many questions of every kind of database`() {
        assertTrue("several databases", askedDatabases.size >= 5)
        val statuses = askedDatabases.flatMap { asked -> asked.expected.list("answers").objects().map { it.obj("result").text("status") } }.toSet()
        assertEquals(setOf("answered", "no-match", "not-understood", "no-data"), statuses)
        assertTrue("thousands of questions", askedDatabases.sumOf { asked -> asked.expected.list("answers").size } > 5000)
    }

    @Test
    fun `every answer matches field by field`() {
        val mismatches = Mismatches()
        for (asked in askedDatabases) {
            for (expected in asked.expected.list("answers").objects()) {
                val text = expected.text("text")
                val today = LocalDate.parse(expected.text("today"))
                val budgetSetName = expected.textOrNull("budgetSet")
                val budgets = budgetSetName?.let { name -> budgetSets.getValue(name) }
                val question = "${asked.name} / \"$text\" / today $today" + (budgetSetName?.let { " / budgets \"$it\"" } ?: "")

                val actual = try {
                    answerQuestion(text, asked.database, today, budgets, asked.catalog)
                } catch (problem: Throwable) {
                    mismatches.add("$question: the Kotlin threw $problem")
                    continue
                }
                compareAnswer(question, expected.obj("result"), actual, mismatches)
            }
        }
        mismatches.failIfAny()
    }

    @Test
    fun `the example questions match`() {
        val mismatches = Mismatches()
        for (asked in askedDatabases) {
            for (expected in asked.expected.list("examples").objects()) {
                val today = LocalDate.parse(expected.text("today"))
                val actual = exampleQuestions(asked.database, today, asked.catalog)
                val where = "${asked.name} / examples on $today"
                if (expected.list("questions").texts() != actual) {
                    mismatches.add("$where: expected ${expected.list("questions").texts()} but got $actual")
                }
            }
        }
        mismatches.failIfAny()
    }

    @Test
    fun `every example question is answerable`() {
        for (asked in askedDatabases) {
            val today = LocalDate.parse(asked.expected.text("today"))
            for (example in exampleQuestions(asked.database, today, asked.catalog)) {
                val answer = answerQuestion(example, asked.database, today, null, asked.catalog)
                assertEquals("${asked.name} / example \"$example\"", "answered", answer.status)
            }
        }
    }

    /* ---------- comparing one answer ---------- */

    /** Compares every field of one answer; each difference is added to `mismatches`, named by the question. */
    private fun compareAnswer(question: String, expected: JsonObject, actual: AskAnswer, mismatches: Mismatches) {
        val expectedStatus = expected.text("status")
        if (expectedStatus != actual.status) {
            mismatches.add("$question: status expected $expectedStatus but got ${actual.status} (${describe(actual)})")
            return
        }
        when (actual) {
            is AskAnswered -> compareAnswered(question, expected, actual, mismatches)
            is AskIssue -> {
                mismatches.check("$question: message", expected.text("message"), actual.message)
                compareSuggestions(question, expected, actual.suggestions, mismatches)
            }
            is AskNoData -> mismatches.check("$question: message", expected.text("message"), actual.message)
        }
    }

    private fun compareAnswered(question: String, expected: JsonObject, actual: AskAnswered, mismatches: Mismatches) {
        mismatches.check("$question: intent", expected.text("intent"), actual.intent.wireName)
        mismatches.check("$question: headline", expected.text("headline"), actual.headline)
        mismatches.check("$question: understood", expected.list("understood").texts(), actual.understood)
        mismatches.check("$question: matchCount", expected.whole("matchCount"), actual.matchCount)
        mismatches.check("$question: transactionIds", expected.list("transactionIds").texts(), actual.transactionIds)
        mismatches.check("$question: activityHref", expected.textOrNull("activityHref"), actual.activityHref)
        mismatches.check("$question: note", expected.text("note"), actual.note)

        val expectedRows = expected.list("rows").objects()
        mismatches.check("$question: row count", expectedRows.size, actual.rows.size)
        for ((index, expectedRow) in expectedRows.withIndex()) {
            val actualRow = actual.rows.getOrNull(index) ?: break
            mismatches.check("$question: row $index label", expectedRow.text("label"), actualRow.label)
            mismatches.check("$question: row $index value", expectedRow.text("value"), actualRow.value)
            mismatches.check("$question: row $index href", expectedRow.textOrNull("href"), actualRow.href)
        }
    }

    private fun compareSuggestions(question: String, expected: JsonObject, actual: List<AskSuggestion>, mismatches: Mismatches) {
        val expectedSuggestions = expected.list("suggestions").objects()
        mismatches.check("$question: suggestion labels", expectedSuggestions.map { it.text("label") }, actual.map { it.label })
        mismatches.check("$question: suggestion questions", expectedSuggestions.map { it.text("question") }, actual.map { it.question })
    }

    /** A short description of an answer, for the message when the statuses differ. */
    private fun describe(answer: AskAnswer): String {
        return when (answer) {
            is AskAnswered -> answer.headline
            is AskIssue -> answer.message
            is AskNoData -> answer.message
        }
    }

    /** Collects the differences found, so one run lists many of them instead of stopping at the first. */
    private class Mismatches {
        private val found = mutableListOf<String>()
        private var total = 0

        fun add(message: String) {
            total++
            if (found.size < MOST_REPORTED) found.add(message)
        }

        /** Records a difference when the two values are not equal. */
        fun check(what: String, expected: Any?, actual: Any?) {
            if (expected != actual) add("$what: expected <$expected> but got <$actual>")
        }

        fun failIfAny() {
            if (total == 0) return
            fail("$total differences from the website. The first ${found.size}:\n" + found.joinToString("\n"))
        }

        private companion object {
            const val MOST_REPORTED = 40
        }
    }
}
