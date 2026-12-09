// Checks finance/Year.kt against what the website's year.js answers for the same data:
// web-answers/year.json (the demo, the small made-up databases of the other sections, the histories
// with subscriptions, and histories made for this section that choose "today").
//
// Every database is asked about every year it has data for and the years around it. The website's
// answer for each is compared field by field, the sentences word for word.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.YearMonthRow
import me.parjanya.fintrack.core.finance.YearReview
import me.parjanya.fintrack.core.finance.YearSubscription
import me.parjanya.fintrack.core.finance.yearInReview
import me.parjanya.fintrack.core.finance.yearsWithData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Year

class YearAnswersTest {
    private val web = WebAnswers.load("year.json")
    private val datasets = web.list("datasets").objects()

    @Test
    fun `the years with data are the same, newest first`() {
        for (dataset in datasets) {
            val database = yearDatabaseOf(dataset)
            val expected = dataset.list("yearsWithData").texts().map { text -> Year.of(text.toInt()) }
            assertEquals("${dataset.text("name")} years with data", expected, yearsWithData(database))
        }
    }

    @Test
    fun `the year in review matches for every database and every year`() {
        var reviewsChecked = 0
        for (dataset in datasets) {
            val database = yearDatabaseOf(dataset)
            val today = localDateOf(dataset.text("today"))
            for (expected in dataset.list("years").objects()) {
                val year = Year.of(expected.text("year").toInt())
                val label = "${dataset.text("name")} / $year"

                val review = yearInReview(database, year, today)
                val expectedReview = expected.objOrNull("review")
                if (expectedReview == null) {
                    assertNull("$label should have no review", review)
                } else {
                    assertNotNull("$label should have a review", review)
                    yearAssertReview(label, database, expectedReview, review!!)
                    reviewsChecked++
                }
            }
        }
        assertTrue("many reviews should have been compared", reviewsChecked > 100)
    }

    @Test
    fun `the answers reach the branches the review has`() {
        // A guard on the test data: if the made-up histories stopped reaching a branch, the comparison would prove less.
        val reviews = datasets.flatMap { dataset -> dataset.list("years").objects().mapNotNull { it.objOrNull("review") } }
        assertTrue(reviews.any { it.flag("startsMidYear") })
        assertTrue(reviews.any { it.flag("isComplete") })
        assertTrue(reviews.any { !it.flag("isComplete") })
        assertTrue(reviews.any { it.objOrNull("previousYear") != null })
        assertTrue(reviews.any { it.objOrNull("previousYear")?.flag("isSameSpan") == true })
        assertTrue(reviews.any { it.objOrNull("previousYear")?.flag("isSameSpan") == false })
        assertTrue(reviews.any { it.objOrNull("previousYear")?.let { previous -> previous.numberOrNull("spentChangePercent") == null } == true })
        assertTrue(reviews.any { it.objOrNull("biggestMonth") == null })
        assertTrue(reviews.any { it.objOrNull("quietestMonth") == null })
        assertTrue(reviews.any { it.objOrNull("busiestWeekday") == null })
        assertTrue(reviews.any { it.obj("subscriptions").list("lapsed").isNotEmpty() })
        assertTrue(reviews.any { it.obj("subscriptions").list("startedInYear").isNotEmpty() })
        assertTrue(reviews.any { it.list("topCategories").size == 8 })
        assertTrue(reviews.any { it.list("topMerchants").size == 10 })
        assertTrue(reviews.any { it.whole("dayCount") == 1 })
        assertTrue(reviews.any { it.list("oneTimePurchases").isNotEmpty() })
    }

    /** Checks one review against the website's, field by field. */
    private fun yearAssertReview(label: String, database: Database, expected: JsonObject, actual: YearReview) {
        assertEquals("$label year", expected.text("year").toInt(), actual.year.value)
        assertEquals("$label coveredFrom", expected.text("coveredFrom"), actual.coveredFrom.toString())
        assertEquals("$label coveredTo", expected.text("coveredTo"), actual.coveredTo.toString())
        assertEquals("$label dayCount", expected.whole("dayCount"), actual.dayCount)
        assertEquals("$label startsMidYear", expected.flag("startsMidYear"), actual.startsMidYear)
        assertEquals("$label isComplete", expected.flag("isComplete"), actual.isComplete)

        assertAmount("$label spent", expected.number("spent"), actual.spent)
        assertAmount("$label moneyIn", expected.number("moneyIn"), actual.moneyIn)
        assertAmount("$label net", expected.number("net"), actual.net)
        assertEquals("$label purchaseCount", expected.whole("purchaseCount"), actual.purchaseCount)
        assertAmount("$label averagePerDay", expected.number("averagePerDay"), actual.averagePerDay)

        assertAmount("$label oneTime", expected.number("oneTime"), actual.oneTime)
        assertAmount("$label housing", expected.number("housing"), actual.housing)
        val expectedOneTime = expected.list("oneTimePurchases").objects()
        assertEquals("$label one-time purchase ids", expectedOneTime.map { it.text("id") }, actual.oneTimePurchases.map { it.id })
        for ((index, expectedPurchase) in expectedOneTime.withIndex()) {
            val oneTimePurchase = actual.oneTimePurchases[index]
            assertEquals("$label one-time ${oneTimePurchase.id} date", expectedPurchase.text("date"), oneTimePurchase.date.toString())
            assertEquals("$label one-time ${oneTimePurchase.id} merchant", expectedPurchase.text("merchant"), oneTimePurchase.merchant)
            assertAmount("$label one-time ${oneTimePurchase.id} amount", expectedPurchase.number("amount"), oneTimePurchase.amount)
            assertEquals("$label one-time ${oneTimePurchase.id} wasCategory", expectedPurchase.text("wasCategory"), oneTimePurchase.wasCategory)
        }

        yearAssertMonths(label, expected.list("months").objects(), actual.months)
        yearAssertMonthOrNull("$label biggestMonth", expected.objOrNull("biggestMonth"), actual.biggestMonth)
        yearAssertMonthOrNull("$label quietestMonth", expected.objOrNull("quietestMonth"), actual.quietestMonth)

        yearAssertTopCategories(label, expected, actual)
        yearAssertTopMerchants(label, expected, actual)
        yearAssertMostVisited(label, expected, actual)

        val expectedBiggestPurchaseId = expected.textOrNull("biggestPurchase")
        assertEquals("$label biggestPurchase", expectedBiggestPurchaseId, actual.biggestPurchase?.id)
        if (expectedBiggestPurchaseId != null) {
            assertEquals("$label biggestPurchase is the database's transaction", database.transactionsById.getValue(expectedBiggestPurchaseId), actual.biggestPurchase)
        }

        yearAssertBusiestWeekday(label, expected, actual)
        assertEquals("$label quietDayCount", expected.whole("quietDayCount"), actual.quietDayCount)
        yearAssertSubscriptions(label, expected.obj("subscriptions"), actual)
        yearAssertPreviousYear(label, expected, actual)

        assertEquals("$label funFacts", expected.list("funFacts").texts(), actual.funFacts)
    }

    private fun yearAssertMonths(label: String, expected: List<JsonObject>, actual: List<YearMonthRow>) {
        assertEquals("$label month rows", expected.map { it.text("month") }, actual.map { it.month.toString() })
        for ((index, expectedRow) in expected.withIndex()) {
            val row = actual[index]
            assertAmount("$label ${row.month} spent", expectedRow.number("spent"), row.spent)
            assertAmount("$label ${row.month} oneTime", expectedRow.number("oneTime"), row.oneTime)
            assertAmount("$label ${row.month} housing", expectedRow.number("housing"), row.housing)
            assertAmount("$label ${row.month} moneyIn", expectedRow.number("moneyIn"), row.moneyIn)
            assertEquals("$label ${row.month} isFull", expectedRow.flag("isFull"), row.isFull)
        }
    }

    private fun yearAssertMonthOrNull(what: String, expected: JsonObject?, actual: YearMonthRow?) {
        if (expected == null) {
            assertNull("$what should be none", actual)
            return
        }
        assertNotNull("$what should be there", actual)
        assertEquals("$what month", expected.text("month"), actual!!.month.toString())
        assertAmount("$what spent", expected.number("spent"), actual.spent)
        assertAmount("$what moneyIn", expected.number("moneyIn"), actual.moneyIn)
        assertEquals("$what isFull", expected.flag("isFull"), actual.isFull)
    }

    private fun yearAssertTopCategories(label: String, expected: JsonObject, actual: YearReview) {
        val expectedList = expected.list("topCategories").objects()
        assertEquals("$label top categories", expectedList.map { it.text("category") }, actual.topCategories.map { it.category })
        for ((index, expectedCategory) in expectedList.withIndex()) {
            val category = actual.topCategories[index]
            assertEquals("$label ${category.category} group", expectedCategory.text("group"), category.group)
            assertAmount("$label ${category.category} amount", expectedCategory.number("amount"), category.amount)
            assertAmount("$label ${category.category} share", expectedCategory.number("share"), category.share)
        }
    }

    private fun yearAssertTopMerchants(label: String, expected: JsonObject, actual: YearReview) {
        val expectedList = expected.list("topMerchants").objects()
        assertEquals("$label top merchants", expectedList.map { it.text("key") }, actual.topMerchants.map { it.key })
        for ((index, expectedMerchant) in expectedList.withIndex()) {
            val merchant = actual.topMerchants[index]
            assertEquals("$label ${merchant.key} merchant", expectedMerchant.text("merchant"), merchant.merchant)
            assertAmount("$label ${merchant.key} total", expectedMerchant.number("total"), merchant.total)
            assertEquals("$label ${merchant.key} visits", expectedMerchant.whole("visits"), merchant.visits)
            assertEquals("$label ${merchant.key} category", expectedMerchant.text("category"), merchant.category)
            assertEquals("$label ${merchant.key} group", expectedMerchant.text("group"), merchant.group)
        }
    }

    private fun yearAssertMostVisited(label: String, expected: JsonObject, actual: YearReview) {
        val expectedPlace = expected.objOrNull("mostVisited")
        val place = actual.mostVisited
        if (expectedPlace == null) {
            assertNull("$label mostVisited should be none", place)
            return
        }
        assertNotNull("$label mostVisited should be there", place)
        assertEquals("$label mostVisited key", expectedPlace.text("key"), place!!.key)
        assertEquals("$label mostVisited merchant", expectedPlace.text("merchant"), place.merchant)
        assertEquals("$label mostVisited visits", expectedPlace.whole("visits"), place.visits)
        assertAmount("$label mostVisited total", expectedPlace.number("total"), place.total)
    }

    private fun yearAssertBusiestWeekday(label: String, expected: JsonObject, actual: YearReview) {
        val expectedWeekday = expected.objOrNull("busiestWeekday")
        val weekday = actual.busiestWeekday
        if (expectedWeekday == null) {
            assertNull("$label busiestWeekday should be none", weekday)
            return
        }
        assertNotNull("$label busiestWeekday should be there", weekday)
        assertEquals("$label busiestWeekday weekday", expectedWeekday.text("weekday"), weekday!!.weekday)
        assertEquals("$label busiestWeekday name", expectedWeekday.text("name"), weekday.name)
        assertAmount("$label busiestWeekday averagePerDay", expectedWeekday.number("averagePerDay"), weekday.averagePerDay)
        assertAmount("$label busiestWeekday total", expectedWeekday.number("total"), weekday.total)
    }

    private fun yearAssertSubscriptions(label: String, expected: JsonObject, actual: YearReview) {
        val subscriptions = actual.subscriptions
        yearAssertSubscriptionList("$label subscriptions.active", expected.list("active").objects(), subscriptions.active)
        yearAssertSubscriptionList("$label subscriptions.startedInYear", expected.list("startedInYear").objects(), subscriptions.startedInYear)
        yearAssertSubscriptionList("$label subscriptions.lapsed", expected.list("lapsed").objects(), subscriptions.lapsed)
        assertAmount("$label subscriptions.yearlyCost", expected.number("yearlyCost"), subscriptions.yearlyCost)
        assertAmount("$label subscriptions.paidInYear", expected.number("paidInYear"), subscriptions.paidInYear)
    }

    private fun yearAssertSubscriptionList(what: String, expected: List<JsonObject>, actual: List<YearSubscription>) {
        assertEquals("$what keys", expected.map { it.text("key") }, actual.map { it.key })
        for ((index, expectedItem) in expected.withIndex()) {
            val item = actual[index]
            assertEquals("$what ${item.key} merchant", expectedItem.text("merchant"), item.merchant)
            assertEquals("$what ${item.key} cadence", expectedItem.text("cadence"), item.cadence)
            assertAmount("$what ${item.key} yearlyCost", expectedItem.number("yearlyCost"), item.yearlyCost)
            assertAmount("$what ${item.key} paidInYear", expectedItem.number("paidInYear"), item.paidInYear)
            assertEquals("$what ${item.key} firstDate", expectedItem.text("firstDate"), item.firstDate.toString())
            assertEquals("$what ${item.key} lastDate", expectedItem.text("lastDate"), item.lastDate.toString())
            assertEquals("$what ${item.key} startedInYear", expectedItem.flag("startedInYear"), item.startedInYear)
            assertEquals("$what ${item.key} isLapsed", expectedItem.flag("isLapsed"), item.isLapsed)
        }
    }

    private fun yearAssertPreviousYear(label: String, expected: JsonObject, actual: YearReview) {
        val expectedPrevious = expected.objOrNull("previousYear")
        val previous = actual.previousYear
        if (expectedPrevious == null) {
            assertNull("$label previousYear should be none", previous)
            return
        }
        assertNotNull("$label previousYear should be there", previous)
        assertEquals("$label previousYear year", expectedPrevious.text("year").toInt(), previous!!.year.value)
        assertEquals("$label previousYear from", expectedPrevious.text("from"), previous.from.toString())
        assertEquals("$label previousYear to", expectedPrevious.text("to"), previous.to.toString())
        assertAmount("$label previousYear spent", expectedPrevious.number("spent"), previous.spent)
        assertAmount("$label previousYear moneyIn", expectedPrevious.number("moneyIn"), previous.moneyIn)
        assertAmount("$label previousYear net", expectedPrevious.number("net"), previous.net)
        assertAmount("$label previousYear averagePerDay", expectedPrevious.number("averagePerDay"), previous.averagePerDay)
        assertEquals("$label previousYear isSameSpan", expectedPrevious.flag("isSameSpan"), previous.isSameSpan)
        val expectedPercent = expectedPrevious.numberOrNull("spentChangePercent")?.toInt()
        assertEquals("$label previousYear spentChangePercent", expectedPercent, previous.spentChangePercent)
    }
}

/**
 * The database a dataset in year.json was worked out on: the demo, a "drive" one built from the saved
 * { meta, txns }, or a "made-up" one (a demo-style database with a chosen last-sync day).
 */
fun yearDatabaseOf(dataset: JsonObject): Database {
    return when (dataset.text("kind")) {
        "made-up" -> MadeUpDatabase(dataset.obj("input")).database
        else -> databaseOfDataset(dataset)
    }
}
