// The app's process. It owns the few long-lived objects everything else shares: the preferences, the
// database repository, Google sign-in, the notifier, new builds from GitHub and the verse chant player. Each is created the first time something asks
// for it. The daily sync runs in this process too, even when no screen is open.

package me.parjanya.fintrack

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import me.parjanya.fintrack.audio.ChantPlayer
import me.parjanya.fintrack.data.AppPreferences
import me.parjanya.fintrack.data.DatabaseRepository
import me.parjanya.fintrack.data.EditQueues
import me.parjanya.fintrack.data.Notes
import me.parjanya.fintrack.data.ScreenshotQueue
import me.parjanya.fintrack.data.SeenTransactionsFile
import me.parjanya.fintrack.data.SentItems
import me.parjanya.fintrack.data.drive.GoogleAuth
import me.parjanya.fintrack.export.forgetOldReports
import me.parjanya.fintrack.notify.Notifier
import me.parjanya.fintrack.update.AppUpdates
import me.parjanya.fintrack.widget.refreshAllWidgets

class FinTrackApplication : Application() {
    val preferences: AppPreferences by lazy { AppPreferences(this) }
    val editQueues: EditQueues by lazy { EditQueues(this) }
    val sentItems: SentItems by lazy { SentItems(this) }
    val repository: DatabaseRepository by lazy { DatabaseRepository(this, editQueues, sentItems) }
    val googleAuth: GoogleAuth by lazy { GoogleAuth(this) }
    val notifier: Notifier by lazy { Notifier(this) }
    val notes: Notes by lazy { Notes(this, sentItems) }
    val screenshots: ScreenshotQueue by lazy { ScreenshotQueue(this) }
    val seenTransactions: SeenTransactionsFile by lazy { SeenTransactionsFile(this) }
    val updates: AppUpdates by lazy { AppUpdates(this) }

    /** The one player for the verse chants; it outlives any page, so a rotation never cuts a chant off. */
    val chantPlayer: ChantPlayer by lazy { ChantPlayer(this) }

    /** Work that belongs to the whole process rather than to one screen. */
    private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()

        // A PDF shared more than an hour ago has done its job: don't keep it in the cache.
        processScope.launch(Dispatchers.IO) { forgetOldReports(this@FinTrackApplication) }

        // Whenever different data is loaded (a sync, the demo, signing out), the home-screen widgets
        // redraw to match. drop(1) skips the empty value the repository starts with.
        processScope.launch {
            repository.current.drop(1).collect { refreshAllWidgets(this@FinTrackApplication) }
        }
    }
}
