// Checks the chant index is read as the website writes it, and that the line being chanted follows the
// position in the recording (verses/VerseChants.kt).

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.verses.VerseChant
import me.parjanya.fintrack.core.verses.chantsFromJson
import me.parjanya.fintrack.core.verses.lineBeingChanted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerseChantsTest {
    private val chant = VerseChant(seconds = 7.12, lineStarts = listOf(0.0, 2.43, 5.13))

    @Test
    fun `the index is read as the website writes it`() {
        val text = """{"one": {"seconds": 9.93, "lineStarts": [0.0, 5.22]}, "two": {"lineStarts": [0.0], "seconds": 3.5, "extra": 1}}"""

        val chants = chantsFromJson(text)

        assertEquals(setOf("one", "two"), chants.keys)
        assertEquals(VerseChant(9.93, listOf(0.0, 5.22)), chants["one"])
        assertEquals(VerseChant(3.5, listOf(0.0)), chants["two"])
    }

    @Test
    fun `text that is not the index gives no chants`() {
        assertTrue(chantsFromJson("").isEmpty())
        assertTrue(chantsFromJson("<html>Not found</html>").isEmpty())
        assertTrue(chantsFromJson("""{"one": {"seconds": 9.9""").isEmpty())
        assertTrue(chantsFromJson("""{"one": {"seconds": "long"}}""").isEmpty())
    }

    @Test
    fun `the line follows the position`() {
        assertEquals(0, lineBeingChanted(chant, 0.0))
        assertEquals(0, lineBeingChanted(chant, 2.42))
        assertEquals(1, lineBeingChanted(chant, 2.43))
        assertEquals(1, lineBeingChanted(chant, 5.12))
        assertEquals(2, lineBeingChanted(chant, 5.13))
        assertEquals(2, lineBeingChanted(chant, 7.12))
    }

    @Test
    fun `a position before the start or past the end stays on the first or last line`() {
        assertEquals(0, lineBeingChanted(chant, -1.0))
        assertEquals(2, lineBeingChanted(chant, 99.0))
    }

    @Test
    fun `a chant with no line starts is all the first line`() {
        assertEquals(0, lineBeingChanted(VerseChant(5.0, emptyList()), 3.0))
    }

    @Test
    fun `every chant the website ships is readable and starts on its first line`() {
        val index = java.io.File("../../public/audio/verses/index.json")
        if (!index.exists()) return // the app can be built without the website next to it

        val chants = chantsFromJson(index.readText())

        assertTrue(chants.isNotEmpty())
        for ((id, entry) in chants) {
            assertEquals("$id starts on its first line", 0.0, entry.lineStarts.firstOrNull() ?: 0.0, 0.0)
            assertEquals("$id line starts only go forward", entry.lineStarts.sorted(), entry.lineStarts)
        }
    }
}
