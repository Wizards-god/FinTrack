// Checks the morning summary against what sync/morning_notification.py writes for the same demo
// data on the same mornings: web-answers/morning-summary.json.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.SETTINGS_FILE_NAME
import me.parjanya.fintrack.core.notify.morningMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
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
}
