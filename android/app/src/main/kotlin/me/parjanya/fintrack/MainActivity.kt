// The app's one window. Everything on screen is drawn with Jetpack Compose from here.

package me.parjanya.fintrack

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.parjanya.fintrack.ui.navigation.AppFrame
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.routeForLink
import me.parjanya.fintrack.ui.screens.welcome.WelcomeScreen
import me.parjanya.fintrack.ui.theme.FinTrackTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    /** A page a shortcut, widget or notification asked for (fintrack://open/…), until it has been opened. */
    private var pendingLink by mutableStateOf<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash screen stays up until the app knows what to show and how (theme, data), so the
        // first thing you see is the real first screen, never a blank flash.
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { viewModel.state.value is AppState.Starting || viewModel.preferences.value == null }

        super.onCreate(savedInstanceState)

        // Only a link that started the app counts; after a rotation the page is already open.
        if (savedInstanceState == null) pendingLink = routeForLink(intent?.data)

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

            // Android's "Allow FinTrack to send notifications?" question, asked when the morning
            // summary is first switched on. The switch only stays on if the answer is yes.
            val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                viewModel.setNotificationsEnabled(granted)
            }
            val setNotificationsEnabled: (Boolean) -> Unit = { enabled ->
                val mustAskFirst = enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                if (mustAskFirst) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.setNotificationsEnabled(enabled)
                }
            }

            // While Hide amounts is on, the Recents screen shows a blank card instead of a snapshot of
            // your balances (Android 13 and newer).
            val amountsHidden = loadedPreferences.amountsHidden
            LaunchedEffect(amountsHidden) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!amountsHidden)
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
                        onSetNotificationsEnabled = setNotificationsEnabled,
                    )
                }
            }
        }
    }

    /** The app was already open when a shortcut, widget or notification asked for a page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeForLink(intent.data)?.let { route -> pendingLink = route }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }
}
