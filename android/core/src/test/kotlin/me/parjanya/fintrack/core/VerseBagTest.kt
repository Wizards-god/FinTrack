// Checks the verse shuffle bag (verses/VerseBag.kt) behaves as the website's drawFromBag promises:
// every verse once before any repeats, never the same verse twice in a row, and removed verses ignored.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.verses.Verse
import me.parjanya.fintrack.core.verses.drawFromBag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerseBagTest {
    private val verses = ('a'..'e').map { letter -> Verse("$letter", "Source $letter", "पाठ", "Meaning", "Lesson") }

    /** A fixed list of "random" numbers, used in turn. */
    private fun sequence(vararg numbers: Double): () -> Double {
        var next = 0
        return { numbers[next++ % numbers.size] }
    }

    @Test
    fun `every verse comes round once before any repeats`() {
        val random = sequence(0.9, 0.1, 0.5, 0.99, 0.0, 0.3)
        var seen = emptyList<String>()
        val drawn = mutableListOf<String>()
        repeat(verses.size) {
            val draw = drawFromBag(verses, seen, random)!!
            drawn.add(draw.verse.id)
            seen = draw.seenIds
        }
        assertEquals(verses.map { it.id }.toSet(), drawn.toSet())
        assertEquals(drawn, seen)
    }

    @Test
    fun `a refilled bag never starts with the verse just shown`() {
        val everyIdEndingWithC = listOf("a", "b", "d", "e", "c")
        for (number in listOf(0.0, 0.25, 0.5, 0.75, 0.999)) {
            val draw = drawFromBag(verses, everyIdEndingWithC, sequence(number))!!
            assertNotEquals("c", draw.verse.id)
            assertEquals(listOf(draw.verse.id), draw.seenIds)
        }
    }

    @Test
    fun `ids of removed verses and repeats are ignored`() {
        val draw = drawFromBag(verses, listOf("gone", "a", "a", "b"), sequence(0.0))!!
        assertEquals("c", draw.verse.id)
        assertEquals(listOf("a", "b", "c"), draw.seenIds)
    }

    @Test
    fun `one verse can show again and none gives nothing`() {
        val single = verses.take(1)
        assertEquals("a", drawFromBag(single, listOf("a"), sequence(0.5))!!.verse.id)
        assertNull(drawFromBag(emptyList(), emptyList(), sequence(0.5)))
    }
}
