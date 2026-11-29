// Checks the words for what is waiting on the phone: the "N changes waiting" notice and Sign out's warning.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.WaitingOnPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitingOnPhoneTest {
    @Test
    fun `the notice counts edits and notes together`() {
        assertEquals("1 change waiting on this phone", WaitingOnPhone(edits = 1).noticeSentence())
        assertEquals("4 changes waiting on this phone", WaitingOnPhone(edits = 3, notes = 1).noticeSentence())
    }

    @Test
    fun `the sign out warning names edits and notes`() {
        assertEquals(
            "3 edits and 1 note haven't reached Drive yet. Signing out deletes them.",
            WaitingOnPhone(edits = 3, notes = 1).signOutWarning(),
        )
        assertEquals("2 notes haven't reached Drive yet. Signing out deletes them.", WaitingOnPhone(notes = 2).signOutWarning())
        assertEquals("1 edit hasn't reached Drive yet. Signing out deletes it.", WaitingOnPhone(edits = 1).signOutWarning())
    }

    @Test
    fun `screenshots are counted on their own`() {
        assertEquals("2 screenshots waiting on this phone", WaitingOnPhone(screenshots = 2).noticeSentence())
        assertEquals("1 change and 3 screenshots waiting on this phone", WaitingOnPhone(edits = 1, screenshots = 3).noticeSentence())
        assertEquals(
            "1 note and 2 screenshots haven't reached Drive yet. Signing out deletes them.",
            WaitingOnPhone(notes = 1, screenshots = 2).signOutWarning(),
        )
        assertFalse(WaitingOnPhone(screenshots = 1).isNothing)
    }

    @Test
    fun `nothing waiting is nothing`() {
        assertTrue(WaitingOnPhone().isNothing)
        assertFalse(WaitingOnPhone(notes = 1).isNothing)
    }
}