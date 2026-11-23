// Checks that the Activity search language reads and matches exactly like the website's
// public/js/data/search-query.js: web-answers/search-query.json.
//
// For every query: the terms it is read into, the problems it reports, the transactions it finds and
// the name describeSearch gives it. Run on the demo database and on a small made-up one (written
// into the answers) that has what the demo lacks.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.SearchField
import me.parjanya.fintrack.core.data.SearchTerm
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.data.describeSearch
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SearchQueryAnswersTest {
    private val web = WebAnswers.load("search-query.json")

    /** The made-up database the section file built, rebuilt here from the raw files it wrote down. */
    private val madeUpDatabase: Database by lazy {
        val madeUp = web.obj("madeUp")
        val meta = DatabaseJson.decodeFromJsonElement<RawMeta>(madeUp.obj("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement<List<RawTransaction>>(madeUp.list("txns"))
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile("", transactions)), DataSource.DEMO, "2027-01-02T09:00:00Z")
        buildDatabase(raw)
    }

    @Test
    fun `queries on the demo database read and match the same way`() {
        val cases = web.obj("demo").list("cases").objects()
        assertTrue("at least 60 queries", cases.size >= 60)
        checkCases(cases, DemoDatabase.database)
    }

    @Test
    fun `queries on the made-up database read and match the same way`() {
        val cases = web.obj("madeUp").list("cases").objects()
        assertTrue("at least 60 queries", cases.size >= 60)
        checkCases(cases, madeUpDatabase)
    }

    @Test
    fun `the made-up database is ordered like the website's`() {
        val expected = web.obj("madeUp").list("transactionIdsNewestFirst").texts()
        assertEquals(expected, madeUpDatabase.transactions.map { it.id })
    }

    @Test
    fun `the queries cover every kind of term and every kind of problem`() {
        val allCases = web.obj("demo").list("cases").objects()
        val fieldsSeen = allCases.flatMap { case -> case.list("terms").objects().map { it.text("field") } }.toSet()
        assertEquals(SearchField.entries.map { it.wireName }.toSet(), fieldsSeen)

        val problemsSeen = allCases.flatMap { case -> case.list("problems").texts() }
        assertTrue(problemsSeen.any { it.contains("isn’t a search filter") })
        assertTrue(problemsSeen.any { it.contains("needs something after it") })
        assertTrue(problemsSeen.any { it.contains("don’t overlap") })
    }

    /** Runs every query in the answers against one database. */
    private fun checkCases(cases: List<JsonObject>, database: Database) {
        for (expected in cases) {
            val query = expected.text("query")
            val what = "query \"${query.replace("\n", "\\n")}\""

            val parsed = parseSearch(query)
            assertEquals("$what: problems", expected.list("problems").texts(), parsed.problems)
            assertEquals("$what: usesDates", expected.flag("usesDates"), parsed.usesDates)

            val expectedTerms = expected.list("terms").objects()
            assertEquals("$what: number of terms", expectedTerms.size, parsed.terms.size)
            for ((index, expectedTerm) in expectedTerms.withIndex()) {
                checkTerm("$what, term ${index + 1}", expectedTerm, parsed.terms[index])
            }

            val foundIds = database.transactions
                .filter { transaction -> matchesSearch(transaction, parsed, database) }
                .map { transaction -> transaction.id }
            assertEquals("$what: matching transactions", expected.list("matchingIds").texts(), foundIds)

            assertEquals("$what: describeSearch", expected.text("description"), describeSearch(parsed))
        }
    }

    /** Compares one term, field by field. Only the details its field uses are compared; the website leaves the others off. */
    private fun checkTerm(what: String, expected: JsonObject, actual: SearchTerm) {
        assertEquals("$what: field", expected.text("field"), actual.field.wireName)
        assertEquals("$what: operator", expected.text("operator"), actual.operator)
        assertEquals("$what: negated", expected.flag("negated"), actual.negated)
        assertEquals("$what: label", expected.text("label"), actual.label)

        when (actual.field) {
            SearchField.TEXT, SearchField.CATEGORY, SearchField.MERCHANT, SearchField.ACCOUNT ->
                assertEquals("$what: value", expected.text("value"), actual.value)

            SearchField.AMOUNT -> {
                assertAmount("$what: minimumCents", expected.number("minimumCents"), actual.minimumCents)
                // The website's Infinity is written as null in JSON.
                val expectedMaximum = expected.numberOrNull("maximumCents") ?: Double.POSITIVE_INFINITY
                assertEquals("$what: maximumCents", expectedMaximum, actual.maximumCents, CENT_TOLERANCE)
            }

            SearchField.TYPE ->
                assertEquals("$what: kinds", expected.list("kinds").texts().map { Kind.fromWireName(it) }, actual.kinds)

            SearchField.IS, SearchField.HAS -> {
                assertEquals("$what: condition", expected.text("condition"), actual.condition)
                assertEquals("$what: negatedLabel", expected.textOrNull("negatedLabel"), actual.negatedLabel)
            }

            SearchField.DATE -> {
                // The website writes "no limit" as an empty text.
                assertEquals("$what: from", expected.text("from").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), actual.from)
                assertEquals("$what: to", expected.text("to").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), actual.to)
            }

            SearchField.WEEKDAY -> assertEquals("$what: weekday", expected.whole("weekday"), actual.weekday)
        }
    }
}
