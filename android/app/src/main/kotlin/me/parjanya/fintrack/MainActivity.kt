// The app's one window. Everything on screen is drawn with Jetpack Compose from here.

package me.parjanya.fintrack

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import me.parjanya.fintrack.data.RememberedSource
import me.parjanya.fintrack.security.LockScreen
import me.parjanya.fintrack.security.canLockApp
import me.parjanya.fintrack.security.showUnlockPrompt
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.parjanya.fintrack.ui.navigation.AppFrame
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.isNoteLink
import me.parjanya.fintrack.ui.navigation.routeForLink
import me.parjanya.fintrack.ui.screens.welcome.WelcomeScreen
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/** A note is a few lines; this only stops a huge share from filling the box (the website's MOST_TO_TYPE). */
private const val MOST_SHARED_TEXT_KEPT = 4000

// A FragmentActivity (a ComponentActivity with fragments) because Android's fingerprint prompt needs one.
class MainActivity : FragmentActivity() {
    private val viewModel: AppViewModel by viewModels()

    /* "Lock FinTrack" (security/AppLock.kt). Its state lives in the view model, so it survives rotation. */
    private val appLock get() = viewModel.appLock

    /** The prompt is on screen, so a second one isn't opened over it. */
    private var isPromptShowing = false

    /** A page a shortcut, widget or notification asked for (fintrack://open/…), until it has been opened. */
    private var pendingLink by mutableStateOf<Route?>(null)

    /**
     * Write a note was asked for ("Note for tonight" shortcut, or text shared to FinTrack), until Review has
     * opened it: the text to start the note with, "" for an empty note, null when nobody asked.
     */
    private var noteRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash screen stays up until the app knows what to show and how (theme, data), so the
        // first thing you see is the real first screen, never a blank flash.
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { viewModel.state.value is AppState.Starting || viewModel.preferences.value == null }

        super.onCreate(savedInstanceState)

        // Only a link that started the app counts; after a rotation the page is already open.
        if (savedInstanceState == null) askedFor(intent)

        // A sync landed with new transactions while the app is on screen: a light tick, like One UI's own
        // "done". Only collected while the app is showing, so a tick is never saved up for later.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.syncTicks.collect { tickForNewTransactions() }
            }
        }

        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val loadedPreferences = preferences ?: return@setContent // still behind the splash screen

            // Google's consent screen. The view model hands it over when sign-in needs it; what comes
            // back goes straight to the view model again.
            val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
                viewModel.onConsentResult(result.data)
            }
            val consentScreen by viewModel.consentScreen.collectAsStateWithLifecycle()
            LaunchedEffect(consentScreen) {
                val screen = consentScreen ?: return@LaunchedEffect
                viewModel.onConsentScreenShown()
                consentLauncher.launch(IntentSenderRequest.Builder(screen.intentSender).build())
            }

            // Snap a receipt (Review): the phone's own camera app takes the photo and writes it into the file the
            // view model made. Opened from here rather than from Review, so the photo still comes back if the lock
            // covered the pages while the camera was open. TakePicture needs no camera permission (see the manifest).
            val receiptCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
                viewModel.onReceiptPhotoTaken(saved)
            }
            val receiptCamera by viewModel.receiptCamera.collectAsStateWithLifecycle()
            LaunchedEffect(receiptCamera) {
                val photo = receiptCamera ?: return@LaunchedEffect
                viewModel.onReceiptCameraOpened()
                try {
                    receiptCameraLauncher.launch(photo)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onNoCameraApp()
                }
            }

            // Android's "Allow FinTrack to send notifications?" question, asked when the morning
            // summary is first switched on. The switch only stays on if the answer is yes.
            val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                viewModel.setNotificationsEnabled(granted)
            }
            // The same question when the monthly recap is switched on (it is on to begin with, so this only comes
            // after it was switched off). As with the morning summary, it stays on only if the answer is yes.
            val recapPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                viewModel.setMonthlyRecapEnabled(granted)
            }
            // Short messages from the view model ("Uploaded 5 screenshots. Tonight's sync reads them.") as toasts.
            LaunchedEffect(Unit) {
                viewModel.messages.collect { message -> Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show() }
            }

            // The "nightly sync didn't run" heads-up and the "sign in again" notice need the same permission as the
            // morning summary, so it is asked for once, after Google Drive is connected (or on the next start-up if
            // that was never done). The answer is not used for anything: a "no" is remembered and never asked again.
            val askedAboutNotificationsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            val isLocked = appLock.isLocked && loadedPreferences.appLockEnabled
            val isReadyWithDrive = state is AppState.Ready && loadedPreferences.rememberedSource == RememberedSource.DRIVE
            LaunchedEffect(isReadyWithDrive, isLocked, consentScreen, loadedPreferences.notificationPermissionAsked) {
                if (!isReadyWithDrive || isLocked || consentScreen != null || loadedPreferences.notificationPermissionAsked) return@LaunchedEffect
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect // older Android allows them already

                // Remembered before asking, so that however it is answered (or if the app is closed meanwhile) it is asked once.
                viewModel.onNotificationPermissionAsked()
                val alreadyAllowed = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (!alreadyAllowed) askedAboutNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            val setNotificationsEnabled: (Boolean) -> Unit = { enabled ->
                val mustAskFirst = enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                if (mustAskFirst) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.setNotificationsEnabled(enabled)
                }
            }

            val setMonthlyRecapEnabled: (Boolean) -> Unit = { enabled ->
                val mustAskFirst = enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                if (mustAskFirst) {
                    recapPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.setMonthlyRecapEnabled(enabled)
                }
            }

            // While Hide amounts or the lock is on, the Recents screen shows a blank card instead of a
            // snapshot of your balances (Android 13 and newer).
            val amountsHidden = loadedPreferences.amountsHidden
            val appLockEnabled = loadedPreferences.appLockEnabled
            LaunchedEffect(amountsHidden, appLockEnabled) {
                val keepPrivate = amountsHidden || appLockEnabled
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setRecentsScreenshotEnabled(!keepPrivate)
                } else if (keepPrivate) {
                    // Older Android has no way to blank only the Recents card, so the window is marked
                    // secure: Recents shows it blank (and screenshots of the app are blocked meanwhile).
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // The lock only applies while it's switched on; switching it off unlocks straight away.
            LaunchedEffect(appLockEnabled) {
                if (!appLockEnabled) appLock.onUnlocked() else if (appLock.isLocked) askToUnlock()
            }

            // Switching the lock on asks for your fingerprint first, so it can't be turned on by
            // someone who couldn't then open the app (or on a phone with no screen lock at all).
            val setAppLockEnabled: (Boolean) -> Unit = { enabled ->
                if (!enabled) {
                    viewModel.setAppLockEnabled(false)
                } else if (!canLockApp(this)) {
                    Toast.makeText(this, "Set up a fingerprint or screen lock in Settings first.", Toast.LENGTH_LONG).show()
                } else {
                    showUnlockPrompt(
                        activity = this,
                        title = "Turn on Lock FinTrack",
                        onSuccess = {
                            appLock.onUnlocked()
                            viewModel.setAppLockEnabled(true)
                        },
                        onFailure = { message -> message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() } },
                    )
                }
            }

            FinTrackTheme(
                themeMode = loadedPreferences.themeMode,
                useWallpaperColors = loadedPreferences.useWallpaperColors,
                font = loadedPreferences.font,
            ) {
                val isDark = FinTrackTheme.colors.isDark

                // Draw behind the status bar and the gesture bar, with their icons dark or light to
                // suit the app's theme (which can differ from the phone's).
                DisposableEffect(isDark) {
                    val barStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                    onDispose {}
                }

                if (appLockEnabled && appLock.isLocked) {
                    LockScreen(message = appLock.message, onUnlock = ::askToUnlock)
                    return@FinTrackTheme
                }

                when (val current = state) {
                    is AppState.Starting -> Box(Modifier.fillMaxSize().background(FinTrackTheme.colors.background))
                    is AppState.Welcome -> WelcomeScreen(
                        syncStatus = syncStatus,
                        onConnectDrive = viewModel::syncFromDrive,
                        onTryDemo = {
                            viewModel.clearSyncProblem()
                            viewModel.openDemo()
                        },
                    )
                    is AppState.Ready -> AppFrame(
                        ready = current,
                        preferences = loadedPreferences,
                        viewModel = viewModel,
                        syncStatus = syncStatus,
                        pendingLink = pendingLink,
                        onLinkOpened = { pendingLink = null },
                        noteRequest = noteRequest,
                        onNoteRequestHandled = { noteRequest = null },
                        onSetNotificationsEnabled = setNotificationsEnabled,
                        onSetMonthlyRecapEnabled = setMonthlyRecapEnabled,
                        onSetAppLockEnabled = setAppLockEnabled,
                    )
                }
            }
        }
    }

    /** The app was already open when a shortcut, widget or notification asked for a page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        askedFor(intent)
    }

    /**
     * Works out what a link, shortcut or share asked for. Text shared to FinTrack (ACTION_SEND) and the
     * "Note for tonight" shortcut (fintrack://open/note) open Review with Write a note.
     */
    private fun askedFor(intent: Intent?) {
        // Images or a PDF shared to FinTrack: copied onto the phone, then a sheet asks whether to upload them.
        val sharedFiles = sharedFilesIn(intent)
        if (sharedFiles.isNotEmpty()) {
            viewModel.receiveShare(sharedFiles)
            return
        }

        val sharedText = if (intent?.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        if (sharedText != null) {
            pendingLink = Route.Review
            noteRequest = sharedText.take(MOST_SHARED_TEXT_KEPT)
            return
        }

        val link = intent?.data
        if (isNoteLink(link)) {
            pendingLink = Route.Review
            noteRequest = ""
            return
        }
        routeForLink(link)?.let { route -> pendingLink = route }
    }

    /** The files a share carries (ACTION_SEND for one, ACTION_SEND_MULTIPLE for several), or none when it is text or something else. */
    private fun sharedFilesIn(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()

        val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            } else {
                listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            }
        } else {
            @Suppress("DEPRECATION")
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            } else {
                listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            }
        }
        return uris
    }

    override fun onStart() {
        super.onStart()
        appLock.onAppShown()
        viewModel.onAppReturned()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
        if (appLock.isLocked && viewModel.preferences.value?.appLockEnabled == true) askToUnlock()
    }

    override fun onStop() {
        super.onStop()
        // The prompt itself takes the app out of sight on some phones; that isn't leaving.
        if (!isPromptShowing) appLock.onAppHidden()
        // What's loaded now counts as seen for "New since you last looked". Rotating isn't leaving.
        if (!isPromptShowing && !isChangingConfigurations) viewModel.onAppLeft()
    }

    /**
     * The haptic tick for a sync that brought new transactions. performHapticFeedback needs no VIBRATE
     * permission, and follows the phone's own touch-feedback setting. CONFIRM is Android 11's; before that,
     * the gentle keyboard tap.
     */
    private fun tickForNewTransactions() {
        val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
        window.decorView.performHapticFeedback(feedback)
    }

    /** Shows Android's unlock prompt, unless it's already up. */
    private fun askToUnlock() {
        if (isPromptShowing) return
        // The phone's screen lock or fingerprints were removed since the lock was switched on: nothing
        // could ever unlock it, so it's switched off rather than locking you out of your own app.
        if (!canLockApp(this)) {
            viewModel.setAppLockEnabled(false)
            appLock.onUnlocked()
            Toast.makeText(this, "Lock FinTrack is off: this phone has no fingerprint or screen lock any more.", Toast.LENGTH_LONG).show()
            return
        }
        isPromptShowing = true
        showUnlockPrompt(
            activity = this,
            title = "Unlock FinTrack",
            onSuccess = {
                isPromptShowing = false
                appLock.onUnlocked()
            },
            onFailure = { message ->
                isPromptShowing = false
                appLock.message = message
            },
        )
    }
}
