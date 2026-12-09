// Checks shared by more than one test: the website's answers for totals, budget progress, a weekly digest and the
// 30-day forecast, compared field by field with what the Kotlin gives. The sections that check them on the demo
// (CoreAnswersTest, BudgetsAnswersTest, DigestAnswersTest, ForecastAnswersTest) and HousingAnswersTest all use these.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.finance.BudgetProgress
import me.parjanya.fintrack.core.finance.BudgetRow
import me.parjanya.fintrack.core.finance.SpendableForecast
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.WeeklyDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull

internal fun assertTotals(label: String, expected: JsonObject, totals: Totals) {
    assertAmount("$label spent", expected.number("spent"), totals.spent)
    assertAmount("$label oneTime", expected.number("oneTime"), totals.oneTime)
    assertAmount("$label housing", expected.number("housing"), totals.housing)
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

internal fun assertProgress(label: String, expected: JsonObject, progress: BudgetProgress) {
    assertEquals("$label month", expected.text("month"), progress.month.toString())
    assertEquals("$label isCurrentMonth", expected.flag("isCurrentMonth"), progress.isCurrentMonth)
    assertEquals("$label dayOfMonth", expected.whole("dayOfMonth"), progress.dayOfMonth)
    assertEquals("$label daysInMonth", expected.whole("daysInMonth"), progress.daysInMonth)
    assertAmount("$label paceShare", expected.number("paceShare"), progress.paceShare)
    assertAmount("$label unbudgetedSpending", expected.number("unbudgetedSpending"), progress.unbudgetedSpending)
    assertAmount("$label oneTime", expected.number("oneTime"), progress.oneTime)
    assertAmount("$label housing", expected.number("housing"), progress.housing)

    val expectedTotal = expected.objOrNull("total")
    if (expectedTotal == null) {
        assertNull("$label total row", progress.total)
    } else {
        assertNotNull("$label total row", progress.total)
        assertRow("$label total", expectedTotal, progress.total!!)
    }

    val expectedRows = expected.list("categories").objects()
    assertEquals("$label category names in order", expectedRows.map { it.text("name") }, progress.categories.map { it.name })
    for ((index, expectedRow) in expectedRows.withIndex()) {
        assertRow("$label ${progress.categories[index].name}", expectedRow, progress.categories[index])
    }
}

internal fun assertRow(label: String, expected: JsonObject, row: BudgetRow) {
    assertEquals("$label name", expected.text("name"), row.name)
    assertAmount("$label limit", expected.number("limit"), row.limit)
    assertAmount("$label spent", expected.number("spent"), row.spent)
    assertAmount("$label left", expected.number("left"), row.left)
    assertAmount("$label share", expected.number("share"), row.share)
    assertEquals("$label status", expected.text("status"), row.status.wireName)

    val expectedProjected = expected.numberOrNull("projected")
    if (expectedProjected == null) {
        assertNull("$label projected", row.projected)
    } else {
        assertNotNull("$label projected", row.projected)
        assertAmount("$label projected", expectedProjected, row.projected!!)
    }
}

/** Checks everything the website answered for one week. */
internal fun assertDigest(label: String, expected: JsonObject, actual: WeeklyDigest) {
    assertEquals("$label from", expected.text("from"), actual.from.toString())
    assertEquals("$label to", expected.text("to"), actual.to.toString())
    assertAmount("$label spent", expected.number("spent"), actual.spent)
    assertAmount("$label oneTime", expected.number("oneTime"), actual.oneTime)
    assertAmount("$label housing", expected.number("housing"), actual.housing)
    assertEquals("$label purchaseCount", expected.whole("purchaseCount"), actual.purchaseCount)

    val expectedUsualWeek = expected.numberOrNull("usualWeek")
    if (expectedUsualWeek == null) assertNull("$label usualWeek", actual.usualWeek)
    else assertAmount("$label usualWeek", expectedUsualWeek, actual.usualWeek ?: Double.NaN)

    val expectedChange = expected.numberOrNull("changePercent")
    assertEquals("$label changePercent", expectedChange?.toInt(), actual.changePercent)

    val expectedTop = expected.list("topCategories").objects()
    assertEquals("$label top categories", expectedTop.map { it.text("category") }, actual.topCategories.map { it.category })
    for ((index, top) in expectedTop.withIndex()) {
        assertEquals("$label top group", top.text("group"), actual.topCategories[index].group)
        assertAmount("$label top amount", top.number("amount"), actual.topCategories[index].amount)
    }

    assertEquals("$label biggestPurchase", expected.textOrNull("biggestPurchase"), actual.biggestPurchase?.id)

    val expectedUpcoming = expected.list("upcoming").objects()
    assertEquals("$label upcoming", expectedUpcoming.map { it.text("key") }, actual.upcoming.map { it.charge.key })
    for ((index, item) in expectedUpcoming.withIndex()) {
        val charge = actual.upcoming[index]
        assertEquals("$label upcoming merchant", item.text("merchant"), charge.charge.merchant)
        assertAmount("$label upcoming latestAmount", item.number("latestAmount"), charge.charge.latestAmount)
        assertEquals("$label upcoming nextDate", item.text("nextDate"), charge.charge.nextDate.toString())
        assertEquals("$label upcoming daysUntil", item.whole("daysUntil"), charge.daysUntil)
    }

    anomaliesAssertItems("$label anomalies", expected.list("anomalies"), actual.anomalies)
    assertEquals("$label headline", expected.text("headline"), actual.headline)
    assertEquals("$label lines", expected.list("lines").texts(), actual.lines)
}

internal fun assertForecast(label: String, expected: JsonObject, actual: SpendableForecast) {
    assertAmount("$label start", expected.number("start"), actual.start)
    assertEquals("$label today", expected.text("today"), actual.today.toString())
    assertEquals("$label days", expected.whole("days"), actual.days)
    assertAmount("$label endValue", expected.number("endValue"), actual.endValue)
    assertAmount("$label dailySpend", expected.number("dailySpend"), actual.dailySpend)
    assertEquals("$label historyDays", expected.whole("historyDays"), actual.historyDays)

    val expectedLowest = expected.obj("lowest")
    assertEquals("$label lowest date", expectedLowest.text("date"), actual.lowest.date.toString())
    assertAmount("$label lowest value", expectedLowest.number("value"), actual.lowest.value)

    val expectedPath = expected.list("path").objects()
    assertEquals("$label path length", expectedPath.size, actual.path.size)
    for ((index, expectedPoint) in expectedPath.withIndex()) {
        val point = actual.path[index]
        val where = "$label day $index"
        assertEquals("$where date", expectedPoint.text("date"), point.date.toString())
        assertAmount("$where value", expectedPoint.number("value"), point.value)
        assertAmount("$where low", expectedPoint.number("low"), point.low)
        assertAmount("$where high", expectedPoint.number("high"), point.high)

        val expectedEvents = expectedPoint.list("events").objects()
        assertEquals("$where event labels", expectedEvents.map { it.text("label") }, point.events.map { it.label })
        for ((eventIndex, expectedEvent) in expectedEvents.withIndex()) {
            assertAmount("$where event $eventIndex amount", expectedEvent.number("amount"), point.events[eventIndex].amount)
        }
    }

    val expectedBills = expected.list("bills").objects()
    assertEquals("$label bill merchants", expectedBills.map { it.text("merchant") }, actual.bills.map { it.merchant })
    assertEquals("$label bill dates", expectedBills.map { it.text("date") }, actual.bills.map { it.date.toString() })
    for ((index, expectedBill) in expectedBills.withIndex()) {
        assertAmount("$label bill $index amount", expectedBill.number("amount"), actual.bills[index].amount)
    }

    val expectedIncome = expected.list("income").objects()
    assertEquals("$label income labels", expectedIncome.map { it.text("label") }, actual.income.map { it.label })
    assertEquals("$label income dates", expectedIncome.map { it.text("date") }, actual.income.map { it.date.toString() })
    for ((index, expectedDeposit) in expectedIncome.withIndex()) {
        assertAmount("$label income $index amount", expectedDeposit.number("amount"), actual.income[index].amount)
    }

    val expectedWarning = expected.objOrNull("warning")
    val warning = actual.warning
    if (expectedWarning == null) {
        assertNull("$label warning", warning)
    } else {
        assertNotNull("$label warning", warning)
        assertEquals("$label warning level", expectedWarning.text("level"), warning!!.level.wireName)
        assertEquals("$label warning date", expectedWarning.text("date"), warning.date.toString())
        assertAmount("$label warning value", expectedWarning.number("value"), warning.value)
        assertEquals("$label warning message", expectedWarning.text("message"), warning.message)
        assertEquals("$label warning onlyIfSpendingRunsHigh", expectedWarning.flag("onlyIfSpendingRunsHigh"), warning.onlyIfSpendingRunsHigh)
    }
}
