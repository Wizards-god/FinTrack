// Checks the "as of" line on the widgets: its words for today, this week and longer ago, and when it
// turns amber (late by the 27-hour rule, and not hidden with "Nothing new, hide for a day").

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.format.dataFreshness
import me.parjanya.fintrack.core.format.hideLateSyncNoticeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DataFreshnessTest {
    private val chicago = ZoneId.of("America/Chicago")

    // Tuesday Nov 24, 2026, 10:00 am in Chicago.
    private val now = Instant.parse("2026-11-24T16:00:00Z")

    private fun freshness(lastSync: String, hiding: me.parjanya.fintrack.core.format.LateNoticeHiding? = null) =
        dataFreshness(lastSync, now, hiding, chicago)

    @Test
    fun `a sync that ran today is given as its time`() {
        val result = freshness("2026-11-24T02:55:00-06:00")!!
        assertEquals("as of 2:55 am", result.text)
        assertFalse(result.isLate)
    }

    @Test
    fun `an earlier day this week is given as its name`() {
        assertEquals("as of Mon", freshness("2026-11-23T02:55:00-06:00")!!.text)
        assertEquals("as of Thu", freshness("2026-11-19T02:55:00-06:00")!!.text)
    }

    @Test
    fun `a week ago or more is given as a date`() {
        assertEquals("as of Nov 17", freshness("2026-11-17T02:55:00-06:00")!!.text)
    }

    @Test
    fun `it turns amber after 27 hours`() {
        assertFalse(freshness("2026-11-23T07:30:00-06:00")!!.isLate) // 26.5 hours
        assertTrue(freshness("2026-11-23T06:30:00-06:00")!!.isLate) // 27.5 hours
    }

    @Test
    fun `hiding the late notice for a day keeps it grey`() {
        val lastSync = "2026-11-22T02:55:00-06:00"
        assertTrue(freshness(lastSync)!!.isLate)
        assertFalse(freshness(lastSync, hideLateSyncNoticeFor(lastSync, now.minusSeconds(3600)))!!.isLate)
        // Hidden for an earlier sync: this sync's notice is not hidden.
        assertTrue(freshness(lastSync, hideLateSyncNoticeFor("2026-11-20T02:55:00-06:00", now.minusSeconds(3600)))!!.isLate)
    }

    @Test
    fun `no readable time means no line`() {
        assertNull(freshness(""))
        assertNull(freshness("sometime"))
    }
}