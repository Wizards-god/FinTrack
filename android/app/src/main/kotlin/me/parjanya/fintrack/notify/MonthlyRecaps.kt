// Sends the monthly recap after a sync, when it is due: the first sync on or after the 1st (once the nightly
// run has written the new month) that hasn't sent last month's yet, up to the 7th. The 5 am sync calls this,
// and so does a sync in the app, so a 5 am sync that didn't happen (phone off, no signal) still gets it the
// first time the app syncs. core/notify/MonthlyRecap.kt has the words and the "is it due" rule, with tests.
//
// The month is remembered in AppPreferences (lastRecapMonth) once the recap was shown, or once it was
// skipped (after the 7th, or a month with no data), so it comes once. A recap Android refused to show
// (notifications off) isn't remembered, so the next sync that week tries again.
//
// Its own switch in Accounts, on unless switched off. Never for the demo: that data is made up.

package me.parjanya.fintrack.notify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.notify.RecapDue
import me.parjanya.fintrack.core.notify.monthlyRecap
import me.parjanya.fintrack.core.notify.monthlyRecapDue
import me.parjanya.fintrack.data.LoadedData
import java.time.LocalDate

object MonthlyRecaps {
    /** A sync in the app and the 5 am sync may finish together; one at a time keeps the recap from coming twice. */
    private val oneAtATime = Mutex()

    /**
     * Sends last month's recap from [data] if it is due. Does nothing for the demo or when the switch is off.
     * Never fails the sync: a problem here leaves the recap unsent, for the next sync to try.
     */
    suspend fun sendIfDue(app: FinTrackApplication, data: LoadedData) {
        if (data.database.source != DataSource.DRIVE) return

        try {
            oneAtATime.withLock { sendIfDueNow(app, data) }
        } catch (cancelled: CancellationException) {
            throw cancelled // being cancelled must stop the work
        } catch (_: Exception) {
            // Not remembered as sent, so the next sync tries again.
        }
    }

    private suspend fun sendIfDueNow(app: FinTrackApplication, data: LoadedData) {
        val preferences = app.preferences.values.first()
        // Switched off: nothing is remembered either, so switching it back on in the first week still brings it.
        if (!preferences.monthlyRecapEnabled) return

        when (val due = monthlyRecapDue(LocalDate.now(), preferences.lastRecapMonth, data.database.lastSyncAt)) {
            RecapDue.NotNow -> return
            is RecapDue.Skip -> app.preferences.setLastRecapMonth(due.month.toString())
            is RecapDue.Send -> {
                // A month with nothing in it has no recap, and never will: remembered as done.
                val hasRecap = monthlyRecap(data.database, due.month, showAmounts = false) != null
                val wasShown = hasRecap && app.notifier.postMonthlyRecap(data, due.month, amountsHidden = preferences.amountsHidden)
                if (!hasRecap || wasShown) app.preferences.setLastRecapMonth(due.month.toString())
            }
        }
    }
}
