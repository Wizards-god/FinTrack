// Checks the merchant page's numbers against what the website's code answers for the same data:
// web-answers/merchants.json (the demo, and small made-up databases for refunds, ties and odd spellings).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.merchantDetail
import me.parjanya.fintrack.core.finance.merchantHref
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantsAnswersTest {
    private val web = WebAnswers.load("merchants.json")

    @Test
    fun `links are written the same way`() {
        for (expected in web.list("hrefs").objects()) {
            val name = expected.text("name")
            assertEquals("merchantHref(\"$name\")", expected.text("href"), merchantHref(name))
        }
    }

    @Test
    fun `every merchant of the demo matches`() {
        assertDetails("demo", DemoDatabase.database, web.list("demo").objects())
    }

    @Test
    fun `the made-up databases match`() {
        val madeUpDatabases = web.list("madeUp").objects()
        assertTrue("some made-up databases", madeUpDatabases.isNotEmpty())
        for (madeUp in madeUpDatabases) {
            val made = MadeUpDatabase(madeUp.obj("input"))
            assertDetails(made.name, made.database, madeUp.list("answers").objects())
        }
    }

    /** Checks merchantDetail for each key against the website's answer, field by field. */
    private fun assertDetails(label: String, database: Database, answers: List<JsonObject>) {
        for (answer in answers) {
            val key = answer.text("key")
            val where = "$label / \"$key\""
            val expected = answer.objOrNull("detail")
            val detail = merchantDetail(database, key)

            if (expected == null) {
                assertNull("$where should find nothing", detail)
                continue
            }
            assertNotNull("$where should be found", detail)
            detail!!

            assertEquals("$where key", expected.text("key"), detail.key)
            assertEquals("$where merchant", expected.text("merchant"), detail.merchant)
            assertEquals("$where category", expected.text("category"), detail.category)
            assertEquals("$where group", expected.text("group"), detail.group)
            assertAmount("$where total", expected.number("total"), detail.total)
            assertAmount("$where oneTime", expected.number("oneTime"), detail.oneTime)
            assertAmount("$where housing", expected.number("housing"), detail.housing)
            assertEquals("$where count", expected.whole("count"), detail.count)
            assertAmount("$where averageTicket", expected.number("averageTicket"), detail.averageTicket)
            assertAmount("$where medianTicket", expected.number("medianTicket"), detail.medianTicket)
            assertEquals("$where largest", expected.textOrNull("largest"), detail.largest?.id)
            assertEquals("$where firstDate", expected.text("firstDate"), detail.firstDate.toString())
            assertEquals("$where lastDate", expected.text("lastDate"), detail.lastDate.toString())

            val expectedGap = expected.numberOrNull("averageDaysBetween")
            if (expectedGap == null) assertNull("$where averageDaysBetween", detail.averageDaysBetween)
            else assertAmount("$where averageDaysBetween", expectedGap, detail.averageDaysBetween ?: Double.NaN)

            assertAmount("$where shareOfSpending", expected.number("shareOfSpending"), detail.shareOfSpending)
            assertEquals("$where rank", expected.whole("rank"), detail.rank)
            assertEquals("$where merchantCount", expected.whole("merchantCount"), detail.merchantCount)

            val expectedMonths = expected.list("byMonth").objects()
            assertEquals("$where byMonth months", expectedMonths.map { it.text("month") }, detail.byMonth.map { it.month.toString() })
            assertEquals("$where byMonth is every month of the database", database.months, detail.byMonth.map { it.month })
            for ((index, expectedMonth) in expectedMonths.withIndex()) {
                val month = detail.byMonth[index]
                assertAmount("$where ${month.month} total", expectedMonth.number("total"), month.total)
                assertEquals("$where ${month.month} count", expectedMonth.whole("count"), month.count)
            }

            assertEquals("$where transactions", expected.list("transactions").texts(), detail.transactions.map { it.id })
        }
    }
}
