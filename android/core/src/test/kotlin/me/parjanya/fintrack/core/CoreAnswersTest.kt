// Checks the database and the core sums (totals, spending, spendable, the card) against what the
// website's code answers for the same demo data: web-answers/core.json.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.hasOneTimePart
import me.parjanya.fintrack.core.finance.monthlyTotals
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.oneTimeIn
import me.parjanya.fintrack.core.finance.paceAgainstLastMonth
import me.parjanya.fintrack.core.finance.purchasesUpTo
import me.parjanya.fintrack.core.finance.recentBurnRate
import me.parjanya.fintrack.core.finance.referenceDate
import me.parjanya.fintrack.core.finance.runningSpendingByDay
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.spendingIn
import me.parjanya.fintrack.core.finance.summarizeTransactions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CoreAnswersTest {
    private val database = DemoDatabase.database
    private val web = WebAnswers.load("core.json")

    // The real calendar must not matter in the demo: "today" is the day its made-up history ends.
    private val today = referenceDate(database, realToday = LocalDate.of(2030, 1, 1))

    @Test
    fun `today is the day the demo ends`() {
        assertEquals(web.text("today"), today.toString())
    }

    @Test
    fun `transactions come out in the same order`() {
        assertEquals(web.list("transactionIdsNewestFirst").texts(), database.transactions.map { it.id })
        assertEquals(web.list("months").texts(), database.months.map { it.toString() })
        assertEquals(web.text("firstTransactionDate"), firstTransactionDate(database).toString())
    }

    @Test
    fun `each transaction is translated the same way`() {
        for (expected in web.list("transactions").objects()) {
            val transaction = database.transactionsById.getValue(expected.text("id"))
            val label = "transaction ${transaction.id}"

            assertEquals("$label isExcluded", expected.flag("isExcluded"), transaction.isExcluded)
            assertEquals("$label group", expected.text("group"), transaction.group)
            assertEquals("$label searchText", expected.text("searchText"), transaction.searchText)
            assertAmount("$label spendingIn", expected.number("spendingIn"), spendingIn(transaction))
            assertAmount("$label oneTimeIn", expected.number("oneTimeIn"), oneTimeIn(transaction))
            assertEquals("$label hasOneTimePart", expected.flag("hasOneTimePart"), hasOneTimePart(transaction))
            assertEquals("$label kind", Kind.fromWireName(expected.text("kind")), transaction.kind)
            assertEquals("$label wasCategory", expected.text("wasCategory"), transaction.wasCategory)

            val expectedParts = expected.list("parts").objects()
            assertEquals("$label part count", expectedParts.size, transaction.parts.size)
            for ((index, expectedPart) in expectedParts.withIndex()) {
                val part = transaction.parts[index]
                assertEquals("$label part $index kind", Kind.fromWireName(expectedPart.text("kind")), part.kind)
                assertEquals("$label part $index category", expectedPart.text("category"), part.category)
                assertAmount("$label part $index amount", expectedPart.number("amount"), part.amount)
            }
        }
    }

    @Test
    fun `the categories include One-time, as the website's do`() {
        assertCategories("demo", web.list("categories").objects(), database)
    }

    @Test
    fun `one-time purchases are kept out of spending and counted on their own`() {
        val oneTime = web.obj("oneTime")
        val made = MadeUpDatabase(oneTime.obj("input"))

        // The made-up history's meta has no One-time category of its own once the website adds it; so does the app.
        assertCategories("one-time database", oneTime.list("categories").objects(), made.database)
        assertTotals("one-time database", oneTime.obj("totals"), summarizeTransactions(made.database, made.database.transactions))

        for (expected in oneTime.list("transactions").objects()) {
            val transaction = made.database.transactionsById.getValue(expected.text("id"))
            val label = "one-time database transaction ${transaction.id}"
            assertEquals("$label kind", Kind.fromWireName(expected.text("kind")), transaction.kind)
            assertEquals("$label wasCategory", expected.text("wasCategory"), transaction.wasCategory)
            assertEquals("$label isExcluded", expected.flag("isExcluded"), transaction.isExcluded)
            assertEquals("$label group", expected.text("group"), transaction.group)
            assertEquals("$label searchText", expected.text("searchText"), transaction.searchText)
            assertAmount("$label spendingIn", expected.number("spendingIn"), spendingIn(transaction))
            assertAmount("$label oneTimeIn", expected.number("oneTimeIn"), oneTimeIn(transaction))
            assertEquals("$label hasOneTimePart", expected.flag("hasOneTimePart"), hasOneTimePart(transaction))
        }

        val farFuture = LocalDate.of(2026, 12, 31)
        assertEquals("regular purchases", oneTime.list("purchaseIdsRegular").texts(), purchasesUpTo(made.database, farFuture).map { it.transaction.id })
        assertEquals(
            "purchases with one-time ones",
            oneTime.list("purchaseIdsWithOneTime").texts(),
            purchasesUpTo(made.database, farFuture, includeOneTime = true).map { it.transaction.id },
        )

        // One-time money is left out of the pace and reported on its own.
        val expectedBurn = oneTime.obj("burnRate")
        val burnRate = recentBurnRate(made.database, today, days = 30)
        assertAmount("burn total", expectedBurn.number("total"), burnRate.total)
        assertAmount("burn one-time", expectedBurn.number("oneTime"), burnRate.oneTime)
        assertAmount("burn per day", expectedBurn.number("perDay"), burnRate.perDay)
    }

    @Test
    fun `the pace leaves one-time purchases out, whichever way they were paid`() {
        val histories = web.list("burnRates").objects()
        assertTrue("the answers should hold every way one-time money can sit", histories.size >= 14)

        for (history in histories) {
            val made = MadeUpDatabase(history.obj("input"))
            val expected = history.obj("burnRate")
            // The export script freezes the website's clock on the demo's last day, so both use the same window.
            val burnRate = recentBurnRate(made.database, today, days = 30)
            assertAmount("${made.name} total", expected.number("total"), burnRate.total)
            assertAmount("${made.name} one-time", expected.number("oneTime"), burnRate.oneTime)
            assertAmount("${made.name} per day", expected.number("perDay"), burnRate.perDay)
        }

        // The first history, worked out by hand: the payment of 350 pays the 300 laptop charged last month and 50 of the
        // 200 hotel, the 300 pays the other 150 of the hotel and then nothing one-time (500 in all); the 120 charged
        // after the last payment isn't paid yet, so it takes nothing off. 50 + 650 - 500 = 200, and the bank trip is
        // left out whole.
        val first = histories.first().obj("burnRate")
        assertAmount("hand-worked total", 200.0, first.number("total"))
        assertAmount("hand-worked one-time", 1598.0 + 500.0, first.number("oneTime"))

        // Two cards, worked out by hand: the 300 paid to the first card finds nothing owed there; the 150 paid to the
        // second card pays 150 of its 200; the 100 that names no card goes to the first card, which still owes nothing;
        // the 200 paid the same day as the first card's 60 charge pays all of it. 750 - 210 = 540.
        val twoCards = histories.single { it.obj("input").text("name").startsWith("two cards") }.obj("burnRate")
        assertAmount("two cards total", 540.0, twoCards.number("total"))
        assertAmount("two cards one-time", 210.0, twoCards.number("oneTime"))

        // A statement paid weeks later, worked out by hand: the 300 paid on the 15th pays October's 300 of groceries,
        // and the 500 on the 22nd pays 500 of the 800 flight. 800 - 500 = 300.
        val lagging = histories.single { it.obj("input").text("name").startsWith("a statement paid weeks later") }.obj("burnRate")
        assertAmount("statement paid later total", 300.0, lagging.number("total"))
        assertAmount("statement paid later one-time", 500.0, lagging.number("oneTime"))
    }

    @Test
    fun `purchases with one-time ones match in the demo`() {
        assertEquals(web.list("purchaseIdsWithOneTimeOldestFirst").texts(), purchasesUpTo(database, today, includeOneTime = true).map { it.transaction.id })
    }

    /** Checks the categories (name, kind, group, in order) against the website's. */
    private fun assertCategories(label: String, expected: List<JsonObject>, database: Database) {
        val categories = database.categories.values.toList()
        assertEquals("$label category names in order", expected.map { it.text("name") }, categories.map { it.name })
        for ((index, expectedCategory) in expected.withIndex()) {
            assertEquals("$label ${categories[index].name} kind", Kind.fromWireName(expectedCategory.text("kind")), categories[index].kind)
            assertEquals("$label ${categories[index].name} group", expectedCategory.textOrNull("group").orEmpty(), categories[index].group)
        }
    }

    @Test
    fun `all-time totals match`() {
        assertTotals("all time", web.obj("totalsAllTime"), summarizeTransactions(database, database.transactions))
    }

    @Test
    fun `each month's totals, running total and pace match`() {
        for (expected in web.list("totalsByMonth").objects()) {
            val month = YearMonth.parse(expected.text("month"))
            val transactions = database.transactions.filter { it.month == month }
            assertTotals("$month", expected.obj("totals"), summarizeTransactions(database, transactions))

            val expectedDays = expected.list("runningSpendingByDay").objects()
            val days = runningSpendingByDay(database, month, today)
            assertEquals("$month running days", expectedDays.size, days.size)
            for ((index, expectedDay) in expectedDays.withIndex()) {
                assertEquals("$month day number", expectedDay.whole("day"), days[index].day)
                assertAmount("$month running total on day ${days[index].day}", expectedDay.number("value"), days[index].value)
            }

            val expectedPace = expected.objOrNull("pace")
            val pace = paceAgainstLastMonth(database, month, today)
            if (expectedPace == null) {
                assertNull("$month pace", pace)
            } else {
                assertNotNull("$month pace", pace)
                assertAmount("$month pace spentSoFar", expectedPace.number("spentSoFar"), pace!!.spentSoFar)
                assertAmount("$month pace lastMonthByThen", expectedPace.number("lastMonthByThen"), pace.lastMonthByThen)
                assertEquals("$month pace previousMonth", expectedPace.text("previousMonth"), pace.previousMonth.toString())
                assertEquals("$month pace day", expectedPace.whole("day"), pace.day)
            }
        }
    }

    @Test
    fun `monthly totals match`() {
        val expectedRows = web.list("monthlyTotals").objects()
        val rows = monthlyTotals(database)
        assertEquals(expectedRows.size, rows.size)
        for ((index, expected) in expectedRows.withIndex()) {
            val row = rows[index]
            assertEquals(expected.text("month"), row.month.toString())
            assertAmount("${row.month} spent", expected.number("spent"), row.spent)
            assertAmount("${row.month} oneTime", expected.number("oneTime"), row.oneTime)
            assertAmount("${row.month} moneyIn", expected.number("moneyIn"), row.moneyIn)
            assertAmountsByKey("${row.month} spentByGroup", expected.getValue("spentByGroup").asNumberPairs(), row.spentByGroup)
        }
    }

    @Test
    fun `the note under Net says when one-time purchases are included`() {
        val expected = web.obj("netNotes")
        assertEquals(expected.text("withoutOneTime"), netNote(0.0))
        assertEquals(expected.text("withOneTime"), netNote(12.5))
    }

    @Test
    fun `net is money in minus spending and one-time purchases`() {
        // The made-up history holds one-time purchases, so its net is not simply money in minus spending.
        val made = MadeUpDatabase(web.obj("oneTime").obj("input"))
        val totals = summarizeTransactions(made.database, made.database.transactions)
        assertTrue("the made-up history needs some one-time spending", totals.oneTime > 0)
        assertAmount("net", totals.moneyIn - totals.spent - totals.oneTime, totals.net)
    }

    @Test
    fun `spendable money and the burn rate match`() {
        val expected = web.obj("spendable")
        val money = spendableMoney(database)
        assertAmount("cash", expected.number("cash"), money.cash)
        assertAmount("owed", expected.number("owed"), money.owed)
        assertAmount("spendable", expected.number("spendable"), money.spendable)

        // The export script freezes the website's clock on the demo's last day, so both use the same window.
        val expectedBurn = web.obj("burnRate")
        val burnRate = recentBurnRate(database, today, days = 30)
        assertAmount("burn total", expectedBurn.number("total"), burnRate.total)
        assertAmount("burn per day", expectedBurn.number("perDay"), burnRate.perDay)
        assertEquals(expectedBurn.text("start"), burnRate.start.toString())
        assertEquals(expectedBurn.text("end"), burnRate.end.toString())
    }

    @Test
    fun `card coverage matches`() {
        val expected = web.obj("cardCoverage")
        val coverage = cardCoverage(database)!!
        assertAmount("paid", expected.number("paid"), coverage.paid)
        assertAmount("otherCredits", expected.number("otherCredits"), coverage.otherCredits)
        assertAmount("owed", expected.number("owed"), coverage.owed)
        assertAmount("mustHaveBeenCharged", expected.number("mustHaveBeenCharged"), coverage.mustHaveBeenCharged)
        assertAmount("itemized", expected.number("itemized"), coverage.itemized)
        assertAmount("notItemizedYet", expected.number("notItemizedYet"), coverage.notItemizedYet)
        assertEquals(expected.obj("latestSnapshot").text("takenAt"), coverage.latestSnapshot?.takenAt)
    }

    @Test
    fun `spending by merchant and the list of purchases match`() {
        val expectedMerchants = web.list("spendingByMerchant").objects()
        val merchants = spendingByMerchant(database, database.transactions)
        assertEquals(expectedMerchants.map { it.text("key") }, merchants.map { it.key })
        for ((index, expected) in expectedMerchants.withIndex()) {
            val merchant = merchants[index]
            assertEquals(expected.text("merchant"), merchant.merchant)
            assertAmount("${merchant.key} total", expected.number("total"), merchant.total)
            assertEquals("${merchant.key} count", expected.whole("count"), merchant.count)
            assertEquals("${merchant.key} category", expected.text("category"), merchant.category)
            assertEquals("${merchant.key} group", expected.text("group"), merchant.group)
        }

        assertEquals(web.list("purchaseIdsOldestFirst").texts(), purchasesUpTo(database, today).map { it.transaction.id })
    }

    private fun assertTotals(label: String, expected: JsonObject, totals: Totals) {
        assertAmount("$label spent", expected.number("spent"), totals.spent)
        assertAmount("$label oneTime", expected.number("oneTime"), totals.oneTime)
        assertEquals("$label oneTimeCount", expected.whole("oneTimeCount"), totals.oneTimeCount)
        assertAmount("$label moneyIn", expected.number("moneyIn"), totals.moneyIn)
        assertAmount("$label familySupport", expected.number("familySupport"), totals.familySupport)
        assertAmount("$label invested", expected.number("invested"), totals.invested)
        assertAmount("$label tuitionIn", expected.number("tuitionIn"), totals.tuitionIn)
        assertAmount("$label tuitionOut", expected.number("tuitionOut"), totals.tuitionOut)
        assertAmount("$label net", expected.number("net"), totals.net)
        assertEquals("$label purchaseCount", expected.whole("purchaseCount"), totals.purchaseCount)
        assertAmountsByKey("$label spentByCategory", expected.getValue("spentByCategory").asNumberPairs(), totals.spentByCategory)
        assertAmountsByKey("$label spentByGroup", expected.getValue("spentByGroup").asNumberPairs(), totals.spentByGroup)
        assertAmountsByKey("$label moneyInByCategory", expected.getValue("moneyInByCategory").asNumberPairs(), totals.moneyInByCategory)
    }
}
