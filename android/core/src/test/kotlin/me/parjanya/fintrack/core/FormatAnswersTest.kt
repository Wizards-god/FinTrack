// Checks that money, dates and times are written exactly the way the website writes them:
// web-answers/format.json.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatClockTime
import me.parjanya.fintrack.core.format.formatCompactMoney
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatDayHeading
import me.parjanya.fintrack.core.format.formatLongDate
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.formatWholeDollars
import me.parjanya.fintrack.core.format.merchantInitials
import me.parjanya.fintrack.core.format.splitMoney
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlin.math.abs

class FormatAnswersTest {
    private val web = WebAnswers.load("format.json")

    // The export script froze the website's clock on this day (the demo's last update), so "Today"
    // and "Yesterday" line up. It's read from the answers, so it moves with the demo.
    private val today = LocalDate.parse(web.text("frozenToday"))
    private val oct1 = LocalDate.parse("2026-10-01")
    private val oct16 = LocalDate.parse("2026-10-16")

    @Test
    fun `money is written the same way`() {
        for (expected in web.list("money").objects()) {
            val amount = expected.number("amount")
            assertEquals("formatMoney($amount)", expected.text("formatMoney"), formatMoney(amount))
            assertEquals("formatSignedMoney($amount)", expected.text("formatSignedMoney"), formatSignedMoney(amount))
            assertEquals("formatBalance($amount)", expected.text("formatBalance"), formatBalance(amount))
            assertEquals("formatCompactMoney($amount)", expected.text("formatCompactMoney"), formatCompactMoney(amount))

            // The one place the app differs on purpose: the website writes a hair below zero as "-$0",
            // and the app writes "$0".
            val isDustBelowZero = amount < 0 && abs(amount) < 0.5
            if (!isDustBelowZero) {
                assertEquals("formatWholeDollars($amount)", expected.text("formatWholeDollars"), formatWholeDollars(amount))
            }

            val expectedSplit = expected.obj("splitMoney")
            val split = splitMoney(amount)
            assertEquals("splitMoney($amount).whole", expectedSplit.text("whole"), split.whole)
            assertEquals("splitMoney($amount).cents", expectedSplit.text("cents"), split.cents)
        }
    }

    @Test
    fun `days are written the same way`() {
        for (expected in web.list("days").objects()) {
            val day = LocalDate.parse(expected.text("day"))
            assertEquals(expected.text("formatDayHeading"), formatDayHeading(day, today))
            assertEquals(expected.text("formatShortDate"), formatShortDate(day))
            assertEquals(expected.text("formatDateWithYear"), formatDateWithYear(day))
            assertEquals(expected.text("formatLongDate"), formatLongDate(day))
            assertEquals(expected.text("formatDateRangeFromOct1"), formatDateRange(oct1, maxOf(day, oct1)))
            assertEquals(expected.text("formatDateRangeToOct16"), formatDateRange(minOf(day, oct16), oct16))
        }
    }

    @Test
    fun `months are written the same way`() {
        for (expected in web.list("months").objects()) {
            val month = YearMonth.parse(expected.text("month"))
            assertEquals(expected.text("formatMonthAndYear"), formatMonthAndYear(month))
            assertEquals(expected.text("formatMonthName"), formatMonthName(month))
            assertEquals(expected.text("formatShortMonthName"), formatShortMonthName(month))
        }
    }

    @Test
    fun `times and merchant initials are written the same way`() {
        for (expected in web.list("times").objects()) {
            assertEquals(expected.text("formatClockTime"), formatClockTime(LocalTime.parse(expected.text("time"))))
        }
        for (expected in web.list("merchants").objects()) {
            assertEquals(expected.text("merchantInitials"), merchantInitials(expected.text("merchant")))
        }
    }
}
