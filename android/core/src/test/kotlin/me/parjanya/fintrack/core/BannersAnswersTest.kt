// Checks the page notices against the website's own (web-answers/banners.json): which apply, in what
// order, with which words, and which dollar amounts in a sentence are marked.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.core.format.bannerContents
import me.parjanya.fintrack.core.format.splitAmounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BannersAnswersTest {
    private val web = WebAnswers.load("banners.json")
    private val now = Instant.parse(web.text("frozenNow"))
    private val database = DemoDatabase.database

    @Test
    fun `amounts in a sentence are marked the same way`() {
        for (expected in web.list("amountSentences").objects()) {
            val sentence = expected.text("sentence")
            // The website writes the sentence as HTML with each amount in a span; the same shape is made here.
            val marked = splitAmounts(sentence).joinToString("") { part ->
                val escaped = escapeHtml(part.text)
                if (part.isAmount) "<span class=\"num\">$escaped</span>" else escaped
            }
            assertEquals("splitAmounts($sentence)", expected.text("marked"), marked)
        }
    }

    @Test
    fun `the notices are the same, in the same order`() {
        for (scenario in web.list("scenarios").objects()) {
            val name = scenario.text("name")
            val drive = database.copy(
                source = DataSource.DRIVE,
                alerts = scenario.list("alerts").texts(),
                lastSyncAt = hoursBeforeNow(scenario.number("syncHoursAgo")),
                fetchedAt = hoursBeforeNow(scenario.number("fetchedHoursAgo")),
            )
            val actual = bannerContents(drive, now, scenario.flag("isOnline"), scenario.flag("hasSyncedThisSession"))

            if (scenario.flag("isDemo")) {
                // The website shows a demo notice; the app shows none, so the demo has no banners here.
                assertTrue("$name: no notices for the demo", bannerContents(drive.copy(source = DataSource.DEMO), now, false, false).isEmpty())
                continue
            }

            val expected = scenario.list("banners").objects()
            assertEquals("$name: how many notices", expected.size, actual.size)
            for ((index, banner) in expected.withIndex()) {
                assertEquals("$name[$index]: Refresh button", banner.flag("hasRefresh"), actual[index].hasRefresh)
                val expectedParts = banner.list("parts").objects().map { part -> BannerPart(part.text("text"), part.flag("isAmount"), part.flag("isBold")) }
                assertEquals("$name[$index]: words", expectedParts, joinPlainWords(actual[index].parts))
            }
        }
    }

    /** The app writes "Heads up." and the sentence as separate plain pieces; the website's HTML runs them together. */
    private fun joinPlainWords(parts: List<BannerPart>): List<BannerPart> {
        val joined = mutableListOf<BannerPart>()
        for (part in parts) {
            val last = joined.lastOrNull()
            if (last != null && last.isAmount == part.isAmount && last.isBold == part.isBold) {
                joined[joined.size - 1] = last.copy(text = last.text + part.text)
            } else {
                joined.add(part)
            }
        }
        return joined
    }

    private fun hoursBeforeNow(hours: Double): String = now.minusMillis((hours * 3_600_000).toLong()).toString()

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}
