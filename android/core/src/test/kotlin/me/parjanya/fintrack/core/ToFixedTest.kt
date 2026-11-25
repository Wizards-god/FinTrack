// Checks javascriptToFixed (format/ToFixed.kt) gives the same text as the website's toFixed, ties
// included. The expected values were printed by Node: (0.15).toFixed(1) is "0.1", and so on.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.format.javascriptToFixed
import org.junit.Assert.assertEquals
import org.junit.Test

class ToFixedTest {
    @Test
    fun `rounds the exact value like JavaScript`() {
        val expected = mapOf(0.15 to "0.1", 0.35 to "0.3", 1.15 to "1.1", 2.35 to "2.4", 1.9 to "1.9", 3.0 to "3.0", 0.05 to "0.1")
        for ((value, text) in expected) {
            assertEquals("$value", text, javascriptToFixed(value, 1))
        }
    }
}
