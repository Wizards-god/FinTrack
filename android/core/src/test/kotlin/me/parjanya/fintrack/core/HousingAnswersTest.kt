// Checks housing set apart from regular spending against what the website's own code answers
// (web-answers/housing.json): the same small histories (rent on the 1st, a returned deposit, a split with a Housing
// part, rent paid by card, a first rent, rent a few days late, rent that stopped...) built with housing set apart (the
// default) and counted as regular spending, and everything that treats housing its own way worked out on each:
// totals, the pace and "how long it lasts" with its rent dips, the 30-day forecast, budgets, the digest, a landlord's
// page, searches, the year, the money flow, recurring charges, unusual activity and the morning summary.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Change
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.changeToJson
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.core.finance.HOUSING_CATEGORY
import me.parjanya.fintrack.core.finance.HousingPayment
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.finance.describeHousingPayments
import me.parjanya.fintrack.core.finance.findAnomalies
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.forecastAlert
import me.parjanya.fintrack.core.finance.forecastSpendable
import me.parjanya.fintrack.core.finance.hasHousingPart
import me.parjanya.fintrack.core.finance.housingIn
import me.parjanya.fintrack.core.finance.housingPaymentDates
import me.parjanya.fintrack.core.finance.housingPayments
import me.parjanya.fintrack.core.finance.merchantDetail
import me.parjanya.fintrack.core.finance.moneyFlow
import me.parjanya.fintrack.core.finance.monthlyTotals
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.oneTimeIn
import me.parjanya.fintrack.core.finance.purchasesUpTo
import me.parjanya.fintrack.core.finance.recentBurnRate
import me.parjanya.fintrack.core.finance.setApartSentence
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.finance.spendableRunway
import me.parjanya.fintrack.core.finance.spendingIn
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.finance.weeklyDigest
import me.parjanya.fintrack.core.finance.yearInReview
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.notify.morningMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth

class HousingAnswersTest {
    private val web = WebAnswers.load("housing.json")
    private val today = LocalDate.parse(web.text("today"))
    private val histories = web.list("histories").objects()

    /** Runs a check on every history, with the Kotlin database built from the same raw files the website used. */
    private fun forEachHistory(check: (label: String, expected: JsonObject, database: Database) -> Unit) {
        for (history in histories) check(history.text("name"), history, MadeUpDatabase(history.obj("input")).database)
    }

    @Test
    fun `the histories cover the setting both ways and every way rent can sit`() {
        assertEquals(14, histories.size)
        assertEquals(histories.size / 2, histories.count { it.flag("housingIsRegular") })

        val payments = histories.flatMap { it.obj("rent").list("payments").objects() }
        assertTrue("a rent findRecurring found", payments.any { !it.flag("isGuess") })
        assertTrue("a rent that is only a guess", payments.any { it.flag("isGuess") })
        assertTrue("weekly housing payments", payments.any { it.text("cadence") == "weekly" })
        assertTrue("a rent due on the 31st", payments.any { it.whole("dueDay") == 31 })

        val runways = histories.flatMap { it.list("runways").objects() }.mapNotNull { it.objOrNull("runway") }
        assertTrue("a runway that gives up at the cap", runways.any { it["moreThanDays"].toString() != "null" })
        assertTrue("a runway with rent in it", runways.any { it.list("payments").isNotEmpty() })
    }

    @Test
    fun `a Housing part is housing in memory only while it is set apart, and the saved kind stays`() {
        forEachHistory { label, expected, database ->
            val transactions = expected.list("transactions").objects()
            assertEquals("$label ids", transactions.map { it.text("id") }, database.transactions.map { it.id })
            for (webTransaction in transactions) {
                val transaction = database.transactionsById.getValue(webTransaction.text("id"))
                val where = "$label ${transaction.id}"
                assertEquals("$where kind", webTransaction.text("kind"), transaction.kind.wireName)
                assertAmount("$where spendingIn", webTransaction.number("spendingIn"), spendingIn(transaction))
                assertAmount("$where oneTimeIn", webTransaction.number("oneTimeIn"), oneTimeIn(transaction))
                assertAmount("$where housingIn", webTransaction.number("housingIn"), housingIn(transaction))
                assertEquals("$where hasHousingPart", webTransaction.flag("hasHousingPart"), hasHousingPart(transaction))

                val parts = webTransaction.list("parts").objects()
                assertEquals("$where part kinds", parts.map { it.text("kind") }, transaction.parts.map { it.kind.wireName })
                assertEquals("$where stored kinds", parts.map { it.text("storedKind") }, transaction.parts.map { it.storedKind.wireName })
                assertEquals("$where part categories", parts.map { it.text("category") }, transaction.parts.map { it.category })
                for ((index, part) in parts.withIndex()) assertAmount("$where part $index amount", part.number("amount"), transaction.parts[index].amount)
            }
        }
    }

    @Test
    fun `the setting decides, and only for the Housing category`() {
        val apart = MadeUpDatabase(histories.first { !it.flag("housingIsRegular") }.obj("input")).database
        val regular = MadeUpDatabase(histories.first { it.flag("housingIsRegular") }.obj("input")).database

        assertEquals(Kind.HOUSING, apart.transactionsById.getValue("a-rent0").parts.single().kind)
        assertEquals(Kind.SPEND, regular.transactionsById.getValue("a-rent0").parts.single().kind)
        // A refund in Housing (a returned deposit) is housing too, and so is the Housing part of a split, but not its other part.
        assertEquals(Kind.HOUSING, apart.transactionsById.getValue("a-deposit").parts.single().kind)
        assertEquals(listOf(Kind.HOUSING, Kind.SPEND), apart.transactionsById.getValue("a-split").parts.map { it.kind })
        assertEquals(listOf(Kind.SPEND, Kind.SPEND), regular.transactionsById.getValue("a-split").parts.map { it.kind })
        // Groceries never change, and the transaction's own kind is never touched.
        assertEquals(Kind.SPEND, apart.transactionsById.getValue("a-g0").parts.single().kind)
        assertEquals(Kind.SPEND, apart.transactionsById.getValue("a-rent0").kind)
        assertTrue(apart.transactionsById.getValue("a-rent0").parts.single().storedKind == Kind.SPEND)
    }

    @Test
    fun `totals, months and purchases match`() {
        forEachHistory { label, expected, database ->
            assertTotals("$label all time", expected.obj("totalsAllTime"), summarizeTransactions(database, database.transactions))
            assertTotals(
                "$label November",
                expected.obj("totalsNovember"),
                summarizeTransactions(database, database.transactions.filter { it.month == YearMonth.of(2026, 11) }),
            )

            val expectedMonths = expected.list("monthlyTotals").objects()
            val months = monthlyTotals(database)
            assertEquals("$label months", expectedMonths.map { it.text("month") }, months.map { it.month.toString() })
            for ((index, row) in expectedMonths.withIndex()) {
                assertAmount("$label ${months[index].month} spent", row.number("spent"), months[index].spent)
                assertAmount("$label ${months[index].month} oneTime", row.number("oneTime"), months[index].oneTime)
                assertAmount("$label ${months[index].month} housing", row.number("housing"), months[index].housing)
                assertAmount("$label ${months[index].month} moneyIn", row.number("moneyIn"), months[index].moneyIn)
            }

            assertEquals("$label purchases", expected.list("purchaseIds").texts(), purchasesUpTo(database, today).map { it.transaction.id })
            assertEquals("$label purchases with housing", expected.list("purchaseIdsWithHousing").texts(), purchasesUpTo(database, today, includeHousing = true).map { it.transaction.id })
            assertEquals(
                "$label purchases with both",
                expected.list("purchaseIdsWithBoth").texts(),
                purchasesUpTo(database, today, includeOneTime = true, includeHousing = true).map { it.transaction.id },
            )

            assertEquals("$label net notes", expected.list("netNotes").texts(), listOf(netNote(0.0, 0.0), netNote(5.0, 0.0), netNote(0.0, 5.0), netNote(5.0, 5.0)))
        }
    }

    @Test
    fun `the pace leaves housing out, including rent paid by card`() {
        forEachHistory { label, expected, database ->
            assertAmount("$label spendable", expected.number("spendable"), spendableMoney(database).spendable)

            val expectedBurn = expected.obj("burnRate")
            val burnRate = recentBurnRate(database, today, 30)
            assertAmount("$label burn total", expectedBurn.number("total"), burnRate.total)
            assertAmount("$label burn oneTime", expectedBurn.number("oneTime"), burnRate.oneTime)
            assertAmount("$label burn housing", expectedBurn.number("housing"), burnRate.housing)
            assertAmount("$label burn perDay", expectedBurn.number("perDay"), burnRate.perDay)
            assertEquals("$label burn start", expectedBurn.text("start"), burnRate.start.toString())

            val expectedCoverage = expected.objOrNull("cardCoverage")
            val coverage = cardCoverage(database)
            if (expectedCoverage == null) {
                assertNull("$label card coverage", coverage)
            } else {
                assertNotNull("$label card coverage", coverage)
                assertAmount("$label card itemized", expectedCoverage.number("itemized"), coverage!!.itemized)
                assertAmount("$label card paid", expectedCoverage.number("paid"), coverage.paid)
                assertAmount("$label card notItemizedYet", expectedCoverage.number("notItemizedYet"), coverage.notItemizedYet)
            }
        }
    }

    @Test
    fun `rent is expected from history, and the runway takes it off on each due day`() {
        forEachHistory { label, expected, database ->
            val expectedRent = expected.obj("rent")
            val payments = housingPayments(database, today)
            assertPayments("$label rent", expectedRent.list("payments").objects(), payments)
            if (payments.isNotEmpty()) {
                assertEquals("$label rent in words", expectedRent.text("description"), describeHousingPayments(payments, ::formatMoney))
            }
            val expectedDates = expectedRent.list("dates").map { dates -> dates.let { list -> (list as kotlinx.serialization.json.JsonArray).texts() } }
            assertEquals("$label rent dates", expectedDates, payments.map { payment -> housingPaymentDates(payment, today, today.plusDays(40)).map { it.toString() } })

            val burnRate = recentBurnRate(database, today, 30)
            for (expectedRunway in expected.list("runways").objects()) {
                val spendable = expectedRunway.number("spendable")
                val where = "$label runway on $spendable"
                val runway = spendableRunway(database, spendable, burnRate, today)
                val webRunway = expectedRunway.objOrNull("runway")
                if (webRunway == null) {
                    assertNull(where, runway)
                    continue
                }
                assertNotNull(where, runway)
                assertEquals("$where days", webRunway.numberOrNull("days")?.toInt(), runway!!.days)
                assertEquals("$where runs out on", webRunway.textOrNull("runsOutOn"), runway.runsOutOn?.toString())
                assertEquals("$where more than", webRunway.numberOrNull("moreThanDays")?.toInt(), runway.moreThanDays)
                assertPayments("$where payments", webRunway.list("payments").objects(), runway.payments)
            }
        }
    }

    @Test
    fun `the forecast sees the rent as a bill and leaves housing out of everyday spending`() {
        forEachHistory { label, expected, database ->
            assertForecast("$label forecast", expected.obj("forecast"), forecastSpendable(database, today))

            val expectedAlert = expected.objOrNull("forecastAlert")
            val alert = forecastAlert(database, today)
            if (expectedAlert == null) {
                assertNull("$label alert", alert)
            } else {
                assertNotNull("$label alert", alert)
                assertEquals("$label alert message", expectedAlert.text("message"), alert!!.message)
            }
        }
    }

    @Test
    fun `recurring charges still see rent when it is set apart`() {
        forEachHistory { label, expected, database ->
            val expectedItems = expected.list("recurring").objects()
            val items = findRecurring(database, today)
            assertEquals("$label keys", expectedItems.map { it.text("key") }, items.map { it.key })
            for ((index, expectedItem) in expectedItems.withIndex()) {
                val item = items[index]
                val where = "$label ${item.key}"
                assertEquals("$where category", expectedItem.text("category"), item.category)
                assertEquals("$where cadence", expectedItem.text("cadence"), item.cadence)
                assertAmount("$where latestAmount", expectedItem.number("latestAmount"), item.latestAmount)
                assertEquals("$where nextDate", expectedItem.text("nextDate"), item.nextDate.toString())
                assertEquals("$where lastDate", expectedItem.text("lastDate"), item.lastDate.toString())
                assertEquals("$where isLapsed", expectedItem.flag("isLapsed"), item.isLapsed)
                assertEquals("$where isOverdue", expectedItem.flag("isOverdue"), item.isOverdue)
                assertEquals("$where transactions", expectedItem.list("transactionIds").texts(), item.transactionIds)
            }
        }
    }

    @Test
    fun `budgets leave housing out of All spending, and a Housing budget tracks it`() {
        forEachHistory { label, expected, database ->
            for (entry in expected.list("budgets").objects()) {
                val month = YearMonth.parse(entry.text("month"))
                val budgets = budgetsOf(entry.obj("limits"))
                assertProgress("$label $month with ${budgets.categories.keys}", entry.obj("progress"), budgetProgress(database, budgets, month, today))
            }
        }

        // The Housing budget counts the rent, the split's Housing part and the returned deposit: 1200 + 100 − 300.
        val apart = histories.first { !it.flag("housingIsRegular") }
        val november = apart.list("budgets").objects().first { it.text("month") == "2026-11" && it.obj("limits").obj("categories").containsKey("Housing") }
        val housingRow = november.obj("progress").list("categories").objects().first { it.text("name") == "Housing" }
        assertAmount("Housing budget", 1000.0, housingRow.number("spent"))
    }

    @Test
    fun `the digest says what was set apart`() {
        forEachHistory { label, expected, database ->
            for (entry in expected.list("digests").objects()) {
                assertDigest("$label digest on ${entry.text("today")}", entry.obj("digest"), weeklyDigest(database, LocalDate.parse(entry.text("today"))))
            }
        }
        assertEquals(
            web.list("histories").objects().first().list("setApartSentences").texts(),
            listOf(setApartSentence(0.0, 0.0), setApartSentence(389.0, 0.0), setApartSentence(0.0, 1200.0), setApartSentence(389.0, 1200.0)),
        )
    }

    @Test
    fun `a landlord's page shows its housing apart`() {
        forEachHistory { label, expected, database ->
            for (webMerchant in expected.list("merchants").objects()) {
                val detail = merchantDetail(database, webMerchant.text("key"))
                val where = "$label ${webMerchant.text("key")}"
                assertNotNull(where, detail)
                assertEquals("$where merchant", webMerchant.text("merchant"), detail!!.merchant)
                assertEquals("$where category", webMerchant.text("category"), detail.category)
                assertAmount("$where total", webMerchant.number("total"), detail.total)
                assertAmount("$where oneTime", webMerchant.number("oneTime"), detail.oneTime)
                assertAmount("$where housing", webMerchant.number("housing"), detail.housing)
                assertEquals("$where count", webMerchant.whole("count"), detail.count)
                assertAmount("$where averageTicket", webMerchant.number("averageTicket"), detail.averageTicket)
                assertEquals("$where firstDate", webMerchant.text("firstDate"), detail.firstDate.toString())
                assertEquals("$where lastDate", webMerchant.text("lastDate"), detail.lastDate.toString())
                assertEquals("$where rank", webMerchant.whole("rank"), detail.rank)
                assertEquals("$where merchantCount", webMerchant.whole("merchantCount"), detail.merchantCount)
                assertEquals("$where transactions", webMerchant.list("transactionIds").texts(), detail.transactions.map { it.id })
                val months = webMerchant.list("byMonth").objects()
                assertEquals("$where months", months.map { it.text("month") }, detail.byMonth.map { it.month.toString() })
                for ((index, month) in months.withIndex()) assertAmount("$where ${detail.byMonth[index].month} total", month.number("total"), detail.byMonth[index].total)
            }
        }
    }

    @Test
    fun `type housing finds housing, and type spend doesn't while it is set apart`() {
        forEachHistory { label, expected, database ->
            for (search in expected.list("searches").objects()) {
                val parsed = parseSearch(search.text("query"))
                val found = database.transactions.filter { matchesSearch(it, parsed, database) }.map { it.id }
                assertEquals("$label ${search.text("query")}", search.list("ids").texts(), found)
            }
        }

        val apart = histories.first { !it.flag("housingIsRegular") }
        val regular = histories.first { it.flag("housingIsRegular") }
        fun ids(history: JsonObject, query: String) = history.list("searches").objects().first { it.text("query") == query }.list("ids").texts()
        assertTrue("housing is found while set apart", "a-rent0" in ids(apart, "type:housing"))
        assertTrue("and not counted as spending then", "a-rent0" !in ids(apart, "type:spend"))
        assertTrue("housing is plain spending once counted", "a-rent0" in ids(regular, "type:spend"))
        assertTrue("and type:housing finds nothing", ids(regular, "type:housing").isEmpty())
    }

    @Test
    fun `the year in review and the money flow keep housing apart`() {
        forEachHistory { label, expected, database ->
            val webYear = expected.objOrNull("year")
            val review = yearInReview(database, Year.of(2026), today)
            if (webYear == null) {
                assertNull("$label year", review)
            } else {
                assertNotNull("$label year", review)
                assertAmount("$label year spent", webYear.number("spent"), review!!.spent)
                assertAmount("$label year moneyIn", webYear.number("moneyIn"), review.moneyIn)
                assertAmount("$label year net", webYear.number("net"), review.net)
                assertAmount("$label year oneTime", webYear.number("oneTime"), review.oneTime)
                assertAmount("$label year housing", webYear.number("housing"), review.housing)
                assertEquals("$label year purchaseCount", webYear.whole("purchaseCount"), review.purchaseCount)
                assertAmount("$label year subscriptions paid", webYear.number("subscriptionsPaidInYear"), review.subscriptions.paidInYear)
                val months = webYear.list("months").objects()
                assertEquals("$label year months", months.map { it.text("month") }, review.months.map { it.month.toString() })
                for ((index, month) in months.withIndex()) {
                    assertAmount("$label ${review.months[index].month} spent", month.number("spent"), review.months[index].spent)
                    assertAmount("$label ${review.months[index].month} housing", month.number("housing"), review.months[index].housing)
                }
            }

            val webFlow = expected.obj("flow")
            val flow = moneyFlow(database, database.transactions)
            assertAmount("$label flow spent", webFlow.number("spent"), flow.spent)
            assertAmount("$label flow oneTime", webFlow.number("oneTime"), flow.oneTime)
            assertAmount("$label flow housing", webFlow.number("housing"), flow.housing)
            assertAmount("$label flow total", webFlow.number("total"), flow.total)
            val uses = webFlow.list("uses").objects()
            assertEquals("$label flow uses", uses.map { it.text("label") }, flow.uses.map { it.label })
            for ((index, use) in uses.withIndex()) {
                assertAmount("$label flow ${flow.uses[index].label}", use.number("value"), flow.uses[index].value)
                assertEquals("$label flow ${flow.uses[index].label} hatched", use["hatched"]?.toString() == "true", flow.uses[index].hatched)
            }
        }
    }

    @Test
    fun `a rent charged twice is still a possible duplicate`() {
        forEachHistory { label, expected, database ->
            val webItems = expected.list("anomalies").objects()
            val items = findAnomalies(database, today)
            assertEquals("$label anomaly ids", webItems.map { it.text("id") }, items.map { it.id })
            for ((index, item) in webItems.withIndex()) {
                assertEquals("$label ${items[index].id} message", item.text("message"), items[index].message)
                assertAmount("$label ${items[index].id} amount", item.number("amount"), items[index].amount)
            }
        }
        val twice = histories.first { it.text("name").startsWith("rent on the 31st") && !it.flag("housingIsRegular") }
        assertTrue("the double rent is found", twice.list("anomalies").objects().any { it.text("type") == "duplicate" })
    }

    @Test
    fun `the morning summary leaves housing out unless the setting says it counts`() {
        val messages = web.list("mornings").objects()
        assertTrue("both settings, and a missing one", messages.map { it.text("settingWritten") }.toSet() == setOf("true", "false", "missing"))
        for (entry in messages) {
            val history = histories.first { it.text("history") == entry.text("history") && it.flag("housingIsRegular") == entry.flag("housingIsRegular") }
            val database = MadeUpDatabase(history.obj("input")).database
            val budgets = budgetsOf(entry.obj("budgets"))
            for (morning in entry.list("mornings").objects()) {
                val day = LocalDate.parse(morning.text("today"))
                val where = "${entry.text("history")} (setting ${entry.text("settingWritten")}) on $day"
                val discreet = morningMessage(database, budgets, day, showAmounts = false)
                assertEquals("$where discreet title", morning.obj("discreet").text("title"), discreet.title)
                assertEquals("$where discreet body", morning.obj("discreet").text("body"), discreet.body)
                val detailed = morningMessage(database, budgets, day, showAmounts = true)
                assertEquals("$where detailed title", morning.obj("detailed").text("title"), detailed.title)
                assertEquals("$where detailed body", morning.obj("detailed").text("body"), detailed.body)
            }
        }
    }

    @Test
    fun `a split with a Housing part is not taken for the rent`() {
        // Mover Co on Nov 12 is $100 Housing and $150 Shopping; the real rent (Maple Apartments, the 1st) is found
        // by findRecurring, so nothing is guessed on top of it.
        val history = histories.first { it.text("history").startsWith("rent on the 1st") && !it.flag("housingIsRegular") }
        val payments = housingPayments(MadeUpDatabase(history.obj("input")).database, today)
        assertEquals(listOf("Maple Apartments"), payments.map { it.merchant })
        assertTrue(payments.none { it.isGuess })
    }

    @Test
    fun `moving a purchase into or out of Housing re-derives its kind and never writes the derived kind`() {
        val history = histories.first { it.text("history").startsWith("rent on the 1st") && !it.flag("housingIsRegular") }
        fun built(vararg edits: Edit) = MadeUpDatabase(history.obj("input"), listOf(PendingChange(Change("2026-11-20T10:00:00.000Z", edits.toList()), localId = "x", unsent = true))).database

        // A grocery purchase moved into Housing becomes housing in memory, and keeps its saved kind.
        val intoHousing = built(Edit.category("a-g0", HOUSING_CATEGORY)).transactionsById.getValue("a-g0")
        assertEquals(Kind.HOUSING, intoHousing.parts.single().kind)
        assertEquals(Kind.SPEND, intoHousing.parts.single().storedKind)
        assertEquals(Kind.SPEND, intoHousing.kind)

        // The rent moved out of Housing is regular spending again.
        val outOfHousing = built(Edit.category("a-rent3", "Groceries")).transactionsById.getValue("a-rent3")
        assertEquals(Kind.SPEND, outOfHousing.parts.single().kind)
        assertEquals(Kind.SPEND, outOfHousing.kind)

        // Marking the rent as one-time leaves housing, and becomes a one-time purchase.
        val oneTime = built(Edit.category("a-rent3", ONE_TIME_CATEGORY)).transactionsById.getValue("a-rent3")
        assertEquals(Kind.ONE_OFF, oneTime.parts.single().kind)

        // What goes to Drive is the edit itself: no kind at all, so never "housing".
        val json = changeToJson(Change("2026-11-20T10:00:00.000Z", listOf(Edit.category("a-g0", HOUSING_CATEGORY)))).toString()
        assertTrue(json, !json.contains("\"housing\""))
    }

    private fun assertPayments(label: String, expected: List<JsonObject>, actual: List<HousingPayment>) {
        assertEquals("$label merchants", expected.map { it.text("merchant") }, actual.map { it.merchant })
        for ((index, payment) in expected.withIndex()) {
            assertAmount("$label $index amount", payment.number("amount"), actual[index].amount)
            assertEquals("$label $index cadence", payment.text("cadence"), actual[index].cadence)
            assertEquals("$label $index next date", payment.text("nextDate"), actual[index].nextDate.toString())
            assertEquals("$label $index due day", payment.whole("dueDay"), actual[index].dueDay)
            assertEquals("$label $index is a guess", payment.flag("isGuess"), actual[index].isGuess)
        }
    }
}
