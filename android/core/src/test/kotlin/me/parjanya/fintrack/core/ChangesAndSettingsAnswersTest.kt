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
import me.parjanya.fintrack.core.data.Change
import me.parjanya.fintrack.core.data.Comparison
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.TransactionForFile
import me.parjanya.fintrack.core.data.allowedCategoryKinds
import me.parjanya.fintrack.core.data.applySettingsChange
import me.parjanya.fintrack.core.data.changeFileName
import me.parjanya.fintrack.core.data.changeFileText
import me.parjanya.fintrack.core.data.changeFromJson
import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.extraSettingsFields
import me.parjanya.fintrack.core.data.mergeSettings
import me.parjanya.fintrack.core.data.setHousingRegularChange
import me.parjanya.fintrack.core.data.settingsToJson
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.data.problemWith
import me.parjanya.fintrack.core.data.readRawDatabase
import me.parjanya.fintrack.core.data.setComparisonsChange
import me.parjanya.fintrack.core.data.withPendingChanges
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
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
            assertEquals("$id was", expected.text("was"), transaction.was)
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
    fun `one-time moves are applied, refused and undone the same way`() {
        val changed = web.list("changedTransactions").objects()
        // The answers must reach the one-time rules: into One-time (with a "was"), out of it, and money in.
        assertTrue("a purchase moved into One-time", changed.any { it.text("kind") == "one_off" && it.text("was").isNotEmpty() })
        assertTrue("money in moved into One-time too", changed.count { it.text("kind") == "one_off" } >= 2)
        assertTrue("a one-time purchase moved back to spending", changed.any { it.text("kind") == "spend" && it.text("was").isEmpty() && it.text("cat") != "One-time" })
    }

    @Test
    fun `which kinds of category a transaction may be moved to match`() {
        for (expected in web.list("allowedKinds").objects()) {
            val kind = Kind.fromWireName(expected.text("kind"))
            val label = "${expected.text("kind")} amt ${expected.number("amt")} split ${expected.flag("hasSplit")}"
            val allowed = allowedCategoryKinds(kind, expected.number("amt"), expected.flag("hasSplit"))
            assertEquals(label, expected.list("allowed").texts(), allowed.map { it.wireName })
        }
    }

    @Test
    fun `a category change the transaction can't make is refused before it is saved`() {
        val database = DemoDatabase.database
        val oneTimePurchase = database.transactions.first { it.kind == Kind.ONE_OFF }
        val spendCategory = database.categories.values.first { it.kind == Kind.SPEND }.name

        // Moving a one-time purchase back to spending is fine; to Family Support it is not.
        assertEquals("", problemWith(Change("", listOf(Edit.category(oneTimePurchase.id, spendCategory))), database))
        assertEquals(
            "That purchase can't be moved to that category.",
            problemWith(Change("", listOf(Edit.category(oneTimePurchase.id, "Family Support"))), database),
        )
        // A split can't be moved at all.
        val split = database.transactions.firstOrNull { it.split != null }
        if (split != null) {
            assertEquals(
                "That purchase can't be moved to that category.",
                problemWith(Change("", listOf(Edit.category(split.id, ONE_TIME_CATEGORY))), database),
            )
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

    @Test
    fun `the housing switch is cleaned and merged the same way`() {
        for (entry in web.list("cleanedFiles").objects()) {
            val cleaned = cleanSettings(entry.getValue("found"))
            assertEquals("cleaned ${entry.getValue("found")}", entry.obj("cleaned")["housingIsRegular"]?.jsonPrimitive?.content, cleaned.housingIsRegular?.toString())
        }
        for (entry in web.list("merges").objects()) {
            val merged = mergeSettings(cleanSettings(entry.getValue("older")), cleanSettings(entry.getValue("newer")))
            val where = "merge of ${entry.getValue("older")} and ${entry.getValue("newer")}"
            assertEquals(where, entry.obj("merged")["housingIsRegular"]?.jsonPrimitive?.content, merged.housingIsRegular?.toString())
            assertEquals("$where: budgets", entry.obj("merged").obj("budgets").numberOrNull("total"), merged.budgets.total)
        }
    }

    private fun assertSettings(label: String, expected: JsonObject, settings: AppSettings) {
        assertEquals("$label: housing switch", expected["housingIsRegular"]?.jsonPrimitive?.content == "true", settings.countsHousingAsRegular)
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
    fun `the housing switch change round-trips and is written to the file only once it is said`() {
        val counted = applySettingsChange(AppSettings(housingIsRegular = false), setHousingRegularChange(true))
        assertEquals(true, counted.housingIsRegular)
        assertEquals(false, applySettingsChange(counted, setHousingRegularChange(false)).housingIsRegular)

        val withSwitch = settingsToJson(counted, updated = "now", extraFields = mapOf("fromANewerApp" to JsonPrimitive(1)))
        assertEquals("true", withSwitch["housingIsRegular"]?.jsonPrimitive?.content)
        assertEquals("1", withSwitch["fromANewerApp"]?.jsonPrimitive?.content)
        assertEquals(null, settingsToJson(AppSettings(), updated = "now")["housingIsRegular"])
        // The switch is a known field, so it isn't written twice as an "extra" one.
        assertEquals(emptyMap<String, kotlinx.serialization.json.JsonElement>(), extraSettingsFields(withSwitch).filterKeys { it == "housingIsRegular" })
    }

    @Test
    fun `a comparisons change round-trips, and null goes back to the built-in list`() {
        val list = listOf(Comparison("flights home", 1100.0), Comparison("movie tickets", 15.5))
        val changed = applySettingsChange(AppSettings(), setComparisonsChange(list))
        assertEquals(list, changed.comparisons)
        assertEquals(null, applySettingsChange(changed, setComparisonsChange(null)).comparisons)
    }
}
