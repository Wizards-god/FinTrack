// What the whole app is showing: which database is loaded (or the welcome screen), whether a sync is
// under way, the choices made on this phone, and the month picked at the top of Overview, Activity
// and Flow.
//
// It outlives the screen being rotated or resized, so nothing is reloaded when that happens.

package me.parjanya.fintrack

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.referenceDate
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.data.AppFont
import me.parjanya.fintrack.data.PendingNote
import me.parjanya.fintrack.data.PreferenceValues
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.SavingNotAllowed
import me.parjanya.fintrack.data.WidgetColours
import me.parjanya.fintrack.data.RememberedSource
import me.parjanya.fintrack.data.drive.AccessTokenResult
import me.parjanya.fintrack.data.drive.SignInNeeded
import me.parjanya.fintrack.sync.DailySync
import me.parjanya.fintrack.widget.refreshAllWidgets
import me.parjanya.fintrack.ui.components.PeriodSelection
import me.parjanya.fintrack.ui.components.defaultPeriodSelection
import me.parjanya.fintrack.ui.theme.ThemeMode
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** What the app is showing. */
sealed interface AppState {
    /** Still finding out what was open last time. Shown for a moment, behind the splash screen. */
    data object Starting : AppState

    /** Nothing connected yet: the welcome screen. */
    data object Welcome : AppState

    /** A database is loaded and the pages are showing it. */
    data class Ready(
        val database: Database,
        val settings: AppSettings,
        /** Today on this phone's calendar. */
        val realToday: LocalDate,
        /** The day the numbers are worked out for: [realToday], or in the demo the day its history ends. */
        val today: LocalDate,
        /** The month picked in the period control. */
        val periodSelection: PeriodSelection,
    ) : AppState
}

/** What the connection to Google Drive is doing. */
sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus

    /** The last sync didn't work; [message] says why. */
    data class Failed(val message: String) : SyncStatus
}

/** Coming back to the app after this long syncs again by itself, as the website does. */
private val SYNC_AGAIN_AFTER: Duration = Duration.ofMinutes(10)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FinTrackApplication

    /** True once the app has worked out what to open; until then the splash screen stays up. */
    private val hasStarted = MutableStateFlow(false)

    /** Today on this phone, and the month picked in the period control (null until a database picks a default). */
    private val realToday = MutableStateFlow(LocalDate.now())
    private val pickedPeriod = MutableStateFlow<PeriodSelection?>(null)

    val state: StateFlow<AppState> = combine(hasStarted, app.repository.current, realToday, pickedPeriod) { started, data, today, picked ->
        when {
            !started -> AppState.Starting
            data == null -> AppState.Welcome
            else -> AppState.Ready(
                database = data.database,
                settings = data.settings,
                realToday = today,
                today = referenceDate(data.database, today),
                periodSelection = picked ?: defaultPeriodSelection(data.database, today),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppState.Starting)

    private val mutableSyncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = mutableSyncStatus.asStateFlow()

    /** Google's consent screen, waiting to be shown by the activity. Null when there is none. */
    private val mutableConsentScreen = MutableStateFlow<PendingIntent?>(null)
    val consentScreen: StateFlow<PendingIntent?> = mutableConsentScreen.asStateFlow()

    /** Notes for the nightly sync that haven't been applied yet (see data/Notes.kt). */
    val notes: StateFlow<List<PendingNote>> = app.notes.all

    /** The choices kept on this phone. Null until they have been read, so the theme never flashes the wrong way. */
    val preferences: StateFlow<PreferenceValues?> = app.preferences.values
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = null)

    init {
        viewModelScope.launch {
            when (app.preferences.values.first().rememberedSource) {
                RememberedSource.DEMO -> runCatching { app.repository.loadDemo() }
                RememberedSource.DRIVE -> {
                    // Show the copy saved on this phone straight away, then fetch the newest in the background.
                    app.repository.loadSavedCopy()
                    DailySync.schedule(app)
                    hasStarted.value = true
                    syncIfStale()
                }
                RememberedSource.NONE -> Unit
            }
            hasStarted.value = true
        }
    }

    /* ---------------------------------------------------------------------- */
    /* The demo                                                               */
    /* ---------------------------------------------------------------------- */

    /** "Try with demo data" on the welcome screen. */
    fun openDemo() {
        viewModelScope.launch {
            try {
                pickedPeriod.value = null
                app.repository.loadDemo()
                app.preferences.setRememberedSource(RememberedSource.DEMO)
            } catch (problem: Exception) {
                mutableSyncStatus.value = SyncStatus.Failed(problem.message ?: "The demo data couldn't be read.")
            }
        }
    }

    /** "Exit demo" in Accounts: back to the welcome screen. */
    fun exitDemo() {
        viewModelScope.launch {
            app.preferences.setRememberedSource(RememberedSource.NONE)
            pickedPeriod.value = null
            app.notes.forgetAll() // the demo's notes were never sent anywhere
            app.repository.closeDemo()
        }
    }

    /* ---------------------------------------------------------------------- */
    /* Google Drive                                                           */
    /* ---------------------------------------------------------------------- */

    /** "Connect Google Drive" on the welcome screen, and "Sync now" in Accounts. */
    fun syncFromDrive() {
        if (mutableSyncStatus.value == SyncStatus.Syncing) return
        mutableSyncStatus.value = SyncStatus.Syncing
        viewModelScope.launch { handleAccess(app.googleAuth.accessToken(canSave = savingAllowed())) }
    }

    /** True once you've written a note with Drive connected: every sync then asks to save as well as read. */
    private suspend fun savingAllowed(): Boolean = app.preferences.values.first().savingAllowed

    /** The activity showed Google's consent screen; this is what came back from it. */
    fun onConsentResult(consentResult: Intent?) {
        mutableConsentScreen.value = null
        viewModelScope.launch { handleAccess(app.googleAuth.accessTokenFromConsent(consentResult)) }
    }

    /** The activity has taken the consent screen to show it. */
    fun onConsentScreenShown() {
        mutableConsentScreen.value = null
    }

    private suspend fun handleAccess(access: AccessTokenResult) {
        when (access) {
            is AccessTokenResult.Granted -> download(access.token, isSecondTry = false)
            is AccessTokenResult.NeedsConsent -> mutableConsentScreen.value = access.consentScreen // syncing continues after it
            is AccessTokenResult.Failed -> mutableSyncStatus.value = SyncStatus.Failed(access.message)
        }
    }

    private suspend fun download(token: String, isSecondTry: Boolean) {
        try {
            val wasShowingDrive = app.repository.current.value?.database?.source == DataSource.DRIVE
            app.repository.syncFromDrive(token)
            if (!wasShowingDrive) pickedPeriod.value = null // first real data: start on its own newest month
            app.preferences.setRememberedSource(RememberedSource.DRIVE)
            DailySync.schedule(app)
            mutableSyncStatus.value = sendNotes(token)
        } catch (_: SignInNeeded) {
            // The token had gone stale. Drop it and try once more with a fresh one.
            app.googleAuth.forgetToken(token)
            if (isSecondTry) {
                mutableSyncStatus.value = SyncStatus.Failed("Google sign-in has expired. Try again.")
            } else {
                when (val fresh = app.googleAuth.accessToken(canSave = savingAllowed())) {
                    is AccessTokenResult.Granted -> download(fresh.token, isSecondTry = true)
                    else -> handleAccess(fresh)
                }
            }
        } catch (problem: IOException) {
            mutableSyncStatus.value = SyncStatus.Failed(problem.message ?: "Couldn't reach Google Drive.")
        } catch (problem: Exception) {
            mutableSyncStatus.value = SyncStatus.Failed(problem.message ?: "The database couldn't be read.")
        }
    }

    /**
     * Sends the notes that haven't gone yet, and forgets the ones the nightly run has applied. Answers
     * what the sync status should become: a note that can't be sent stays on the phone and is tried
     * again next time, so that's only a quiet message, never a lost note.
     */
    private suspend fun sendNotes(token: String): SyncStatus {
        if (app.notes.all.value.isEmpty()) return SyncStatus.Idle
        val folderId = app.repository.current.value?.database?.folderId.orEmpty()
        if (folderId.isEmpty()) return SyncStatus.Idle
        return try {
            app.notes.sendAndCheck(DriveClient(token), folderId)
            SyncStatus.Idle
        } catch (_: SavingNotAllowed) {
            SyncStatus.Failed("Google didn't allow FinTrack to save your note. Check that drive.file is under Data Access in Google Cloud.")
        } catch (_: IOException) {
            SyncStatus.Failed("Your note is saved on this phone and will be sent at the next sync.")
        }
    }

    /**
     * "Save note" in Review. The note is kept on this phone straight away. With Drive connected it's
     * sent now: the first time, Google asks once for permission to save (only files FinTrack creates).
     */
    fun addNote(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            app.notes.add(text)
            if (app.repository.current.value?.database?.source == DataSource.DRIVE) {
                app.preferences.setSavingAllowed(true)
                syncFromDrive()
            }
        }
    }

    /**
     * Undo on a note. One that hasn't gone yet is simply deleted; a sent one goes to Drive's trash,
     * which needs a connection.
     */
    fun undoNote(note: PendingNote) {
        viewModelScope.launch {
            if (!note.isSent) {
                app.notes.undo(note, drive = null)
                return@launch
            }
            val access = app.googleAuth.accessToken(canSave = true)
            if (access !is AccessTokenResult.Granted) {
                mutableSyncStatus.value = SyncStatus.Failed("Couldn't take the note back: Google sign-in is needed. Try Sync now first.")
                return@launch
            }
            try {
                app.notes.undo(note, DriveClient(access.token))
            } catch (_: IOException) {
                mutableSyncStatus.value = SyncStatus.Failed("Couldn't reach Drive to take the note back. Try again when you're online.")
            }
        }
    }

    /** Syncs quietly when the data on screen came from Drive and was fetched a while ago. */
    private fun syncIfStale() {
        val database = app.repository.current.value?.database ?: return
        if (database.source != DataSource.DRIVE) return
        val fetchedAt = parseTimestamp(database.fetchedAt)
        val isStale = fetchedAt == null || Duration.between(fetchedAt, Instant.now()) > SYNC_AGAIN_AFTER
        if (isStale) syncFromDrive()
    }

    /** "Sign out" in Accounts: deletes the copy on this phone and stops the daily sync. */
    fun signOut() {
        viewModelScope.launch {
            DailySync.cancel(app)
            app.preferences.setRememberedSource(RememberedSource.NONE)
            pickedPeriod.value = null
            mutableSyncStatus.value = SyncStatus.Idle
            app.preferences.setSavingAllowed(false)
            app.notes.forgetAll()
            app.repository.forgetEverything()
        }
    }

    /** Dismisses a "sync failed" message once it has been read. */
    fun clearSyncProblem() {
        mutableSyncStatus.update { status -> if (status is SyncStatus.Failed) SyncStatus.Idle else status }
    }

    /* ---------------------------------------------------------------------- */
    /* Coming back to the app                                                 */
    /* ---------------------------------------------------------------------- */

    /**
     * Called when the app comes back to the front. If the date has changed since the numbers were
     * worked out (the app was left open overnight), "today" moves on; and data that came from Drive
     * a while ago is fetched again.
     */
    fun onAppResumed() {
        realToday.value = LocalDate.now()
        if (hasStarted.value) syncIfStale()
    }

    fun selectPeriod(selection: PeriodSelection) {
        pickedPeriod.value = selection
    }

    /* ---------------------------------------------------------------------- */
    /* Choices kept on this phone                                             */
    /* ---------------------------------------------------------------------- */

    fun setAmountsHidden(hidden: Boolean) {
        viewModelScope.launch {
            app.preferences.setAmountsHidden(hidden)
            refreshAllWidgets(app) // the home-screen widgets hide their amounts too
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch { app.preferences.setThemeMode(themeMode) }
    }

    fun setUseWallpaperColors(useWallpaperColors: Boolean) {
        viewModelScope.launch { app.preferences.setUseWallpaperColors(useWallpaperColors) }
    }

    /** Phone theme or FinTrack colours for the home-screen widgets; they redraw straight away. */
    fun setWidgetColours(widgetColours: WidgetColours) {
        viewModelScope.launch {
            app.preferences.setWidgetColours(widgetColours)
            refreshAllWidgets(app)
        }
    }

    fun setFont(font: AppFont) {
        viewModelScope.launch { app.preferences.setFont(font) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setNotificationsEnabled(enabled) }
    }

    /**
     * "Send a sample now" in Accounts: posts the morning summary from the data on screen, so you can
     * see what it looks like, locked and unlocked, without waiting for 5 am.
     */
    fun sendSampleNotification() {
        val data = app.repository.current.value ?: return
        // In the demo "today" is the day its history ends; the summary is written for the morning after.
        val today = referenceDate(data.database, LocalDate.now())
        val morning = if (data.database.source == DataSource.DEMO) today.plusDays(1) else today
        app.notifier.postMorningSummary(data, morning, amountsHidden = preferences.value?.amountsHidden == true)
    }
}
