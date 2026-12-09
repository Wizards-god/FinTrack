// The quiet "+ $389.00 one-time" and "+ $1,200.00 housing" lines under a widget's number: when they share a line,
// and which one is kept when the widget has room for only one.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.finance.setApartWidgetLines
import org.junit.Assert.assertEquals
import org.junit.Test

class SetApartWidgetLinesTest {
    private val oneTime = "+ \$389.00 one-time"
    private val housing = "+ \$1,200.00 housing"

    @Test
    fun `nothing set apart gives no lines`() {
        assertEquals(emptyList<String>(), setApartWidgetLines(null, null, 400, 2))
    }

    @Test
    fun `one amount is one line, with the suffix`() {
        assertEquals(listOf("$oneTime, not counted"), setApartWidgetLines(oneTime, null, 150, 2, ", not counted"))
        assertEquals(listOf("$housing, not counted"), setApartWidgetLines(null, housing, 150, 2, ", not counted"))
    }

    @Test
    fun `both share a line only when the whole text fits the width`() {
        assertEquals(listOf("$oneTime  $housing"), setApartWidgetLines(oneTime, housing, 320, 2))
        // 250dp used to be called wide enough, and cut the housing amount off.
        assertEquals(listOf(oneTime, housing), setApartWidgetLines(oneTime, housing, 250, 2))
        // The longer ", not counted" ending needs more room than the same text without it.
        assertEquals(listOf(oneTime, "$housing, not counted"), setApartWidgetLines(oneTime, housing, 320, 2, ", not counted"))
    }

    @Test
    fun `with room for one line only, housing is kept rather than dropped`() {
        assertEquals(listOf(housing), setApartWidgetLines(oneTime, housing, 150, 1))
        assertEquals(emptyList<String>(), setApartWidgetLines(oneTime, housing, 150, 0))
    }
}
