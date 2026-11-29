// Checks the "Couldn't apply" logic against the website's own (web-answers/failed-edits.json): which of the
// nightly sync's refusals are shown, the reason and title each carries and whether it can be redone, and
// the titles given to the changes and notes the phone sends. Also that the demo's example refusal shows.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.FailedKind
import me.parjanya.fintrack.core.data.ProcessedFile
import me.parjanya.fintrack.core.data.SENT_KIND_CHANGE
import me.parjanya.fintrack.core.data.SentItem
import me.parjanya.fintrack.core.data.TransactionForFile
import me.parjanya.fintrack.core.data.changeFromJson
import me.parjanya.fintrack.core.data.failedEdits
import me.parjanya.fintrack.core.data.titleOfChange
import me.parjanya.fintrack.core.data.titleOfNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FailedEditsAnswersTest {
    private val web = WebAnswers.load("failed-edits.json")

    private val database = DemoDatabase.database.copy(
        lastSyncAt = web.text("lastSyncAt"),
        processed = web.list("processed").objects().map { entry ->
            ProcessedFile(
                fileId = entry.text("file"),
                name = entry.text("name"),
                type = entry.text("type"),
                at = entry.text("at"),
                result = entry.text("result"),
            )
        },
    )

    private val remembered = web.list("remembered").objects().map { item ->
        SentItem(
            fileId = item.text("fileId"),
            kind = item.text("kind"),
            title = item.text("title"),
            change = item.objOrNull("change"),
            text = item.textOrNull("text").orEmpty(),
        )
    }

    private val dismissed = web.list("dismissed").texts().toSet()

    private val transactions: Map<String, TransactionForFile> = web.list("transactions").objects().associate { transaction ->
        transaction.text("id") to TransactionForFile(LocalDate.parse(transaction.text("date")), transaction.text("merchant"), 0.0)
    }

    @Test
    fun `the same refusals are shown, with the same words`() {
        val expected = web.list("shown").objects().associateBy { item -> item.text("fileId") }
        val actual = failedEdits(database, remembered, dismissed)

        assertEquals("which refusals", expected.keys, actual.map { item -> item.fileId }.toSet())
        for (item in actual) {
            val answer = expected.getValue(item.fileId)
            val name = item.fileId
            assertEquals("$name: title", answer.text("title"), item.title)
            assertEquals("$name: reason", answer.text("reason"), item.reason)
            assertEquals("$name: kind", answer.text("kind"), item.kind.name.lowercase())
            assertEquals("$name: can be redone as a change", answer.flag("hasChange"), item.change != null)
            assertEquals("$name: note text", answer.text("text"), item.text)
        }
    }

    @Test
    fun `the newest refusal comes first`() {
        val times = failedEdits(database, remembered, dismissed).map { item -> item.at }
        assertEquals(times.sortedDescending(), times)
    }

    @Test
    fun `a change or note is remembered under the title the website gives it`() {
        val findTransaction = { id: String -> transactions[id] }
        val actualTitles = mutableMapOf<String, String>()

        for (sent in web.list("changesSent").objects()) {
            val change = changeFromJson(sent.obj("change"))!!
            actualTitles[sent.text("fileId")] = titleOfChange(change, findTransaction)
        }
        for (note in web.list("notesSent").objects()) {
            actualTitles[note.text("fileId")] = titleOfNote(note.text("text"))
        }

        for (expected in web.list("rememberedTitles").objects()) {
            assertEquals(expected.text("fileId"), expected.text("title"), actualTitles[expected.text("fileId")])
        }
        assertEquals(web.list("rememberedTitles").size, actualTitles.size)
    }

    @Test
    fun `a dismissed refusal is hidden and a result that is not a refusal is ignored`() {
        val shownIds = failedEdits(database, remembered, dismissed).map { item -> item.fileId }
        assertTrue("f-dismissed" !in shownIds)
        assertTrue("f-applied" !in shownIds)
        assertTrue("f-free-text" !in shownIds)
        assertTrue("f-old" !in shownIds) // more than 14 days before the sync that wrote the data
        assertTrue("f-receipt" !in shownIds) // not a change or a note, and not remembered
        assertTrue("f-remembered-receipt" in shownIds) // the phone remembers it, so it shows
        assertTrue(failedEdits(database, remembered, emptySet()).any { item -> item.fileId == "f-dismissed" })
    }

    @Test
    fun `the demo shows its one refused change, which cannot be redone`() {
        val shown = failedEdits(DemoDatabase.database, emptyList(), emptySet())
        assertEquals(1, shown.size)
        assertEquals("Nov 23 Main Street Noodles", shown[0].title)
        assertEquals("a purchase can't be moved to Tuition", shown[0].reason)
        assertEquals(FailedKind.UNKNOWN, shown[0].kind)
        assertNull(shown[0].change)

        // Once the phone remembers it, it can be redone.
        val known = SentItem("demo-change-1", SENT_KIND_CHANGE, "Main Street Noodles, Nov 23 → Tuition", change = null)
        assertEquals(FailedKind.CHANGE, failedEdits(DemoDatabase.database, listOf(known), emptySet())[0].kind)
    }
}