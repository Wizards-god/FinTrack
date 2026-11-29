// Checks which transactions count as new ("12 new since you last looked", and a sync's "6 new since last
// night"), and the words for both.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.SeenTransactions
import me.parjanya.fintrack.core.data.idsBroughtBySync
import me.parjanya.fintrack.core.data.needsNewBaseline
import me.parjanya.fintrack.core.data.newMarksClearOnReturn
import me.parjanya.fintrack.core.data.newSinceYouLastLookedText
import me.parjanya.fintrack.core.data.transactionIdsNewSince
import me.parjanya.fintrack.core.data.shouldSaveSeenOnLeave
import me.parjanya.fintrack.core.data.syncBroughtNewText
import me.parjanya.fintrack.core.data.wasWrittenLastNight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class NewSinceTest {
    private val chicago = ZoneId.of("America/Chicago")

    // Sunday Nov 29, 2026, 8:30 am in Chicago.
    private val morning = Instant.parse("2026-11-29T14:30:00Z")

    // The copy from the night before: written about 24 hours before this morning's.
    private val lastNight = "2026-11-28T01:05:00-06:00"

    @Test
    fun `new ids are the ones that weren't seen`() {
        val seen = SeenTransactions(DataSource.DRIVE, setOf("a", "b", "c"))
        assertEquals(setOf("d", "e"), transactionIdsNewSince(seen, DataSource.DRIVE, listOf("e", "d", "a", "b", "c")))
        assertEquals(emptySet<String>(), transactionIdsNewSince(seen, DataSource.DRIVE, listOf("a", "b")))
    }

    @Test
    fun `nothing is new on the first run or for other data`() {
        assertEquals(emptySet<String>(), transactionIdsNewSince(null, DataSource.DRIVE, listOf("a", "b")))
        val seenInDemo = SeenTransactions(DataSource.DEMO, setOf("a"))
        assertEquals(emptySet<String>(), transactionIdsNewSince(seenInDemo, DataSource.DRIVE, listOf("a", "b")))
        assertTrue(needsNewBaseline(null, DataSource.DRIVE))
        assertTrue(needsNewBaseline(seenInDemo, DataSource.DRIVE))
        assertFalse(needsNewBaseline(seenInDemo, DataSource.DEMO))
    }

    @Test
    fun `a quick step out keeps the marks, a minute away clears them`() {
        assertFalse(newMarksClearOnReturn(5_000))
        assertFalse(newMarksClearOnReturn(59_999))
        assertTrue(newMarksClearOnReturn(60_000))
        assertTrue(newMarksClearOnReturn(8 * 3_600_000L))
    }

    @Test
    fun `since you last looked counts what is new`() {
        assertEquals("12 new since you last looked", newSinceYouLastLookedText(12))
        assertEquals("1 new since you last looked", newSinceYouLastLookedText(1))
        assertEquals("", newSinceYouLastLookedText(0))
    }

    @Test
    fun `a sync brings what wasn't on screen before it`() {
        assertEquals(setOf("x", "y"), idsBroughtBySync(listOf("a", "b"), listOf("y", "x", "a", "b")))
        assertEquals(emptySet<String>(), idsBroughtBySync(listOf("a", "b"), listOf("a", "b")))
        // Gone ones don't count, and nothing on screen before (the first download) brings nothing.
        assertEquals(emptySet<String>(), idsBroughtBySync(listOf("a", "b"), listOf("a")))
        assertEquals(emptySet<String>(), idsBroughtBySync(null, listOf("a", "b")))
    }

    @Test
    fun `the nightly run at 1 am counts as last night`() {
        assertEquals("6 new since last night", syncBroughtNewText(6, "2026-11-29T01:05:00-06:00", lastNight, morning, chicago))
        assertEquals("1 new since last night", syncBroughtNewText(1, "2026-11-29T01:05:00-06:00", lastNight, morning, chicago))
        // Late in the evening before is still last night; so is a run that only finished at 5:59 am.
        assertTrue(wasWrittenLastNight("2026-11-28T18:00:00-06:00", morning, chicago))
        assertTrue(wasWrittenLastNight("2026-11-29T05:59:00-06:00", morning, chicago))
    }

    @Test
    fun `any other time is the latest sync`() {
        // Yesterday afternoon, two nights ago, and this morning after 6.
        assertEquals("6 new from the latest sync", syncBroughtNewText(6, "2026-11-28T15:00:00-06:00", lastNight, morning, chicago))
        assertEquals("6 new from the latest sync", syncBroughtNewText(6, "2026-11-28T01:05:00-06:00", lastNight, morning, chicago))
        assertEquals("6 new from the latest sync", syncBroughtNewText(6, "2026-11-29T06:00:00-06:00", lastNight, morning, chicago))
        // No readable time says nothing about the night.
        assertEquals("6 new from the latest sync", syncBroughtNewText(6, "", lastNight, morning, chicago))
        assertEquals("", syncBroughtNewText(0, "2026-11-29T01:05:00-06:00", lastNight, morning, chicago))
    }

    @Test
    fun `last night is judged on this phone's clock`() {
        // 1:05 am in Chicago is 11:05 pm the evening before in Los Angeles: still last night there.
        val la = ZoneId.of("America/Los_Angeles")
        assertTrue(wasWrittenLastNight("2026-11-29T01:05:00-06:00", morning, la))
        // In Bengaluru the same run was at 12:35 pm on Sunday, so on Sunday evening it isn't last night.
        val kolkata = ZoneId.of("Asia/Kolkata")
        val sundayEveningThere = Instant.parse("2026-11-29T14:30:00Z") // 8 pm in Bengaluru
        assertFalse(wasWrittenLastNight("2026-11-29T01:05:00-06:00", sundayEveningThere, kolkata))
    }

    @Test
    fun `just after midnight, the run that has only just finished is last night`() {
        val justAfterTheRun = Instant.parse("2026-11-29T07:20:00Z") // 1:20 am in Chicago
        assertTrue(wasWrittenLastNight("2026-11-29T01:05:00-06:00", justAfterTheRun, chicago))
        // A time stamped after now is not believed.
        assertFalse(wasWrittenLastNight("2026-11-29T02:00:00-06:00", justAfterTheRun, chicago))
    }

    @Test
    fun `a copy from three days ago does not make the new ones last night's`() {
        val threeDaysOld = "2026-11-26T01:05:00-06:00"
        assertEquals("18 new from the latest sync", syncBroughtNewText(18, "2026-11-29T01:05:00-06:00", threeDaysOld, morning, chicago))
    }

    @Test
    fun `a copy from the night before keeps the since last night wording`() {
        assertEquals("4 new since last night", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "2026-11-28T01:05:00-06:00", morning, chicago))
        // Just inside the 27 hours, and just outside.
        assertEquals("4 new since last night", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "2026-11-27T22:10:00-06:00", morning, chicago))
        assertEquals("4 new from the latest sync", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "2026-11-27T21:50:00-06:00", morning, chicago))
    }

    @Test
    fun `a missing or unreadable previous time is not trusted`() {
        assertEquals("4 new from the latest sync", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "", morning, chicago))
        assertEquals("4 new from the latest sync", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "not a time", morning, chicago))
    }

    @Test
    fun `a previous copy newer than the new one is not trusted`() {
        assertEquals("4 new from the latest sync", syncBroughtNewText(4, "2026-11-29T01:05:00-06:00", "2026-11-29T03:00:00-06:00", morning, chicago))
    }

    @Test
    fun `leaving saves the seen list only when the New marks were shown`() {
        // Note: this only pins the rule. The flag itself (set in AppViewModel.onNewMarksShown, cleared in
        // onAppLeft) lives in the ViewModel and is not unit tested.
        // Locked and cancelled, or opened only to add a note: nothing was drawn, so nothing is saved.
        assertFalse(shouldSaveSeenOnLeave(marksWereShown = false))
        assertTrue(shouldSaveSeenOnLeave(marksWereShown = true))
    }
}
