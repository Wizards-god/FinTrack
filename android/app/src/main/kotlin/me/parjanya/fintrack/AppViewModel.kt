// What the whole app is showing: which database is loaded (or the welcome screen), whether a sync is
// under way, the choices made on this phone, and the month picked at the top of Overview, Activity
// and Flow.
//
// It outlives the screen being rotated or resized, so nothing is reloaded when that happens.

package me.parjanya.fintrack

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Change
import me.parjanya.fintrack.core.data.CHANGE_FORMAT_VERSION
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.SettingsChange
import me.parjanya.fintrack.core.data.FailedEdit
import me.parjanya.fintrack.core.data.WaitingOnPhone
import me.parjanya.fintrack.core.data.failedEdits
import me.parjanya.fintrack.core.data.problemWith
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.MOST_SCREENSHOTS_AT_ONCE
import me.parjanya.fintrack.core.data.keptOnPhoneMessage
import me.parjanya.fintrack.core.data.uploadedMessage
import me.parjanya.fintrack.core.data.SeenTransactions
import me.parjanya.fintrack.core.data.idsBroughtBySync
import me.parjanya.fintrack.core.data.needsNewBaseline
import me.parjanya.fintrack.core.data.newMarksClearOnReturn
import me.parjanya.fintrack.core.data.shouldSaveSeenOnLeave
import me.parjanya.fintrack.core.data.transactionIdsNewSince
import me.parjanya.fintrack.core.data.syncBroughtNewText
import me.parjanya.fintrack.core.finance.referenceDate
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.notify.monthlyRecap
import me.parjanya.fintrack.core.format.hideLateSyncNoticeFor
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.core.update.updateCheckSentence
import me.parjanya.fintrack.update.UpdateOffer
import me.parjanya.fintrack.data.AppFont
import me.parjanya.fintrack.data.IncompleteDownload
import me.parjanya.fintrack.data.PendingNote
import me.parjanya.fintrack.data.QueuedScreenshot
import me.parjanya.fintrack.data.UploadProgress
import me.parjanya.fintrack.data.SyncCancelled
import me.parjanya.fintrack.data.PreferenceValues
import me.parjanya.fintrack.data.drive.DownloadedFile
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.SavingNotAllowed
import me.parjanya.fintrack.data.WidgetColours
import me.parjanya.fintrack.data.RememberedSource
import me.parjanya.fintrack.data.drive.AccessTokenResult
import me.parjanya.fintrack.data.drive.SignInNeeded
import me.parjanya.fintrack.notify.HeadsUps
import me.parjanya.fintrack.notify.MonthlyRecaps
import me.parjanya.fintrack.notify.Notifier
import me.parjanya.fintrack.security.AppLockState
import me.parjanya.fintrack.sync.DailySync
import me.parjanya.fintrack.widget.refreshAllWidgets
import me.parjanya.fintrack.ui.components.PeriodSelection
import me.parjanya.fintrack.ui.components.defaultPeriodSelection
import me.parjanya.fintrack.ui.theme.ThemeMode
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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

/**
 * "6 new since last night": shown at the top of the pages for a few seconds when a sync lands with
 * transactions that weren't on screen before it.
 *
 * @param landedAt SystemClock.elapsedRealtime() when it landed, so two syncs with the same words are two notices
 */
data class SyncLandedNotice(val text: String, val landedAt: Long)

/** The biggest receipt file shown in the transaction sheet; a bigger one is only offered as the Drive link. */
private const val MAX_RECEIPT_BYTES = 12 * 1024 * 1024

/** Shown when an edit couldn't be sent: it isn't lost, it waits on the phone. */
private const val EDIT_KEPT_MESSAGE = "Your change is saved on this phone and will be sent at the next sync."

/** Shown when "Allow" in Saving changes couldn't reach Google; the website's wording. */
private const val ALLOW_FAILED_MESSAGE = "Could not ask Google. Try again."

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

    /**
     * True once a sync with Drive has worked since the app started. Until then the numbers on screen are
     * the copy saved on this phone, and the "Showing your saved copy" banner says so (Banner.kt).
     */
    private val mutableHasSyncedThisSession = MutableStateFlow(false)
    val hasSyncedThisSession: StateFlow<Boolean> = mutableHasSyncedThisSession.asStateFlow()

    /**
     * True after a download that failed its checks (core DownloadCheck.kt): the saved copy is what's on screen,
     * and a notice says so. The next good download clears it.
     */
    private val mutableDownloadLooksIncomplete = MutableStateFlow(false)
    val downloadLooksIncomplete: StateFlow<Boolean> = mutableDownloadLooksIncomplete.asStateFlow()

    /**
     * True when Google needs you to sign in again before anything can be sent or fetched (its consent screen
     * was asked for and not finished, or the sign-in expired). Cleared by the next sync that works.
     */
    private val mutableNeedsSignIn = MutableStateFlow(false)
    val needsSignIn: StateFlow<Boolean> = mutableNeedsSignIn.asStateFlow()

    /** Pressed "Send first" on Sign out: once the sync that sends what's waiting has finished, sign out if it all went. */
    private var signOutAfterSending = false

    /** Google's consent screen, waiting to be shown by the activity. Null when there is none. */
    private val mutableConsentScreen = MutableStateFlow<PendingIntent?>(null)
    val consentScreen: StateFlow<PendingIntent?> = mutableConsentScreen.asStateFlow()

    /** Notes for the nightly sync that haven't been applied yet (see data/Notes.kt). */
    val notes: StateFlow<List<PendingNote>> = app.notes.all

    /** Screenshots shared to FinTrack: the ones the sheet is asking about, and the ones waiting for Drive (data/ScreenshotQueue.kt). */
    val screenshots: StateFlow<List<QueuedScreenshot>> = app.screenshots.all

    /** The shared files the "Upload 5 screenshots to FinTrack?" sheet is asking about; empty when it has nothing to ask. */
    val sharedScreenshotsToConfirm: StateFlow<List<QueuedScreenshot>> = app.screenshots.all
        .map { queued -> queued.filter { screenshot -> !screenshot.confirmed } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** How far an upload of screenshots has got, or null when none is under way. */
    val uploadProgress: StateFlow<UploadProgress?> = app.screenshots.progress

    /**
     * Snap a receipt asks for the camera: the content:// address of the file the camera app should write the
     * photo into, until the activity has opened the camera app (it calls [onReceiptCameraOpened]); null otherwise.
     * Handed over like Google's consent screen, so the camera's answer comes back to the activity even when the
     * lock or a rotation redrew the pages meanwhile.
     */
    private val mutableReceiptCamera = MutableStateFlow<Uri?>(null)
    val receiptCamera: StateFlow<Uri?> = mutableReceiptCamera.asStateFlow()

    /** Where a shared file's copy on this phone is, for the sheet's thumbnails. */
    fun copyOf(screenshot: QueuedScreenshot) = app.screenshots.fileFor(screenshot)

    /**
     * Short messages for the activity to show as toasts ("Uploaded 5 screenshots. …"). A channel rather than
     * a flow with no memory, so one sent while the app is still starting up is shown once the screen is ready.
     */
    private val messageChannel = Channel<String>(Channel.UNLIMITED)
    val messages = messageChannel.receiveAsFlow()

    /** What is still on this phone and hasn't reached Drive: edits, notes and screenshots. */
    val waitingOnPhone: StateFlow<WaitingOnPhone> = combine(app.editQueues.version, app.notes.all, app.screenshots.all) { _, notes, screenshots ->
        WaitingOnPhone(
            edits = app.repository.editsWaitingOnPhone(),
            notes = notes.count { note -> !note.isSent },
            screenshots = screenshots.count { screenshot -> screenshot.confirmed },
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Eagerly, WaitingOnPhone())

    /** Changes and notes the nightly sync couldn't apply, for Review's "Couldn't apply" card (and its count). */
    val failedEdits: StateFlow<List<FailedEdit>> = combine(app.repository.current, app.sentItems.memory) { data, memory ->
        if (data == null) emptyList() else failedEdits(data.database, memory.items, memory.dismissed)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The choices kept on this phone. Null until they have been read, so the theme never flashes the wrong way. */
    val preferences: StateFlow<PreferenceValues?> = app.preferences.values
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = null)

    /* New since you last looked (core/data/NewSince.kt) and the sync's "6 new since last night". */

    /** The transactions that count as already seen; null when nothing has been seen yet. Read from the phone at start. */
    private val seenBaseline = MutableStateFlow<SeenTransactions?>(null)

    /**
     * The transactions that weren't loaded when you last left the app: a New pill on each, and "12 new since
     * you last looked" on Overview. A sync landing while the app is open adds to them.
     */
    val newTransactionIds: StateFlow<Set<String>> = combine(app.repository.current, seenBaseline) { data, seen ->
        if (data == null) emptySet<String>() else transactionIdsNewSince(seen, data.database.source, data.database.transactions.map { transaction -> transaction.id })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet<String>())

    /** What was loaded when the app last left the screen; it becomes [seenBaseline] if you were away long enough. */
    private var seenWhenLeft: SeenTransactions? = null

    /** SystemClock.elapsedRealtime() when the app last left the screen. */
    private var leftAtMs = 0L

    /** False while the app is out of sight: a sync landing then gives no tick and no notice. */
    private var isOnScreen = true

    /**
     * True once Overview or Activity has been on screen (unlocked, data ready) since the seen list was last
     * saved. Leaving the app only saves it when this is set, so a visit that never showed the New marks
     * (stopped at the unlock prompt, or opened only to add a note) doesn't clear them.
     */
    private var newMarksWereShown = false

    /** True from a tap on Snap a receipt until its photo is dealt with, so a quick double tap opens the camera once. */
    private var snapInProgress = false

    private val mutableSyncNotice = MutableStateFlow<SyncLandedNotice?>(null)

    /** "6 new since last night", while it shows at the top of the pages; null otherwise. */
    val syncNotice: StateFlow<SyncLandedNotice?> = mutableSyncNotice.asStateFlow()

    /**
     * One event each time a sync lands with new transactions while the app is on screen; the activity
     * answers with a light haptic tick. Nothing is kept for later: a tick only means something right then.
     */
    private val syncTickEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val syncTicks: SharedFlow<Unit> = syncTickEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            // What was seen last time, then a fresh baseline whenever the data on screen can't be compared with
            // it: the first run, or other data (the demo, then Drive). Those show nothing as new.
            seenBaseline.value = withContext(Dispatchers.IO) { app.seenTransactions.read() }
            app.repository.current.collect { data ->
                val database = data?.database ?: return@collect
                if (!needsNewBaseline(seenBaseline.value, database.source)) return@collect
                val seen = SeenTransactions(database.source, database.transactions.mapTo(HashSet()) { transaction -> transaction.id })
                seenBaseline.value = seen
                withContext(Dispatchers.IO) { app.seenTransactions.write(seen) }
            }
        }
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
            app.screenshots.forgetAll()
            app.repository.closeDemo()
            forgetSeenTransactions()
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

    /**
     * True while Google's consent screen is up because FinTrack asked to save (a note, an edit), so
     * the answer can be remembered: saving counts as allowed only once Google has actually said yes.
     */
    private var isAskingToSave = false

    /** The activity showed Google's consent screen; this is what came back from it. */
    fun onConsentResult(consentResult: Intent?) {
        mutableConsentScreen.value = null
        viewModelScope.launch {
            val access = app.googleAuth.accessTokenFromConsent(consentResult)
            if (isAskingToSave) {
                isAskingToSave = false
                if (access is AccessTokenResult.Granted) app.preferences.setSavingAllowed(true)
            }
            handleAccess(access) // the sync after it sends what's waiting
        }
    }

    /**
     * A token that may save to Drive, or null. The first time, that means Google's consent screen: it's
     * shown, and the sync that follows a yes sends what's waiting. Saving is remembered as allowed
     * only once a token for it has been granted.
     *
     * @param failureMessage what the sync status says when Google can't be asked (offline, signed out)
     */
    private suspend fun tokenThatMaySave(failureMessage: String = EDIT_KEPT_MESSAGE): String? {
        return when (val access = app.googleAuth.accessToken(canSave = true)) {
            is AccessTokenResult.Granted -> {
                app.preferences.setSavingAllowed(true)
                access.token
            }
            is AccessTokenResult.NeedsConsent -> {
                isAskingToSave = true
                mutableConsentScreen.value = access.consentScreen
                null
            }
            is AccessTokenResult.Failed -> {
                mutableSyncStatus.value = SyncStatus.Failed(failureMessage)
                null
            }
        }
    }

    /**
     * Runs something that changes a file in Drive (taking back a note or a change). A stale token is
     * dropped and the work tried once more with a fresh one; any problem becomes a message.
     *
     * @param what "note" or "change", for the messages
     */
    private suspend fun withDriveToSave(what: String, work: suspend (DriveClient) -> Unit) {
        for (attempt in 1..2) {
            val access = app.googleAuth.accessToken(canSave = true)
            if (access !is AccessTokenResult.Granted) {
                mutableSyncStatus.value = SyncStatus.Failed("Couldn't take the $what back: Google sign-in is needed. Try Sync now first.")
                return
            }
            try {
                work(DriveClient(access.token))
                return
            } catch (_: SignInNeeded) {
                app.googleAuth.forgetToken(access.token) // stale: the loop tries once more with a fresh one
            } catch (_: SavingNotAllowed) {
                mutableSyncStatus.value = SyncStatus.Failed("Google didn't allow FinTrack to change your Drive. Check that drive.file is under Data Access in Google Cloud.")
                return
            } catch (_: IOException) {
                mutableSyncStatus.value = SyncStatus.Failed("Couldn't reach Drive to take the $what back. Try again when you're online.")
                return
            }
        }
        mutableSyncStatus.value = SyncStatus.Failed("Google sign-in has expired. Try Sync now, then Undo again.")
    }

    /** The activity has taken the consent screen to show it. */
    fun onConsentScreenShown() {
        mutableConsentScreen.value = null
    }

    private suspend fun handleAccess(access: AccessTokenResult) {
        when (access) {
            is AccessTokenResult.Granted -> download(access.token, isSecondTry = false)
            is AccessTokenResult.NeedsConsent -> {
                mutableNeedsSignIn.value = true
                mutableConsentScreen.value = access.consentScreen // syncing continues after it
            }
            is AccessTokenResult.Failed -> {
                signOutAfterSending = false // it couldn't go, so there is nothing to sign out after
                mutableSyncStatus.value = SyncStatus.Failed(access.message)
            }
        }
    }

    private suspend fun download(token: String, isSecondTry: Boolean) {
        try {
            val wasShowingDrive = app.repository.current.value?.database?.source == DataSource.DRIVE
            // What was on screen before, to tell what this sync brought. Nothing after signing in: that is everything, not news.
            val idsBefore = if (wasShowingDrive) app.repository.current.value?.database?.transactions?.mapTo(HashSet()) { transaction -> transaction.id } else null
            // When the copy on screen was written, to tell whether "since last night" is true of what it lacked.
            val previousLastSyncAt = app.repository.current.value?.database?.lastSyncAt ?: ""
            val data = app.repository.syncFromDrive(token)
            announceNewFromSync(idsBefore, previousLastSyncAt, data.database)
            mutableHasSyncedThisSession.value = true
            mutableDownloadLooksIncomplete.value = false
            mutableNeedsSignIn.value = false
            if (!wasShowingDrive) pickedPeriod.value = null // first real data: start on its own newest month
            app.preferences.setRememberedSource(RememberedSource.DRIVE)
            DailySync.schedule(app)
            rememberWhoIsSignedIn(token)
            HeadsUps.sendNew(app, data) // unusual activity, a budget over, money getting tight (once each)
            MonthlyRecaps.sendIfDue(app, data) // last month in one line, when a 5 am sync didn't already send it
            // Notes first, then edits, once saving has been allowed (otherwise the token can only read).
            // If either can't go, its message is the one shown.
            if (savingAllowed()) {
                val notesStatus = sendNotes(token)
                val screenshotsStatus = sendScreenshots(token)
                val editsStatus = sendEdits(token)
                mutableSyncStatus.value = listOf(notesStatus, screenshotsStatus).firstOrNull { status -> status is SyncStatus.Failed } ?: editsStatus
            } else {
                mutableSyncStatus.value = SyncStatus.Idle
            }
            finishSigningOutAfterSending()
        } catch (_: SyncCancelled) {
            mutableSyncStatus.value = SyncStatus.Idle // signed out while it was downloading: nothing to say
        } catch (_: IncompleteDownload) {
            // Not used, and not saved: the copy on the phone stays, and a notice says why it is what you see.
            signOutAfterSending = false
            keepSavedCopyAfterIncompleteDownload()
        } catch (_: SignInNeeded) {
            // The token had gone stale. Drop it and try once more with a fresh one.
            app.googleAuth.forgetToken(token)
            if (isSecondTry) {
                signOutAfterSending = false
                mutableNeedsSignIn.value = true
                mutableSyncStatus.value = SyncStatus.Failed("Google sign-in has expired. Try again.")
            } else {
                when (val fresh = app.googleAuth.accessToken(canSave = savingAllowed())) {
                    is AccessTokenResult.Granted -> download(fresh.token, isSecondTry = true)
                    else -> handleAccess(fresh)
                }
            }
        } catch (problem: IOException) {
            signOutAfterSending = false
            mutableSyncStatus.value = SyncStatus.Failed(problem.message ?: "Couldn't reach Google Drive.")
        } catch (problem: Exception) {
            signOutAfterSending = false
            mutableSyncStatus.value = SyncStatus.Failed(problem.message ?: "The database couldn't be read.")
        }
    }

    /**
     * A sync landed while the app is on screen and brought transactions that weren't there before it: a light
     * tick, and "6 new since last night" at the top of the pages for a few seconds.
     */
    private fun announceNewFromSync(idsBefore: Set<String>?, previousLastSyncAt: String, database: Database) {
        if (!isOnScreen) return
        val brought = idsBroughtBySync(idsBefore, database.transactions.map { transaction -> transaction.id })
        if (brought.isEmpty()) return
        val text = syncBroughtNewText(brought.size, database.lastSyncAt, previousLastSyncAt, Instant.now(), ZoneId.systemDefault())
        mutableSyncNotice.value = SyncLandedNotice(text, SystemClock.elapsedRealtime())
        syncTickEvents.tryEmit(Unit)
    }

    /** The sync notice has been up long enough, or the page changed. A newer notice since then stays. */
    fun dismissSyncNotice(notice: SyncLandedNotice) {
        mutableSyncNotice.compareAndSet(notice, null)
    }

    /**
     * A download that failed its checks is not used. The saved copy stays on screen (or comes on screen, when
     * nothing was showing), and the notice explains. With no saved copy there is nothing to fall back on, so
     * the problem is said plainly instead. The same as the website's keepSavedCopyAfterIncompleteDownload.
     */
    private suspend fun keepSavedCopyAfterIncompleteDownload() {
        val wasShowingDrive = app.repository.current.value?.database?.source == DataSource.DRIVE
        val savedCopy = app.repository.showSavedCopyAfterIncompleteDownload()
        if (savedCopy == null) {
            mutableSyncStatus.value = SyncStatus.Failed("Tonight's data looks incomplete, and there is no saved copy to show. Try again later.")
            return
        }
        mutableDownloadLooksIncomplete.value = true
        if (!wasShowingDrive) pickedPeriod.value = null
        mutableSyncStatus.value = SyncStatus.Idle
    }

    /**
     * Asks Drive which Google account is signed in and keeps its email for Accounts to show, as the
     * website's rememberWhoIsSignedIn() does. Only a convenience, so a failure here changes nothing.
     */
    private suspend fun rememberWhoIsSignedIn(token: String) {
        val email = try {
            withContext(Dispatchers.IO) { DriveClient(token).signedInEmail() }
        } catch (_: Exception) {
            return
        }
        if (email.isNotEmpty()) app.preferences.setSignedInEmail(email)
    }

    /**
     * "Allow" in Accounts' Saving changes: asks Google for permission to save (its consent screen the
     * first time). Once it's granted, the sync that follows sends anything kept on the phone.
     */
    fun allowSaving() {
        viewModelScope.launch {
            if (tokenThatMaySave(ALLOW_FAILED_MESSAGE) != null) syncFromDrive()
        }
    }

    /**
     * Downloads a receipt from Drive for the transaction sheet to show, or null when it can't be had
     * (offline, signed out, too big). It never asks for consent: the picture is a nicety, and the
     * "Open receipt" link under it still works.
     */
    suspend fun downloadReceipt(fileId: String): DownloadedFile? {
        if (app.repository.current.value?.database?.source != DataSource.DRIVE) return null
        for (attempt in 1..2) {
            val access = app.googleAuth.accessToken(canSave = savingAllowed())
            if (access !is AccessTokenResult.Granted) return null
            try {
                return withContext(Dispatchers.IO) { DriveClient(access.token).downloadFile(fileId, MAX_RECEIPT_BYTES) }
            } catch (_: SignInNeeded) {
                app.googleAuth.forgetToken(access.token) // stale: the loop tries once more with a fresh one
            } catch (_: IOException) {
                return null
            }
        }
        return null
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

    /* ---------------------------------------------------------------------- */
    /* Screenshots shared to FinTrack                                         */
    /* ---------------------------------------------------------------------- */

    /**
     * Images or PDFs were shared to FinTrack. Each is copied onto the phone straight away (a gallery address
     * stops working later), then the sheet asks "Upload 5 screenshots to FinTrack?". Without Drive connected
     * there is nowhere to send them, so that is said instead and nothing is kept.
     */
    fun receiveShare(uris: List<Uri>) {
        viewModelScope.launch {
            when (app.preferences.values.first().rememberedSource) {
                RememberedSource.DEMO -> return@launch say("In the demo, nothing is uploaded.")
                RememberedSource.NONE -> return@launch say("Connect Google Drive to upload screenshots.")
                RememberedSource.DRIVE -> Unit
            }

            val result = app.screenshots.stage(app.contentResolver, uris)
            when {
                result.tooMany -> say("Choose up to $MOST_SCREENSHOTS_AT_ONCE files at a time.")
                result.added == 0 -> say("Only images and PDFs can be uploaded.")
                result.skipped > 0 -> say("Skipped ${countOf(result.skipped, "file")} that weren't images or PDFs.")
            }
        }
    }

    /** "Upload" on the sheet: queues the shared files for Drive and sends them now when Drive can be reached. */
    fun uploadSharedScreenshots() {
        viewModelScope.launch {
            // "Your receipt is saved…" for a photo from Snap a receipt, "Your screenshots are saved…" for a share.
            val staged = app.screenshots.all.value.filter { screenshot -> !screenshot.confirmed }
            val keptMessage = keptOnPhoneMessage(files = staged.size, receiptPhotos = staged.count { screenshot -> screenshot.isReceiptPhoto })

            withContext(Dispatchers.IO) { app.screenshots.confirmStaged() }
            if (app.repository.current.value?.database?.source != DataSource.DRIVE) {
                // Drive is remembered but the saved copy is showing (an offline start): the files wait for a sync.
                say(keptMessage)
                return@launch
            }

            // The first time, Google asks once for permission to save; the sync that follows a yes sends them.
            val token = tokenThatMaySave(keptMessage)
            if (token == null) {
                say(keptMessage)
                return@launch
            }
            val status = sendScreenshots(token)
            if (status is SyncStatus.Failed) mutableSyncStatus.value = status
        }
    }

    /** "Cancel" on the sheet (or swiping it away): the copies made of the shared files are deleted. */
    fun cancelSharedScreenshots() {
        viewModelScope.launch(Dispatchers.IO) { app.screenshots.discardStaged() }
    }

    /**
     * Sends the screenshots waiting on the phone and says how it went. One that can't go stays for next
     * time, so that is only a quiet message, never a lost file.
     */
    private suspend fun sendScreenshots(token: String): SyncStatus {
        if (app.screenshots.waitingCount() == 0) return SyncStatus.Idle
        val folderId = app.repository.current.value?.database?.folderId.orEmpty()
        if (folderId.isEmpty()) return SyncStatus.Idle

        val waiting = app.screenshots.all.value.filter { screenshot -> screenshot.confirmed }
        val keptMessage = keptOnPhoneMessage(files = waiting.size, receiptPhotos = waiting.count { screenshot -> screenshot.isReceiptPhoto })
        var uploaded = 0
        return try {
            val sent = app.screenshots.sendAll(DriveClient(token), folderId) { count -> uploaded = count }
            // None means another send (the daily worker, a sync) took the queue while this one waited its turn.
            if (sent.isNotEmpty()) {
                say(uploadedMessage(files = sent.size, receiptPhotos = sent.count { screenshot -> screenshot.isReceiptPhoto }))
            }
            SyncStatus.Idle
        } catch (_: SavingNotAllowed) {
            SyncStatus.Failed("Google didn't allow FinTrack to upload your screenshots. Check that drive.file is under Data Access in Google Cloud.")
        } catch (_: SignInNeeded) {
            app.googleAuth.forgetToken(token)
            SyncStatus.Failed(screenshotsKeptMessage(uploaded, keptMessage))
        } catch (_: IOException) {
            SyncStatus.Failed(screenshotsKeptMessage(uploaded, keptMessage))
        }
    }

    /**
     * What to say when an upload stopped: how many went, and that the rest are safe on the phone.
     *
     * @param noneWentMessage what to say when none went ("Your screenshots are saved…", "Your receipt is saved…")
     */
    private fun screenshotsKeptMessage(uploaded: Int, noneWentMessage: String): String {
        if (uploaded == 0) return noneWentMessage
        return "Uploaded $uploaded. The rest are saved on this phone and will be uploaded at the next sync."
    }

    /* ---------------------------------------------------------------------- */
    /* Snap a receipt                                                         */
    /* ---------------------------------------------------------------------- */

    /**
     * "Snap a receipt" on Review. Makes the file the phone's camera app will write the photo into and asks the
     * activity to open the camera ([receiptCamera]). Without Drive connected there is nowhere to send a photo,
     * so that is said before the camera opens, the same words the share path uses.
     */
    fun snapReceipt() {
        // A second tap while the first is still working would make the photo file again under the first camera.
        if (snapInProgress) return
        snapInProgress = true
        viewModelScope.launch {
            when (app.preferences.values.first().rememberedSource) {
                RememberedSource.DEMO -> {
                    snapInProgress = false
                    return@launch say("In the demo, nothing is uploaded.")
                }
                RememberedSource.NONE -> {
                    snapInProgress = false
                    return@launch say("Connect Google Drive to upload receipts.")
                }
                RememberedSource.DRIVE -> Unit
            }

            val photo = try {
                withContext(Dispatchers.IO) { app.screenshots.newReceiptPhotoFile() }
            } catch (_: IOException) {
                snapInProgress = false
                return@launch say("There isn't room on this phone for the photo.")
            }
            // The same FileProvider the PDF reports are shared through (res/xml/report_file_paths.xml).
            mutableReceiptCamera.value = FileProvider.getUriForFile(app, "${app.packageName}.files", photo)
        }
    }

    /** The activity has opened the camera app for [receiptCamera], so it isn't opened twice. (The snap is still in progress until the photo comes back.) */
    fun onReceiptCameraOpened() {
        mutableReceiptCamera.value = null
    }

    /** No camera app on the phone can take the photo: the empty file is deleted and that is said. */
    fun onNoCameraApp() {
        snapInProgress = false
        mutableReceiptCamera.value = null
        viewModelScope.launch(Dispatchers.IO) { app.screenshots.discardReceiptPhoto() }
        say("There's no camera app on this phone for FinTrack to use.")
    }

    /**
     * The camera app has finished. A photo joins the queue and the sheet asks "Upload this receipt to FinTrack?";
     * a cancelled one leaves nothing behind.
     *
     * @param saved what the camera app answered: true when it took the photo
     */
    fun onReceiptPhotoTaken(saved: Boolean) {
        viewModelScope.launch {
            try {
                app.screenshots.stageReceiptPhoto(saved, takenAt = LocalDateTime.now())
            } catch (_: IOException) {
                say("The photo couldn't be kept. Try again.")
            } finally {
                snapInProgress = false // the camera is done either way, so Snap a receipt works again
            }
        }
    }

    /** Shows a short message as a toast (the activity collects [messages]). */
    private fun say(message: String) {
        messageChannel.trySend(message)
    }

    /**
     * "Save note" in Review. The note is kept on this phone straight away. With Drive connected it's
     * sent now: the first time, Google asks once for permission to save (only files FinTrack creates).
     */
    fun addNote(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            app.notes.add(text)
            if (app.repository.current.value?.database?.source == DataSource.DRIVE && tokenThatMaySave() != null) {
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
            // Without Drive first: that's enough for a note still on the phone. One that has been sent
            // (perhaps since the button was drawn) answers false, and goes to Drive's trash.
            if (app.notes.undo(note, drive = null)) return@launch
            withDriveToSave("note") { drive -> app.notes.undo(note, drive) }
        }
    }

    /* ---------------------------------------------------------------------- */
    /* Edits made in the app                                                  */
    /* ---------------------------------------------------------------------- */

    /**
     * Saves a change to transactions: a category, a note, "Looks right", or a category for every
     * purchase at a place. It shows straight away; with Drive connected it's sent now and the nightly
     * sync applies it, as with the website. Answers why it can't be saved, or "" when it was.
     */
    fun saveChange(edits: List<Edit>): String {
        val database = app.repository.current.value?.database ?: return "Nothing is loaded."
        // Milliseconds, as the website writes it (new Date().toISOString()).
        val change = Change(madeAt = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString(), edits = edits, version = CHANGE_FORMAT_VERSION)
        val problem = problemWith(change, database)
        if (problem.isNotEmpty()) return problem
        viewModelScope.launch {
            app.repository.queueChange(change) // shows it straight away
            sendEditsSoon()
        }
        return ""
    }

    /** Saves a change to settings: budgets, an item marked as fine, a subscription decision, a saved search. */
    fun changeSettings(change: SettingsChange) {
        if (app.repository.current.value == null) return
        viewModelScope.launch {
            app.repository.queueSettingsChange(change) // shows it straight away
            sendEditsSoon()
        }
    }

    /**
     * Undo on a change. One still on this phone is simply dropped; one already in Drive goes to the
     * trash, which needs a connection. The button may have been drawn just before the change was sent,
     * so a change that isn't on the phone any more is looked for in Drive whatever the button thought.
     *
     * @param changeId the id Review shows it under (PendingChangeListEntry.changeId)
     * @param isUnsent true when it hadn't left this phone when the button was drawn
     */
    @Suppress("UNUSED_PARAMETER")
    fun undoChange(changeId: String, isUnsent: Boolean) {
        viewModelScope.launch {
            if (app.repository.undoQueuedChange(changeId)) return@launch
            if (app.repository.current.value?.database?.source != DataSource.DRIVE) return@launch
            withDriveToSave("change") { drive -> app.repository.undoSentChange(changeId, drive) }
        }
    }

    /**
     * With Drive connected, sends what's waiting without downloading everything again. The first time,
     * Google asks once for permission to save; once that's given the sync after it sends the edits.
     */
    private suspend fun sendEditsSoon() {
        if (app.repository.current.value?.database?.source != DataSource.DRIVE) return
        val token = tokenThatMaySave() ?: return // the consent screen, or a message; the edit waits on the phone
        val status = sendEdits(token)
        if (status is SyncStatus.Failed) mutableSyncStatus.value = status
    }

    /** Sends the edits waiting on this phone. Like a note, an edit that can't go stays for next time. */
    private suspend fun sendEdits(token: String): SyncStatus {
        if (!app.repository.hasEditsToSend()) return SyncStatus.Idle
        return try {
            app.repository.sendEdits(token)
            SyncStatus.Idle
        } catch (_: SavingNotAllowed) {
            SyncStatus.Failed("Google didn't allow FinTrack to save your change. Check that drive.file is under Data Access in Google Cloud.")
        } catch (_: SignInNeeded) {
            app.googleAuth.forgetToken(token)
            SyncStatus.Failed(EDIT_KEPT_MESSAGE)
        } catch (_: IOException) {
            SyncStatus.Failed(EDIT_KEPT_MESSAGE)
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
        signOutAfterSending = false
        viewModelScope.launch {
            DailySync.cancel(app)
            app.preferences.setRememberedSource(RememberedSource.NONE)
            pickedPeriod.value = null
            mutableSyncStatus.value = SyncStatus.Idle
            mutableHasSyncedThisSession.value = false
            mutableDownloadLooksIncomplete.value = false
            mutableNeedsSignIn.value = false
            app.preferences.setSavingAllowed(false)
            app.preferences.setSignedInEmail("")
            app.notes.forgetAll()
            app.screenshots.forgetAll()
            app.repository.forgetEverything()
            mutableSyncNotice.value = null
            forgetSeenTransactions() // after the data has gone, so it can't start a baseline again from the old data
        }
    }

    /** Forgets which transactions were seen (signing out, leaving the demo): the next data starts a fresh baseline. */
    private suspend fun forgetSeenTransactions() {
        seenWhenLeft = null
        seenBaseline.value = null
        withContext(Dispatchers.IO) { app.seenTransactions.forget() }
    }

    /**
     * "Send first" in Accounts' Sign out: runs a sync, which sends what's waiting on the phone, and signs out
     * once it has all gone. If something couldn't go (offline, sign-in needed) you stay signed in and the
     * changes stay on the phone, so nothing is lost by trying.
     */
    fun sendThenSignOut() {
        signOutAfterSending = true
        syncFromDrive()
    }

    /** At the end of a sync that worked: signs out if that was asked for after sending, and everything went. */
    private fun finishSigningOutAfterSending() {
        if (!signOutAfterSending) return
        signOutAfterSending = false

        val stillWaiting = app.repository.editsWaitingOnPhone() + app.notes.all.value.count { note -> !note.isSent } + app.screenshots.waitingCount()
        if (stillWaiting == 0) {
            signOut()
        } else {
            mutableSyncStatus.value = SyncStatus.Failed("Some changes haven't reached Drive, so you're still signed in. Try again when you're online.")
        }
    }

    /** Dismisses a "sync failed" message once it has been read. */
    fun clearSyncProblem() {
        mutableSyncStatus.update { status -> if (status is SyncStatus.Failed) SyncStatus.Idle else status }
    }

    /* ---------------------------------------------------------------------- */
    /* Late syncs, and changes the nightly sync couldn't apply                */
    /* ---------------------------------------------------------------------- */

    /** "Nothing new, hide for a day" on the late-sync notice: it (and the widgets' amber line) stay quiet for 24 hours. */
    fun hideLateNotice() {
        val database = app.repository.current.value?.database ?: return
        viewModelScope.launch {
            app.preferences.setLateNoticeHiding(hideLateSyncNoticeFor(database.lastSyncAt, Instant.now()))
            refreshAllWidgets(app)
        }
    }

    /**
     * "Redo" on a refused change: queues the same edits again, and dismisses the old card once they are saved.
     * Answers why they can't be saved, or "" when they were. (A refused note is redone on Review, which opens
     * Write a note with its text.)
     */
    fun redoFailedChange(failed: FailedEdit): String {
        val change = failed.change ?: return "That change can't be redone."
        val problem = saveChange(change.edits)
        if (problem.isEmpty()) dismissFailed(failed.fileId)
        return problem
    }

    /** "Dismiss" on a refused change or note: hides it on this phone. */
    fun dismissFailed(fileId: String) {
        viewModelScope.launch(Dispatchers.IO) { app.sentItems.dismiss(fileId) }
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
        app.updates.checkIfDue() // at most every 6 hours, and never by itself on a PC build
        // If FinTrack reopened by itself after an update, "FinTrack updated to build N" is no longer needed.
        Notifier(app).clearAppUpdated()
    }

    /* ---------------------------------------------------------------------- */
    /* New builds from GitHub (update/AppUpdates.kt)                          */
    /* ---------------------------------------------------------------------- */

    /** The newer build the notice on every page offers, or null. */
    val updateOffer: StateFlow<UpdateOffer?> = app.updates.offer

    /** Install on the notice, pressed on [context]'s screen (Settings opens from it if FinTrack may not install yet). */
    fun installUpdate(context: Context) = app.updates.install(context)

    fun notNowUpdate() = app.updates.notNow()

    fun cancelUpdateDownload() = app.updates.cancelDownload()

    fun openUpdateInstaller(context: Context) = app.updates.openInstaller(context)

    /** Accounts' Check for updates: asks GitHub now, and answers in a sentence. */
    fun checkForUpdates(onAnswer: (String) -> Unit) {
        viewModelScope.launch {
            val result = app.updates.checkNow()
            onAnswer(updateCheckSentence(result, app.updates.installedVersionCode))
        }
    }

    /**
     * The app left the screen (not a rotation, not the fingerprint prompt): what's loaded now counts as
     * seen, so next time only what arrives after it is marked New. It is written to the phone straight away,
     * in case Android closes the app meanwhile. Only when the New marks were actually shown since the last
     * save: a visit that stopped at the unlock prompt marks nothing as seen.
     */
    fun onAppLeft() {
        isOnScreen = false
        if (!shouldSaveSeenOnLeave(newMarksWereShown)) return
        newMarksWereShown = false
        val database = app.repository.current.value?.database ?: return
        val seen = SeenTransactions(database.source, database.transactions.mapTo(HashSet()) { transaction -> transaction.id })
        seenWhenLeft = seen
        leftAtMs = SystemClock.elapsedRealtime()
        viewModelScope.launch(Dispatchers.IO) { app.seenTransactions.write(seen) }
    }

    /** Overview or Activity is on screen with data ready and the app unlocked: the New marks were shown. */
    fun onNewMarksShown() {
        newMarksWereShown = true
    }

    /**
     * The app is on screen again. After a minute or more away the New marks clear (what was loaded when you
     * left is now the seen list); a quick step out and back, to a receipt in Drive or the share sheet, keeps them.
     */
    fun onAppReturned() {
        isOnScreen = true
        val seen = seenWhenLeft ?: return
        seenWhenLeft = null
        if (newMarksClearOnReturn(SystemClock.elapsedRealtime() - leftAtMs)) seenBaseline.value = seen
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

    /** Whether "Lock FinTrack" has the app locked right now. Kept here so it survives the activity being recreated. */
    val appLock = AppLockState()

    /** Switches "Lock FinTrack" on or off. The activity checks your fingerprint before switching it on. */
    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setAppLockEnabled(enabled) }
    }

    /** Android's "Allow FinTrack to send notifications?" has been asked after Drive was connected; it is never asked again. */
    fun onNotificationPermissionAsked() {
        viewModelScope.launch { app.preferences.setNotificationPermissionAsked(true) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setNotificationsEnabled(enabled) }
    }

    fun setMonthlyRecapEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setMonthlyRecapEnabled(enabled) }
    }

    /**
     * "Send a sample recap" in Accounts: posts last month's recap from the data on screen, without waiting for
     * the 1st. It isn't remembered as sent, so the real one still comes. In the demo "last month" is the one
     * before the month its history ends in.
     */
    fun sendSampleRecap() {
        val data = app.repository.current.value ?: return
        val month = YearMonth.from(referenceDate(data.database, LocalDate.now())).minusMonths(1)
        if (monthlyRecap(data.database, month, showAmounts = false) == null) {
            say("No recap for ${formatMonthName(month)}: FinTrack has nothing from that month.")
            return
        }
        app.notifier.postMonthlyRecap(data, month, amountsHidden = preferences.value?.amountsHidden == true)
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
