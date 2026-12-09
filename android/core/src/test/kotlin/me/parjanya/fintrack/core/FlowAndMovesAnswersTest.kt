// Checks the money-flow diagram (finance/Flow.kt) and the moves between accounts (finance/Moves.kt)
// against the website's answers for every month of the demo and for all time: web-answers/flow-and-moves.json.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.moneyFlow
import me.parjanya.fintrack.core.finance.movesBetweenAccounts
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class FlowAndMovesAnswersTest {
    private val database = DemoDatabase.database
    private val web = WebAnswers.load("flow-and-moves.json")

    /** The transactions of a period as the export script names it: "all" or a month. */
    private fun transactionsOf(period: String): List<Transaction> {
        if (period == "all") return database.transactions
        val month = YearMonth.parse(period)
        return database.transactions.filter { transaction -> transaction.month == month }
    }

    @Test
    fun `the money-flow diagram matches for every period`() {
        for (expected in web.list("periods").objects()) {
            val period = expected.text("period")
            val flow = moneyFlow(database, transactionsOf(period))
            val expectedFlow = expected.obj("flow")

            assertAmount("$period total", expectedFlow.number("total"), flow.total)
            assertAmount("$period spent", expectedFlow.number("spent"), flow.spent)
            assertAmount("$period oneTime", expectedFlow.number("oneTime"), flow.oneTime)
            assertAmount("$period housing", expectedFlow.number("housing"), flow.housing)

            val expectedSources = expectedFlow.list("sources").objects()
            assertEquals("$period source labels", expectedSources.map { it.text("label") }, flow.sources.map { it.label })
            for ((index, expectedNode) in expectedSources.withIndex()) {
                assertAmount("$period source ${flow.sources[index].label}", expectedNode.number("value"), flow.sources[index].value)
                assertEquals("$period source ${flow.sources[index].label} muted", expectedNode.flag("muted"), flow.sources[index].muted)
            }

            val expectedUses = expectedFlow.list("uses").objects()
            assertEquals("$period use labels", expectedUses.map { it.text("label") }, flow.uses.map { it.label })
            for ((index, expectedNode) in expectedUses.withIndex()) {
                val node = flow.uses[index]
                assertAmount("$period use ${node.label}", expectedNode.number("value"), node.value)
                assertEquals("$period use ${node.label} muted", expectedNode.flag("muted"), node.muted)
                assertEquals("$period use ${node.label} kept", expectedNode.flag("kept"), node.kept)
                assertEquals("$period use ${node.label} hatched", expectedNode.flag("hatched"), node.hatched)
            }
        }
    }

    @Test
    fun `moves between accounts match for every period`() {
        for (expected in web.list("periods").objects()) {
            val period = expected.text("period")
            val moves = movesBetweenAccounts(database, transactionsOf(period))
            val expectedMoves = expected.list("moves").objects()

            assertEquals("$period routes in order", expectedMoves.map { "${it.text("from")}>${it.text("to")}" }, moves.map { "${it.from}>${it.to}" })
            for ((index, expectedMove) in expectedMoves.withIndex()) {
                val move = moves[index]
                val label = "$period ${move.from}>${move.to}"
                assertEquals("$label kind", Kind.fromWireName(expectedMove.text("kind")), move.kind)
                assertAmount("$label total", expectedMove.number("total"), move.total)
                assertEquals("$label count", expectedMove.whole("count"), move.count)
                assertEquals("$label lastDate", expectedMove.text("lastDate"), move.lastDate.toString())
            }
        }
    }
}
