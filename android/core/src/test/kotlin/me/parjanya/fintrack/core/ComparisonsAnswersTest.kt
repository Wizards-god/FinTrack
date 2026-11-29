// Checks finance/Comparisons.kt against what the website's comparisons.js answers
// (web-answers/comparisons.json): which everyday thing an amount is compared with (every seed and offset
// that can be given), the typed-in prices, which categories are worth comparing, the window of days and
// the subjects of the sentences, on the demo and on made-up databases.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Comparison
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.ComparisonPick
import me.parjanya.fintrack.core.finance.ComparisonRow
import me.parjanya.fintrack.core.finance.DEFAULT_COMPARISONS
import me.parjanya.fintrack.core.finance.MAXIMUM_COUNT
import me.parjanya.fintrack.core.finance.MINIMUM_COUNT
import me.parjanya.fintrack.core.finance.comparisonFor
import me.parjanya.fintrack.core.finance.comparisonListFromRows
import me.parjanya.fintrack.core.finance.comparisonSubjects
import me.parjanya.fintrack.core.finance.comparisonWindow
import me.parjanya.fintrack.core.finance.isCompareCategory
import me.parjanya.fintrack.core.finance.parseComparisonRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonsAnswersTest {
    private val web = WebAnswers.load("comparisons.json")

    /** The lists of things to compare with, by name (null in the answers means the built-in list). */
    private val lists: Map<String, List<Comparison>> = web.list("lists").objects().associate { entry ->
        entry.text("name") to comparisonsListOf(entry)
    }

    /* ---------------------------------------------------------------------- */
    /* The built-in list and the limits                                       */
    /* ---------------------------------------------------------------------- */

    @Test
    fun `the built-in list and the limits are the same`() {
        val expected = web.list("defaultComparisons").objects()
        assertEquals(expected.size, DEFAULT_COMPARISONS.size)
        for ((index, entry) in expected.withIndex()) {
            assertEquals(entry.text("name"), DEFAULT_COMPARISONS[index].name)
            assertAmount("price of ${entry.text("name")}", entry.number("price"), DEFAULT_COMPARISONS[index].price)
        }
        assertEquals(web.whole("minimumCount"), MINIMUM_COUNT)
        assertEquals(web.whole("maximumCount"), MAXIMUM_COUNT)
    }

    /* ---------------------------------------------------------------------- */
    /* comparisonFor                                                          */
    /* ---------------------------------------------------------------------- */

    @Test
    fun `the comparison picked matches for every amount, list, seed and offset`() {
        var picksChecked = 0
        for (entry in web.list("amountsAndLists").objects()) {
            val comparisons = lists.getValue(entry.text("list"))
            val amount = entry.number("amount")
            val label = "${entry.text("list")} / $amount"

            comparisonsAssertPick("$label without options", entry.objOrNull("withoutOptions"), comparisonFor(amount, comparisons))

            for (seedEntry in entry.list("seeds").objects()) {
                val seed = seedEntry.text("seed")
                comparisonsAssertPick("$label / seed '$seed' without offset", seedEntry.objOrNull("withoutOffset"), comparisonFor(amount, comparisons, seed = seed))

                for (pick in seedEntry.list("picks").objects()) {
                    val offset = pick.whole("offset")
                    comparisonsAssertPick("$label / seed '$seed' / offset $offset", pick.objOrNull("result"), comparisonFor(amount, comparisons, seed, offset))
                    picksChecked++
                }

                // An offset that is not a whole number (1.5, NaN) counts as no offset on the website;
                // Kotlin's offset is a whole number, so the same answer is the one for offset 0.
                for (odd in seedEntry.list("oddOffsets").objects()) {
                    comparisonsAssertPick("$label / seed '$seed' / odd offset ${odd.text("offsetText")}", odd.objOrNull("result"), comparisonFor(amount, comparisons, seed, 0))
                }
            }
        }
        assertTrue("many picks should have been compared", picksChecked > 10000)
    }

    @Test
    fun `stepping the offset walks through the candidates the same way`() {
        for (walk in web.list("walks").objects()) {
            val comparisons = lists.getValue(walk.text("list"))
            val amount = walk.number("amount")
            val seed = walk.text("seed")
            for ((offset, expected) in walk.list("results").withIndex()) {
                val expectedPick = if (expected is kotlinx.serialization.json.JsonNull) null else (expected as JsonObject)
                comparisonsAssertPick("${walk.text("list")} / $amount / seed '$seed' / offset $offset", expectedPick, comparisonFor(amount, comparisons, seed, offset))
            }
        }
    }

    @Test
    fun `amounts that are not finite give nothing`() {
        for (entry in web.list("specialAmounts").objects()) {
            val amount = when (entry.text("text")) {
                "Infinity" -> Double.POSITIVE_INFINITY
                "-Infinity" -> Double.NEGATIVE_INFINITY
                else -> Double.NaN
            }
            comparisonsAssertPick(entry.text("text"), entry.objOrNull("result"), comparisonFor(amount, DEFAULT_COMPARISONS, seed = "Dining Out"))
        }
    }

    @Test
    fun `a list the website skips junk in gives the same answers as the clean list`() {
        // Kotlin's types cannot hold a missing name or a price written as text, so the junk is replaced by what the website made of it.
        for (case in web.list("junk").objects()) {
            val clean = case.list("clean").objects().map { entry -> Comparison(entry.text("name"), entry.number("price")) }
            for (run in case.list("runs").objects()) {
                val label = "${case.text("description")} / ${run.number("amount")} / seed '${run.text("seed")}'"
                comparisonsAssertPick(label, run.objOrNull("result"), comparisonFor(run.number("amount"), clean, seed = run.text("seed")))
            }
        }
    }

    @Test
    fun `the answers reach every branch of the pick`() {
        // A guard on the test data: if the lists stopped reaching a branch, the comparison would prove less.
        val results = web.list("amountsAndLists").objects().flatMap { entry -> entry.list("seeds").objects().flatMap { seed -> seed.list("picks").objects() } }
        assertTrue("some picks find nothing", results.any { it.objOrNull("result") == null })
        assertTrue("some picks find something", results.any { it.objOrNull("result") != null })
        val counts = results.mapNotNull { it.objOrNull("result")?.whole("count") }
        assertTrue("a count of exactly the minimum", counts.contains(MINIMUM_COUNT))
        assertTrue("a count of exactly the maximum", counts.contains(MAXIMUM_COUNT))
        assertTrue("a count above the preferred maximum", counts.any { it > 30 })
    }

    /* ---------------------------------------------------------------------- */
    /* Typed-in prices                                                        */
    /* ---------------------------------------------------------------------- */

    @Test
    fun `rows of the sheet are read the same way`() {
        val rows = web.list("rows").objects()
        assertTrue(rows.size > 50)
        for (entry in rows) {
            val nameText = entry.textOrNull("nameText")
            val priceText = entry.textOrNull("priceText")
            val label = "row (${nameText?.let(::comparisonsVisible)}, ${priceText?.let(::comparisonsVisible)})"
            val expected = entry.obj("result")

            val row = parseComparisonRow(nameText, priceText)
            assertEquals("$label isBlank", expected.flag("isBlank"), row.isBlank)
            assertEquals("$label nameIsValid", expected.flag("nameIsValid"), row.nameIsValid)
            assertEquals("$label priceIsValid", expected.flag("priceIsValid"), row.priceIsValid)
            assertEquals("$label name", expected.text("name"), row.name)
            val expectedPrice = expected.numberOrNull("price")
            if (expectedPrice == null) assertNull("$label price", row.price) else assertAmount("$label price", expectedPrice, row.price ?: Double.NaN)
        }
    }

    @Test
    fun `the rows make the same list to save`() {
        for (entry in web.list("rowLists").objects()) {
            val label = entry.text("name")
            val rows = entry.list("rows").objects().map { row ->
                ComparisonRow(isBlank = false, nameIsValid = true, priceIsValid = true, name = row.text("name"), price = row.numberOrNull("price"))
            }
            val list = comparisonListFromRows(rows)

            val expected = entry["result"]
            if (expected is kotlinx.serialization.json.JsonNull) {
                assertNull("$label should use the built-in list", list)
                continue
            }
            assertNotNull("$label should make a list", list)
            val expectedItems = (expected as kotlinx.serialization.json.JsonArray).objects()
            assertEquals("$label names", expectedItems.map { it.text("name") }, list!!.map { it.name })
            for ((index, expectedItem) in expectedItems.withIndex()) {
                assertAmount("$label price of ${list[index].name}", expectedItem.number("price"), list[index].price)
            }
        }
    }

    /* ---------------------------------------------------------------------- */
    /* What is worth comparing                                                */
    /* ---------------------------------------------------------------------- */

    @Test
    fun `the choice categories are the same`() {
        val categories = web.list("categories").objects()
        assertTrue(categories.size > 100)
        for (entry in categories) {
            val name = entry.text("categoryName")
            val group = entry.text("group")
            assertEquals("isCompareCategory('$name', '$group')", entry.flag("result"), isCompareCategory(name, group))
        }
    }

    @Test
    fun `the window of days is the same`() {
        var windowsChecked = 0
        for (dataset in web.list("windows").objects()) {
            val database = comparisonsDatabaseOf(dataset)
            for (run in dataset.list("runs").objects()) {
                val today = localDateOf(run.text("today"))
                val label = "${dataset.text("name")} / window on $today"
                val window = comparisonWindow(database, today)

                val expected = run.objOrNull("result")
                if (expected == null) {
                    assertNull("$label should be none", window)
                } else {
                    assertNotNull("$label should be there", window)
                    assertEquals("$label from", expected.text("from"), window!!.from.toString())
                    assertEquals("$label to", expected.text("to"), window.to.toString())
                    assertEquals("$label label", expected.text("label"), window.label)
                    windowsChecked++
                }
            }
        }
        assertTrue("many windows should have been compared", windowsChecked > 100)
    }

    @Test
    fun `the subjects are the same`() {
        var subjectListsChecked = 0
        var subjectsChecked = 0
        for (dataset in web.list("subjects").objects()) {
            val database = comparisonsDatabaseOf(dataset)
            for (run in dataset.list("runs").objects()) {
                val today = localDateOf(run.text("today"))
                val limit = run.numberOrNull("limit")?.toInt()
                val label = "${dataset.text("name")} / subjects on $today / limit $limit"

                val found = if (limit == null) comparisonSubjects(database, today) else comparisonSubjects(database, today, limit)
                val expected = run.obj("result")
                assertEquals("$label windowLabel", expected.text("windowLabel"), found.windowLabel)

                val expectedSubjects = expected.list("subjects").objects()
                assertEquals("$label subject names", expectedSubjects.map { it.text("name") }, found.subjects.map { it.name })
                for ((index, expectedSubject) in expectedSubjects.withIndex()) {
                    val subject = found.subjects[index]
                    assertEquals("$label label", expectedSubject.text("label"), subject.label)
                    assertAmount("$label ${subject.name} amount", expectedSubject.number("amount"), subject.amount)
                    assertEquals("$label ${subject.name} kind", expectedSubject.text("kind"), subject.kind.name.lowercase())
                    assertEquals("$label ${subject.name} href", expectedSubject.text("href"), subject.href)
                    subjectsChecked++
                }
                subjectListsChecked++
            }
        }
        assertTrue("many subject lists should have been compared", subjectListsChecked > 300)
        assertTrue("many subjects should have been compared", subjectsChecked > 200)
    }

    @Test
    fun `the subjects reach the ways a subject is chosen`() {
        val subjects = web.list("subjects").objects()
            .flatMap { dataset -> dataset.list("runs").objects() }
            .flatMap { run -> run.obj("result").list("subjects").objects() }
        assertTrue("category subjects", subjects.any { it.text("kind") == "category" })
        assertTrue("merchant subjects", subjects.any { it.text("kind") == "merchant" })
        assertTrue("a merchant limited to a category", subjects.any { it.text("href").startsWith("/activity?cat=") && it.text("kind") == "merchant" })
        assertTrue("a link with an escaped name", subjects.any { it.text("href").contains("%C3%9C") })
    }
}

/** The things to compare with in one of the lists of the answers; a list that is null is the built-in one. */
private fun comparisonsListOf(entry: JsonObject): List<Comparison> {
    if (entry["list"] is kotlinx.serialization.json.JsonNull) return DEFAULT_COMPARISONS
    return entry.list("list").objects().map { item -> Comparison(item.text("name"), item.number("price")) }
}

/** Checks a pick against the website's: nothing, or the same count, name and price. */
private fun comparisonsAssertPick(label: String, expected: JsonObject?, actual: ComparisonPick?) {
    if (expected == null) {
        assertNull("$label should find nothing", actual)
        return
    }
    assertNotNull("$label should find something", actual)
    assertEquals("$label count", expected.whole("count"), actual!!.count)
    assertEquals("$label name", expected.text("name"), actual.name)
    assertAmount("$label price", expected.number("price"), actual.price)
}

/** Text with its unusual characters written out, for a failure message. */
private fun comparisonsVisible(text: String): String {
    val written = StringBuilder()
    for (character in text) {
        if (character.code in 33..126) written.append(character) else written.append("\\u").append(character.code.toString(16).padStart(4, '0'))
    }
    return written.toString()
}

/** The database a dataset in comparisons.json was worked out on: the demo, a "drive" one or a "made-up" one. */
private fun comparisonsDatabaseOf(dataset: JsonObject): Database {
    return when (dataset.text("kind")) {
        "made-up" -> MadeUpDatabase(dataset.obj("input")).database
        else -> databaseOfDataset(dataset)
    }
}
