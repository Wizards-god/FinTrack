// Checks the monthly recap: its words with and without amounts (the comparison with the month before, the
// one-time line, Net), that an empty month has none, and when a sync should send it, wait, or skip it.
// There is no website version to compare with (the website has no recap), so the answers are written out here.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.RawAccount
import me.parjanya.fintrack.core.data.RawCategory
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.notify.RecapDue
import me.parjanya.fintrack.core.notify.monthlyRecap
import me.parjanya.fintrack.core.notify.monthlyRecapDue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class MonthlyRecapTest {
    private val october = YearMonth.of(2026, 10)
    private var nextId = 0

    private fun spend(date: String, amount: Double, category: String = "Groceries") =
        RawTransaction(id = "t${nextId++}", acct = "chk", date = date, amt = -amount, merchant = "Shop", kind = "spend", cat = category)

    private fun income(date: String, amount: Double) =
        RawTransaction(id = "t${nextId++}", acct = "chk", date = date, amt = amount, merchant = "Work", kind = "income", cat = "Paycheck")

    private fun oneTime(date: String, amount: Double) =
        RawTransaction(id = "t${nextId++}", acct = "chk", date = date, amt = -amount, merchant = "Airline", kind = "one_off", cat = "One-time", was = "Travel")

    private fun rent(date: String, amount: Double) =
        RawTransaction(id = "t${nextId++}", acct = "chk", date = date, amt = -amount, merchant = "Maple Apartments", kind = "spend", cat = "Housing")

    private fun transfer(date: String, amount: Double) =
        RawTransaction(id = "t${nextId++}", acct = "chk", date = date, amt = -amount, merchant = "Savings", kind = "transfer", cat = "Transfer")

    private var housingIsRegular = false

    private fun database(vararg transactions: RawTransaction): Database {
        val meta = RawMeta(
            schema = 1,
            updated = "2026-11-01T01:05:00-05:00",
            accounts = listOf(RawAccount(id = "chk", name = "Checking", type = "checking")),
            categories = listOf(
                RawCategory("Groceries", "spend", "Food"),
                RawCategory("Dining Out", "spend", "Food"),
                RawCategory("Housing", "spend", "Living"),
                RawCategory("Paycheck", "income", ""),
                RawCategory("Transfer", "transfer", ""),
            ),
        )
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile("", transactions.toList())), DataSource.DRIVE, fetchedAt = "2026-11-01T11:00:00Z")
        return buildDatabase(raw, housingIsRegular = housingIsRegular)
    }

    /** September $1,000.00 of spending, October $920.00 (8% less) and $1,500.00 in. */
    private fun twoMonths(vararg extraInOctober: RawTransaction) = database(
        spend("2026-09-01", 600.0),
        spend("2026-09-18", 400.0, "Dining Out"),
        spend("2026-10-03", 500.0),
        spend("2026-10-21", 420.0, "Dining Out"),
        income("2026-10-15", 1500.0),
        *extraInOctober,
    )

    @Test
    fun `with amounts it gives spending, the change and Net`() {
        val recap = monthlyRecap(twoMonths(), october, showAmounts = true)!!
        assertEquals("October in one line", recap.title)
        assertEquals("Spent $920.00, 8% less than September. Net +$580.00.", recap.body)
    }

    @Test
    fun `without amounts it only gives the percentage`() {
        val recap = monthlyRecap(twoMonths(), october, showAmounts = false)!!
        assertEquals("October in one line", recap.title)
        assertEquals("October came in 8% less than September.", recap.body)
    }

    @Test
    fun `tapping it opens Compare with the month before first`() {
        assertEquals("fintrack://compare?a=2026-09&b=2026-10", monthlyRecap(twoMonths(), october, showAmounts = true)!!.link)
        val january = database(spend("2026-12-02", 50.0), spend("2027-01-05", 60.0))
        assertEquals("fintrack://compare?a=2026-12&b=2027-01", monthlyRecap(january, YearMonth.of(2027, 1), showAmounts = true)!!.link)
    }

    @Test
    fun `within 5 percent reads as about the same`() {
        val database = database(spend("2026-09-01", 1000.0), spend("2026-10-03", 1030.0))
        assertEquals("Spent $1,030.00, about the same as September. Net −$1,030.00.", monthlyRecap(database, october, showAmounts = true)!!.body)
        assertEquals("October came in about the same as September.", monthlyRecap(database, october, showAmounts = false)!!.body)
    }

    @Test
    fun `more than the month before`() {
        val database = database(spend("2026-09-01", 1000.0), spend("2026-10-03", 1200.0), income("2026-10-15", 1200.0))
        assertEquals("Spent $1,200.00, 20% more than September. Net $0.00.", monthlyRecap(database, october, showAmounts = true)!!.body)
        assertEquals("October came in 20% more than September.", monthlyRecap(database, october, showAmounts = false)!!.body)
    }

    @Test
    fun `one-time purchases are mentioned after spending and counted in Net`() {
        val recap = monthlyRecap(twoMonths(oneTime("2026-10-09", 389.0)), october, showAmounts = true)!!
        // The percentage is regular spending against regular spending; Net is 1,500 − 920 − 389.
        assertEquals("Spent $920.00, 8% less than September, plus $389.00 one-time. Net +$191.00.", recap.body)
        // Without amounts, nothing changes.
        assertEquals("October came in 8% less than September.", monthlyRecap(twoMonths(oneTime("2026-10-09", 389.0)), october, showAmounts = false)!!.body)
    }

    @Test
    fun `housing is named beside one-time purchases, kept out of the percentage and counted in Net`() {
        val recap = monthlyRecap(twoMonths(oneTime("2026-10-09", 389.0), rent("2026-10-01", 1200.0)), october, showAmounts = true)!!
        assertEquals("Spent $920.00, 8% less than September, plus $389.00 one-time and $1,200.00 housing. Net −$1,009.00.", recap.body)
        assertEquals("October came in 8% less than September.", monthlyRecap(twoMonths(rent("2026-10-01", 1200.0)), october, showAmounts = false)!!.body)

        // With the switch on, the rent is spending like any other.
        housingIsRegular = true
        val counted = monthlyRecap(twoMonths(rent("2026-10-01", 1200.0)), october, showAmounts = true)!!
        assertEquals("Spent $2,120.00, 112% more than September. Net −$620.00.", counted.body)
    }

    @Test
    fun `a negative Net has a minus sign`() {
        val recap = monthlyRecap(twoMonths(oneTime("2026-10-09", 700.0)), october, showAmounts = true)!!
        assertEquals("Spent $920.00, 8% less than September, plus $700.00 one-time. Net −$120.00.", recap.body)
    }

    @Test
    fun `transfers count toward nothing`() {
        val recap = monthlyRecap(twoMonths(transfer("2026-10-30", 250.0)), october, showAmounts = true)!!
        assertEquals("Spent $920.00, 8% less than September. Net +$580.00.", recap.body)
    }

    @Test
    fun `a month with no data has no recap`() {
        assertNull(monthlyRecap(twoMonths(), YearMonth.of(2026, 11), showAmounts = true))
        assertNull(monthlyRecap(twoMonths(), YearMonth.of(2026, 11), showAmounts = false))
    }

    @Test
    fun `no month before means no comparison`() {
        val database = database(spend("2026-10-03", 920.0), income("2026-10-15", 1500.0))
        assertEquals("Spent $920.00. Net +$580.00.", monthlyRecap(database, october, showAmounts = true)!!.body)
        assertEquals("Your October recap is ready.", monthlyRecap(database, october, showAmounts = false)!!.body)
    }

    @Test
    fun `a month before that the history only partly covers is not compared with`() {
        // The history starts on Sep 20: ten days of September aren't a fair measure.
        val partial = database(spend("2026-09-20", 300.0), spend("2026-10-03", 920.0), oneTime("2026-10-09", 389.0))
        assertEquals("Spent $920.00, plus $389.00 one-time. Net −$1,309.00.", monthlyRecap(partial, october, showAmounts = true)!!.body)
        // Starting in the first week is close enough.
        val nearlyWhole = database(spend("2026-09-07", 1000.0), spend("2026-10-03", 920.0))
        assertEquals("October came in 8% less than September.", monthlyRecap(nearlyWhole, october, showAmounts = false)!!.body)
    }

    @Test
    fun `nothing spent the month before means no comparison`() {
        val database = database(income("2026-09-01", 100.0), spend("2026-10-03", 920.0))
        assertEquals("Your October recap is ready.", monthlyRecap(database, october, showAmounts = false)!!.body)
    }

    /* ---------- when it is due ---------- */

    private val writtenOnDecember1 = "2026-12-01T01:05:00-06:00"

    @Test
    fun `the first sync of the month sends last month's recap`() {
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 1), "2026-10", writtenOnDecember1))
        // Never sent before (a new install early in the month) is the same.
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 1), "", writtenOnDecember1))
    }

    @Test
    fun `once sent it waits for the next month`() {
        assertEquals(RecapDue.NotNow, monthlyRecapDue(LocalDate.of(2026, 12, 1), "2026-11", writtenOnDecember1))
        assertEquals(RecapDue.NotNow, monthlyRecapDue(LocalDate.of(2026, 12, 20), "2026-11", "2026-12-20T01:05:00-06:00"))
    }

    @Test
    fun `it waits until the nightly run has written the new month`() {
        // On Dec 1 the data is still from Nov 30's run, which can't hold Nov 30's spending yet.
        assertEquals(RecapDue.NotNow, monthlyRecapDue(LocalDate.of(2026, 12, 1), "2026-10", "2026-11-30T01:05:00-06:00"))
        // Written at 12:05 am Central on Dec 1 counts as the new month, whatever the offset it is written with.
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 1), "2026-10", "2026-12-01T06:05:00Z"))
        // A time that can't be read doesn't hold it up.
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 1), "2026-10", ""))
    }

    @Test
    fun `a missed 1st is sent at the next sync, up to the 7th`() {
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 4), "2026-10", "2026-12-04T01:05:00-06:00"))
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 7), "2026-10", "2026-12-07T01:05:00-06:00"))
    }

    @Test
    fun `after the 7th it is skipped and remembered`() {
        assertEquals(RecapDue.Skip(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 8), "2026-10", "2026-12-08T01:05:00-06:00"))
        // Even when the data is old: it would be stale either way.
        assertEquals(RecapDue.Skip(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 8), "2026-10", "2026-11-30T01:05:00-06:00"))
        // Installed late in a month: that month's recap is never sent.
        assertEquals(RecapDue.Skip(YearMonth.of(2026, 10)), monthlyRecapDue(LocalDate.of(2026, 11, 29), "", "2026-11-29T01:05:00-06:00"))
    }

    @Test
    fun `January recaps December`() {
        assertEquals(RecapDue.Send(YearMonth.of(2026, 12)), monthlyRecapDue(LocalDate.of(2027, 1, 2), "2026-11", "2027-01-02T01:05:00-06:00"))
    }

    @Test
    fun `an unreadable remembered month counts as none`() {
        assertEquals(RecapDue.Send(YearMonth.of(2026, 11)), monthlyRecapDue(LocalDate.of(2026, 12, 2), "garbage", "2026-12-02T01:05:00-06:00"))
    }
}
