// Checks the database and the core sums (totals, spending, spendable, the card) against what the
// website's code answers for the same demo data: web-answers/core.json.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.monthlyTotals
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
            assertAmount("${row.month} moneyIn", expected.number("moneyIn"), row.moneyIn)
            assertAmountsByKey("${row.month} spentByGroup", expected.getValue("spentByGroup").asNumberPairs(), row.spentByGroup)
        }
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
