// Checks the Spendable tile in Quick Settings: the figure as the widget writes it, nothing on the lock screen
// or under Hide amounts, "Not connected" with a tap that opens the app, and the messages after asking Android
// to add the tile.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.format.AddTileOutcome
import me.parjanya.fintrack.core.format.addTileMessage
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.lockedSpendableTileText
import me.parjanya.fintrack.core.format.spendableTileText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendableTileTest {
    private val hidden = "•••••"

    @Test
    fun `unlocked, it shows the figure the way the widget does`() {
        val tile = spendableTileText(1234.56, isPhoneLocked = false, amountsHidden = false, hiddenAmount = hidden)
        assertEquals("$1,234.56", tile.subtitle)
        assertEquals(formatBalance(1234.56), tile.subtitle)
        assertTrue(tile.isActive)
        assertTrue(tile.opensNote)
    }

    @Test
    fun `a negative figure keeps its minus sign`() {
        val tile = spendableTileText(-42.5, isPhoneLocked = false, amountsHidden = false, hiddenAmount = hidden)
        assertEquals("−$42.50", tile.subtitle)
    }

    @Test
    fun `no amount on the lock screen, even with Hide amounts off`() {
        val tile = spendableTileText(1234.56, isPhoneLocked = true, amountsHidden = false, hiddenAmount = hidden)
        assertEquals("Unlock to see", tile.subtitle)
        assertFalse(tile.subtitle.contains("$"))
        assertTrue(tile.opensNote)
    }

    @Test
    fun `locked wins over Hide amounts`() {
        val tile = spendableTileText(1234.56, isPhoneLocked = true, amountsHidden = true, hiddenAmount = hidden)
        assertEquals("Unlock to see", tile.subtitle)
    }

    @Test
    fun `Hide amounts shows the app's stand-in`() {
        val tile = spendableTileText(1234.56, isPhoneLocked = false, amountsHidden = true, hiddenAmount = hidden)
        assertEquals(hidden, tile.subtitle)
        assertTrue(tile.isActive)
    }

    @Test
    fun `nothing connected says so, and a tap opens the app instead of a note`() {
        for (locked in listOf(true, false)) {
            val tile = spendableTileText(null, isPhoneLocked = locked, amountsHidden = false, hiddenAmount = hidden)
            assertEquals("Not connected", tile.subtitle)
            assertFalse(tile.isActive)
            assertFalse(tile.opensNote)
        }
    }

    @Test
    fun `every outcome of asking to add the tile has its own message`() {
        val messages = AddTileOutcome.entries.map(::addTileMessage)
        assertEquals(messages.size, messages.toSet().size)
        assertEquals("Spendable is in Quick Settings", addTileMessage(AddTileOutcome.ADDED))
        assertTrue(messages.none { message -> message.isBlank() || message.contains("—") })
    }

    @Test
    fun `the locked text never holds a digit, whatever the figure`() {
        // The tile shows this text before the saved copy has loaded, so it must not depend on any figure.
        for (figure in listOf(0.0, 1234.56, -42.5, 9_999_999.99)) {
            val tile = spendableTileText(figure, isPhoneLocked = true, amountsHidden = false, hiddenAmount = hidden)
            assertFalse(tile.subtitle.any { character -> character.isDigit() })
        }
        assertEquals("Unlock to see", lockedSpendableTileText().subtitle)
        assertFalse(lockedSpendableTileText().subtitle.any { character -> character.isDigit() })
    }
}
