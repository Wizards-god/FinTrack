// Checks the morning summary against what sync/morning_notification.py writes for the same demo
// data on the same mornings: web-answers/morning-summary.json. That includes the mornings when the
// nightly sync has missed a night, where the first line says the data may be out of date.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.SETTINGS_FILE_NAME
import me.parjanya.fintrack.core.notify.morningMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDate

class MorningSummaryAnswersTest {
    private val database = DemoDatabase.database
    private val answers = WebAnswers.load("morning-summary.json")

    // The demo's budgets, read the way the app reads them.
    private val budgets = cleanSettings(
        DatabaseJson.parseToJsonElement(File(DemoDatabase.folder, SETTINGS_FILE_NAME).readText(Charsets.UTF_8)),
    ).budgets

    @Test
    fun `the discreet message matches on every morning`() {
        for (expected in answers.list("mornings").objects()) {
            val today = LocalDate.parse(expected.text("today"))
            val message = morningMessage(database, budgets, today, showAmounts = false)
            assertEquals("title on $today", expected.obj("discreet").text("title"), message.title)
            assertEquals("discreet body on $today", expected.obj("discreet").text("body"), message.body)
        }
    }

    @Test
    fun `the detailed message matches on every morning`() {
        for (expected in answers.list("mornings").objects()) {
            val today = LocalDate.parse(expected.text("today"))
            val message = morningMessage(database, budgets, today, showAmounts = true)
            assertEquals("title on $today", expected.obj("detailed").text("title"), message.title)
            assertEquals("detailed body on $today", expected.obj("detailed").text("body"), message.body)
        }
    }

    @Test
    fun `a missed night is said in the first line, as the script says it`() {
        for (expected in answers.list("staleMornings").objects()) {
            val name = expected.text("name")
            val today = LocalDate.parse(expected.text("today"))
            val oldData = database.copy(lastSyncAt = expected.text("updated"))

            val discreet = morningMessage(oldData, budgets, today, showAmounts = false)
            assertEquals("$name: discreet body", expected.obj("discreet").text("body"), discreet.body)
            val detailed = morningMessage(oldData, budgets, today, showAmounts = true)
            assertEquals("$name: detailed body", expected.obj("detailed").text("body"), detailed.body)
        }
    }

    @Test
    fun `the data's age can be judged at a given moment instead of 6 am`() {
        val updated = "2026-11-24T08:55:00-06:00"
        val oldData = database.copy(lastSyncAt = updated)
        val today = LocalDate.parse("2026-11-25")

        val sameDay = morningMessage(oldData, budgets, today, showAmounts = false, now = Instant.parse("2026-11-24T20:00:00Z"))
        assertFalse(sameDay.body.contains("out of date"))

        val daysLater = morningMessage(oldData, budgets, today, showAmounts = false, now = Instant.parse("2026-11-27T11:00:00Z"))
        assertTrue(daysLater.body.startsWith("FinTrack's data is from Tue and may be out of date."))
    }
}
