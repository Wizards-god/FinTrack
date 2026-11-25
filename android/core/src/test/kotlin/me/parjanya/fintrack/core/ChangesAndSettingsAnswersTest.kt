// Checks edits made in the app against the website's own code: pending changes laid over the data,
// the change files' names and text (data/Changes.kt against public/js/data/changes.js), and settings
// changes replayed in turn (data/SettingsChanges.kt against public/js/data/settings.js).
// The answers are web-answers/changes-and-settings.json.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Comparison
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.TransactionForFile
import me.parjanya.fintrack.core.data.applySettingsChange
import me.parjanya.fintrack.core.data.changeFileName
import me.parjanya.fintrack.core.data.changeFileText
import me.parjanya.fintrack.core.data.changeFromJson
import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.data.readRawDatabase
import me.parjanya.fintrack.core.data.setComparisonsChange
import me.parjanya.fintrack.core.data.withPendingChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId

class ChangesAndSettingsAnswersTest {
    private val web = WebAnswers.load("changes-and-settings.json")

    /** The demo's raw database: the files as the nightly sync wrote them, before any change is applied. */
    private val raw = readRawDatabase(DataSource.DEMO, fetchedAt = "2026-10-16T08:00:00Z") { fileName ->
        File(DemoDatabase.folder, fileName).takeIf { file -> file.isFile }?.readText(Charsets.UTF_8)
    }

    /** The pending changes as the export script wrote them. */
    private val pendingChanges: List<PendingChange> = web.list("pendingChanges").objects().map { pending ->
        PendingChange(
            change = changeFromJson(pending.getValue("change"))!!,
            fileId = pending.textOrNull("fileId").orEmpty(),
            localId = pending.textOrNull("localId").orEmpty(),
            unsent = pending.flag("unsent"),
            createdTime = pending.textOrNull("createdTime").orEmpty(),
        )
    }

    @Test
    fun `pending changes are laid over the data the same way`() {
        val result = withPendingChanges(raw.transactions, raw.meta.categories, pendingChanges)
        val byId = result.transactions.associateBy { transaction -> transaction.id }
        val expectedIds = mutableSetOf<String>()

        for (expected in web.list("changedTransactions").objects()) {
            val id = expected.text("id")
            expectedIds.add(id)
            val transaction = byId.getValue(id)
            assertEquals("$id category", expected.text("cat"), transaction.cat)
            assertEquals("$id kind", expected.text("kind"), transaction.kind)
            assertEquals("$id note", expected.text("note"), transaction.note)
            assertEquals("$id flag", expected.flag("hasFlag"), transaction.flag != null)
            assertEquals("$id sorted by", expected.text("by"), transaction.by)

            val expectedPending = expected.list("pending").objects()
            val pendingOnIt = result.pendingByTransaction[id].orEmpty()
            assertEquals("$id pending count", expectedPending.size, pendingOnIt.size)
            for ((index, expectedEntry) in expectedPending.withIndex()) {
                assertEquals("$id pending $index id", expectedEntry.text("changeId"), pendingOnIt[index].changeId)
                assertEquals("$id pending $index unsent", expectedEntry.flag("unsent"), pendingOnIt[index].unsent)
                assertEquals("$id pending $index describe", expectedEntry.text("describe"), pendingOnIt[index].describe)
            }
        }

        // Nothing the website left alone was touched here.
        val originalById = raw.transactions.associateBy { transaction -> transaction.id }
        for (transaction in result.transactions) {
            if (transaction.id in expectedIds) continue
            assertEquals("${transaction.id} should be unchanged", originalById.getValue(transaction.id), transaction)
            assertTrue("${transaction.id} should have no pending changes", result.pendingByTransaction[transaction.id].isNullOrEmpty())
        }
    }

    @Test
    fun `the Review list of pending changes matches`() {
        val result = withPendingChanges(raw.transactions, raw.meta.categories, pendingChanges)
        val expectedList = web.list("pendingChangeList").objects()
        assertEquals(expectedList.map { it.text("changeId") }, result.pendingChangeList.map { it.changeId })
        for ((index, expected) in expectedList.withIndex()) {
            val entry = result.pendingChangeList[index]
            assertEquals("entry $index unsent", expected.flag("unsent"), entry.unsent)
            assertEquals("entry $index madeAt", expected.text("madeAt"), entry.madeAt)
            val expectedLines = expected.list("lines").objects()
            assertEquals("entry $index lines", expectedLines.map { line -> listOf(line.text("transactionId"), line.text("merchant"), line.text("describe")) },
                entry.lines.map { line -> listOf(line.transactionId, line.merchant, line.describe) })
        }
    }

    @Test
    fun `change files are named and written the same way`() {
        val rawById = raw.transactions.associateBy { transaction -> transaction.id }
        val findTransaction = { id: String ->
            rawById[id]?.let { transaction -> parseDateOrNull(transaction.date)?.let { day -> TransactionForFile(day, transaction.merchant, transaction.amt) } }
        }
        for (expected in web.list("files").objects()) {
            val change = changeFromJson(expected.getValue("change"))!!
            assertEquals("file name for ${change.madeAt}", expected.text("name"), changeFileName(change, findTransaction))
            // The website writes "at 2:03 pm" in this computer's time zone, and so does this.
            assertEquals("file text for ${change.madeAt}", expected.text("text"), changeFileText(change, findTransaction, ZoneId.systemDefault()))
        }
    }

    @Test
    fun `settings changes replay the same way`() {
        val states = web.list("settingsStates").objects()
        var settings = cleanSettings(states.first().getValue("settings"))
        assertSettings("the starting settings", states.first().obj("settings"), settings)

        for (state in states.drop(1)) {
            val change = state.getValue("change").jsonObject
            settings = applySettingsChange(settings, change)
            assertSettings("after ${change["type"]?.jsonPrimitive?.content}", state.obj("settings"), settings)
        }
    }

    private fun assertSettings(label: String, expected: JsonObject, settings: AppSettings) {
        val budgets = expected.obj("budgets")
        assertEquals("$label: total budget", budgets.numberOrNull("total"), settings.budgets.total)
        assertAmountsByKey("$label: category budgets", budgets.obj("categories").entries.map { (name, limit) -> name to limit.jsonPrimitive.content.toDouble() },
            settings.budgets.categories)
        assertEquals("$label: dismissed", expected.list("dismissed").texts(), settings.dismissed)
        assertEquals("$label: saved searches", expected.list("savedSearches").objects().map { it.text("name") to it.text("query") },
            settings.savedSearches.map { saved -> saved.name to saved.query })

        val marks = expected.obj("subscriptionMarks")
        assertEquals("$label: subscription keys", marks.keys.toList(), settings.subscriptionMarks.keys.toList())
        for ((key, mark) in marks) {
            val actual = settings.subscriptionMarks.getValue(key)
            val expectedMark = mark.jsonObject
            assertEquals("$label: $key status", expectedMark.text("status"), actual.status.wireName)
            assertEquals("$label: $key at", expectedMark.text("at"), actual.at)
            assertEquals("$label: $key merchant", expectedMark.text("merchant"), actual.merchant)
            assertAmount("$label: $key yearly cost", expectedMark.number("yearlyCost"), actual.yearlyCost)
            assertAmount("$label: $key price", expectedMark.number("price"), actual.price)
        }

        val comparisons = expected["comparisons"]
        if (comparisons == null || comparisons !is kotlinx.serialization.json.JsonArray) {
            assertEquals("$label: comparisons", null, settings.comparisons)
        } else {
            assertEquals("$label: comparisons", comparisons.jsonArray.map { it.jsonObject.text("name") to it.jsonObject.number("price") },
                settings.comparisons?.map { comparison -> comparison.name to comparison.price })
        }
    }
}

/** The settings-change makers write what applySettingsChange reads back (the website's change shapes). */
class SettingsChangeMakersTest {
    @Test
    fun `a comparisons change round-trips, and null goes back to the built-in list`() {
        val list = listOf(Comparison("flights home", 1100.0), Comparison("movie tickets", 15.5))
        val changed = applySettingsChange(AppSettings(), setComparisonsChange(list))
        assertEquals(list, changed.comparisons)
        assertEquals(null, applySettingsChange(changed, setComparisonsChange(null)).comparisons)
    }
}
