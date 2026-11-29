// The frame around the pages once a database is loaded: the pages themselves, the tab bar floating
// over their bottom edge, and the sheet with a transaction's details. It also hands every page the
// notices for its top and the transactions to mark New.

package me.parjanya.fintrack.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.delay
import me.parjanya.fintrack.AppState
import me.parjanya.fintrack.AppViewModel
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.FailedEdit
import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.core.finance.activeAnomalies
import me.parjanya.fintrack.ui.screens.ask.AskScreen
import me.parjanya.fintrack.ui.screens.compare.CompareScreen
import me.parjanya.fintrack.ui.screens.merchant.MerchantScreen
import me.parjanya.fintrack.ui.screens.patterns.PatternsScreen
import me.parjanya.fintrack.ui.screens.streaks.StreaksScreen
import me.parjanya.fintrack.ui.screens.subscriptions.SubscriptionsScreen
import me.parjanya.fintrack.ui.screens.year.YearScreen
import java.time.LocalDate
import me.parjanya.fintrack.export.ExportSheet
import me.parjanya.fintrack.data.PreferenceValues
import me.parjanya.fintrack.ui.components.FloatingTabBar
import me.parjanya.fintrack.ui.components.Banner
import me.parjanya.fintrack.ui.components.LocalBanners
import me.parjanya.fintrack.ui.components.LocalNewTransactionIds
import me.parjanya.fintrack.ui.components.pageBanners
import me.parjanya.fintrack.ui.components.rememberIsOnline
import java.time.Instant
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.components.LocalBottomClearance
import me.parjanya.fintrack.ui.screens.accounts.AccountsScreen
import me.parjanya.fintrack.ui.screens.activity.ActivityScreen
import me.parjanya.fintrack.ui.screens.flow.FlowScreen
import me.parjanya.fintrack.ui.screens.insights.InsightsScreen
import me.parjanya.fintrack.ui.screens.overview.OverviewScreen
import me.parjanya.fintrack.ui.screens.review.ReviewScreen
import me.parjanya.fintrack.ui.screens.share.ShareScreenshotsSheet
import me.parjanya.fintrack.ui.screens.share.uploadingBanner
import me.parjanya.fintrack.ui.screens.spendable.SpendableScreen
import me.parjanya.fintrack.ui.screens.transaction.TransactionSheet
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.core.update.DOWNLOAD_CANCELLED_MESSAGE
import me.parjanya.fintrack.update.updateBanner

/** How far above the tab bar the page starts fading out. */
private val BOTTOM_FADE_ABOVE_TAB_BAR = 28.dp

/** How far down the fade the background becomes solid (0 is the top of the fade, 1 the bottom). */
/** How often the banners check whether the clock has made them out of date. */
private const val ONE_MINUTE_MS = 60_000L

private const val BOTTOM_FADE_SOLID_FROM = 0.62f

/** How long "6 new since last night" stays at the top of the pages, unless the page changes first. */
private const val SYNC_NOTICE_SHOWS_FOR_MS = 8_000L

/**
 * Everything waiting on you: flagged transactions, receipts that never matched, card stretches
 * with no screenshot, unusual activity you haven't marked as fine yet, and changes or notes the nightly
 * sync couldn't apply. The same count as the website's review badge.
 *
 * @param today the day the numbers are worked out for (the unusual items are judged as of then)
 */
private fun needsReviewCount(database: Database, settings: AppSettings, today: LocalDate, failedEdits: List<FailedEdit>): Int {
    val flagged = database.transactions.count { transaction -> transaction.flag != null }
    val staleReceipts = database.pendingReceipts.count { receipt -> receipt.isStale }
    val cardGaps = database.card?.gaps?.size ?: 0
    val unusualActivity = activeAnomalies(database, settings.dismissed, today).size
    return flagged + staleReceipts + cardGaps + unusualActivity + failedEdits.size
}

/**
 * @param pendingLink a page a shortcut or widget asked for, opened once and then cleared
 */
@Composable
fun AppFrame(
    ready: AppState.Ready,
    preferences: PreferenceValues,
    viewModel: AppViewModel,
    syncStatus: SyncStatus,
    pendingLink: Route?,
    onLinkOpened: () -> Unit,
    noteRequest: String?,
    onNoteRequestHandled: () -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onSetMonthlyRecapEnabled: (Boolean) -> Unit,
    onSetAppLockEnabled: (Boolean) -> Unit,
) {
    val navController = rememberNavController()

    // The transaction whose details are showing in the sheet, if any. Kept by id, so the sheet shows
    // the newest version of it (an edit redraws it straight away).
    var openTransactionId by remember { mutableStateOf<String?>(null) }

    // The Export sheet (PDF or CSV), opened from the top bar or Accounts, set to the period on screen.
    var isExporting by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val actions = remember(navController, viewModel, onSetNotificationsEnabled, onSetMonthlyRecapEnabled, onSetAppLockEnabled) {
        PageActions(
            selectPeriod = viewModel::selectPeriod,
            openTransaction = { transaction -> openTransactionId = transaction.id },
            open = { route -> navController.open(route) },
            goBack = { navController.popBackStack() },
            setAmountsHidden = viewModel::setAmountsHidden,
            setThemeMode = viewModel::setThemeMode,
            setUseWallpaperColors = viewModel::setUseWallpaperColors,
            setFont = viewModel::setFont,
            setWidgetColours = viewModel::setWidgetColours,
            setNotificationsEnabled = onSetNotificationsEnabled,
            setAppLockEnabled = onSetAppLockEnabled,
            sendSampleNotification = viewModel::sendSampleNotification,
            setMonthlyRecapEnabled = onSetMonthlyRecapEnabled,
            sendSampleRecap = viewModel::sendSampleRecap,
            syncNow = viewModel::syncFromDrive,
            signOut = viewModel::signOut,
            sendThenSignOut = viewModel::sendThenSignOut,
            addNote = viewModel::addNote,
            undoNote = viewModel::undoNote,
            snapReceipt = viewModel::snapReceipt,
            noteRequestHandled = onNoteRequestHandled,
            saveEdits = viewModel::saveChange,
            showMessage = { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() },
            changeSettings = viewModel::changeSettings,
            redoFailedChange = viewModel::redoFailedChange,
            dismissFailed = viewModel::dismissFailed,
            undoChange = viewModel::undoChange,
            exitDemo = viewModel::exitDemo,
            openExport = { isExporting = true },
            allowSaving = viewModel::allowSaving,
            checkForUpdates = viewModel::checkForUpdates,
        )
    }

    val failedEdits by viewModel.failedEdits.collectAsStateWithLifecycle()
    val reviewCount = remember(ready.database, ready.settings.dismissed, ready.today, failedEdits) {
        needsReviewCount(ready.database, ready.settings, ready.today, failedEdits)
    }
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val waitingOnPhone by viewModel.waitingOnPhone.collectAsStateWithLifecycle()
    val needsSignIn by viewModel.needsSignIn.collectAsStateWithLifecycle()
    val sharedScreenshots by viewModel.sharedScreenshotsToConfirm.collectAsStateWithLifecycle()
    val uploadProgress by viewModel.uploadProgress.collectAsStateWithLifecycle()
    val updateOffer by viewModel.updateOffer.collectAsStateWithLifecycle()

    // The notices every page shows under its title: offline, the sync's alerts, a late sync, an incomplete
    // download, a saved copy.
    val isOnline = rememberIsOnline()
    val hasSyncedThisSession by viewModel.hasSyncedThisSession.collectAsStateWithLifecycle()
    val downloadLooksIncomplete by viewModel.downloadLooksIncomplete.collectAsStateWithLifecycle()
    // "Synced 26 h ago" turns into the late-sync banner as time passes, so the clock is checked once a minute.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(ONE_MINUTE_MS)
            now = Instant.now()
        }
    }
    val banners = remember(ready.database, now, isOnline, hasSyncedThisSession, preferences.lateNoticeHiding, downloadLooksIncomplete) {
        pageBanners(
            database = ready.database,
            now = now,
            isOnline = isOnline,
            hasSyncedThisSession = hasSyncedThisSession,
            lateNoticeHiding = preferences.lateNoticeHiding,
            downloadLooksIncomplete = downloadLooksIncomplete,
            refresh = viewModel::syncFromDrive,
            hideLateNotice = {
                viewModel.hideLateNotice()
                Toast.makeText(context, "Hidden until tomorrow", Toast.LENGTH_SHORT).show() // the website's words
            },
        )
    }
    // "Uploading screenshots, 2 of 5" (or "Uploading receipt, 0 of 1") shows at the top of every page while files are going up.
    val progress = uploadProgress
    val bannersWithProgress = if (progress == null) banners else banners + uploadingBanner(progress)

    // "6 new since last night": a sync just landed with new transactions. It sits first, for about eight
    // seconds, or until you move to another page, and has no button: it only says what happened.
    val syncNotice by viewModel.syncNotice.collectAsStateWithLifecycle()
    val currentEntryId = navController.currentBackStackEntryAsState().value?.id
    var syncNoticePageId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(syncNotice) {
        val notice = syncNotice ?: return@LaunchedEffect
        syncNoticePageId = currentEntryId
        delay(SYNC_NOTICE_SHOWS_FOR_MS)
        viewModel.dismissSyncNotice(notice)
    }
    LaunchedEffect(currentEntryId) {
        val notice = syncNotice ?: return@LaunchedEffect
        if (syncNoticePageId != null && currentEntryId != syncNoticePageId) viewModel.dismissSyncNotice(notice)
    }
    // A verse being chanted stops when you move to another page. A rotation keeps the same page id, so
    // the chant carries on through it (the player remembers the id across the activity being recreated).
    LaunchedEffect(currentEntryId) {
        currentEntryId?.let { id -> (context.applicationContext as FinTrackApplication).chantPlayer.pageShown(id) }
    }
    val shownNotice = syncNotice
    val withSyncNotice = if (shownNotice == null) bannersWithProgress else listOf(Banner(parts = listOf(BannerPart(shownNotice.text, isBold = true)))) + bannersWithProgress

    // "Build 9 is ready to install" comes last: the notices about your data matter more.
    val offer = updateOffer
    val pageNotices = if (offer == null) {
        withSyncNotice
    } else {
        withSyncNotice + updateBanner(
            offer = offer,
            install = { viewModel.installUpdate(context) },
            notNow = viewModel::notNowUpdate,
            cancel = {
                viewModel.cancelUpdateDownload()
                Toast.makeText(context, DOWNLOAD_CANCELLED_MESSAGE, Toast.LENGTH_SHORT).show()
            },
            openInstaller = { viewModel.openUpdateInstaller(context) },
        )
    }

    // The transactions that arrived since you last looked, marked New on every page (NewMarks.kt).
    val newTransactionIds by viewModel.newTransactionIds.collectAsStateWithLifecycle()
    val page = PageContext(
        database = ready.database,
        settings = ready.settings,
        today = ready.today,
        realToday = ready.realToday,
        periodSelection = ready.periodSelection,
        reviewCount = reviewCount,
        amountsHidden = preferences.amountsHidden,
        themeMode = preferences.themeMode,
        useWallpaperColors = preferences.useWallpaperColors,
        font = preferences.font,
        widgetColours = preferences.widgetColours,
        notificationsEnabled = preferences.notificationsEnabled,
        monthlyRecapEnabled = preferences.monthlyRecapEnabled,
        appLockEnabled = preferences.appLockEnabled,
        syncStatus = syncStatus,
        notes = notes,
        signedInEmail = preferences.signedInEmail,
        savingAllowed = preferences.savingAllowed,
        waitingOnPhone = waitingOnPhone,
        needsSignIn = needsSignIn,
        failedEdits = failedEdits,
        noteRequest = noteRequest,
        actions = actions,
    )

    // A shortcut, a widget, a notification or a Routine asked for a page: go there once.
    LaunchedEffect(pendingLink) {
        if (pendingLink != null) {
            // An Activity link that carries filters opens fresh on top of the page you're on, as a
            // link on a page does; a plain one (the shortcut) brings the tab back as you left it.
            val carriesFilters = pendingLink is Route.Activity && (pendingLink.category != null || !pendingLink.query.isNullOrEmpty() || pendingLink.onlyNew)
            navController.open(pendingLink, fromTabBar = !carriesFilters)
            onLinkOpened()
        }
    }

    // Pages leave this much room at their bottom so the last card can scroll clear of the tab bar.
    val tabBarClearance = Metrics.tabBarHeight + Metrics.tabBarBottomMargin

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FinTrackTheme.colors.background),
    ) {
        CompositionLocalProvider(
            LocalBottomClearance provides tabBarClearance,
            LocalAmountsHidden provides preferences.amountsHidden,
            LocalBanners provides pageNotices,
            LocalNewTransactionIds provides newTransactionIds,
        ) {
            NavHost(
                navController = navController,
                startDestination = Route.Overview,
                modifier = Modifier.fillMaxSize(),
                // Tabs cross-fade. Pages that aren't tabs slide in over them (see slideIn/slideOut below).
                enterTransition = { fadeIn(Motion.short()) },
                exitTransition = { fadeOut(Motion.quick()) },
                popEnterTransition = { fadeIn(Motion.short()) },
                popExitTransition = { fadeOut(Motion.quick()) },
                // Swiping back from the edge: the page follows your finger, shrinking toward the middle
                // and fading as the page beneath comes up (see backSwipeExit/backSwipeEnter below).
                predictivePopEnterTransition = { _ -> backSwipeEnter() },
                predictivePopExitTransition = { _ -> backSwipeExit() },
            ) {
                composable<Route.Overview> {
                    NewMarksShownEffect(viewModel)
                    OverviewScreen(page)
                }
                composable<Route.Spendable> { SpendableScreen(page) }
                composable<Route.Activity> { entry ->
                    val route = entry.toRoute<Route.Activity>()
                    NewMarksShownEffect(viewModel)
                    ActivityScreen(page, startCategory = route.category, startQuery = route.query, startOnlyNew = route.onlyNew)
                }
                composable<Route.Insights> { InsightsScreen(page) }
                composable<Route.Flow> { FlowScreen(page) }
                composable<Route.Accounts> { AccountsScreen(page) }
                composable<Route.Review>(
                    enterTransition = { slideIn() },
                    exitTransition = { fadeOut(Motion.quick()) },
                    popEnterTransition = { fadeIn(Motion.short()) },
                    popExitTransition = { slideOut() },
                ) { ReviewScreen(page) }

                // The pages that open from a card, a link or the detail sheet. Like Review, they slide in.
                innerPage<Route.Merchant> { entry -> MerchantScreen(page, entry.toRoute<Route.Merchant>().name) }
                innerPage<Route.Compare> { entry ->
                    val route = entry.toRoute<Route.Compare>()
                    CompareScreen(page, startFirst = route.first, startSecond = route.second)
                }
                innerPage<Route.Patterns> { PatternsScreen(page) }
                innerPage<Route.Year> { entry -> YearScreen(page, entry.toRoute<Route.Year>().year) }
                innerPage<Route.Streaks> { entry -> StreaksScreen(page, entry.toRoute<Route.Streaks>().category) }
                innerPage<Route.Subscriptions> { SubscriptionsScreen(page) }
                innerPage<Route.Ask> { entry -> AskScreen(page, entry.toRoute<Route.Ask>().question) }
            }

            val currentDestination = navController.currentBackStackEntryAsState().value?.destination
            val selectedTabIndex = TABS.indexOfFirst { tab ->
                currentDestination?.hierarchy?.any { destination -> destination.hasRoute(tab.route::class) } == true
            }

            // The page fades into the background as it nears the bottom edge, so cards never sit
            // half-visible beside the floating tab bar.
            val background = FinTrackTheme.colors.background
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .height(tabBarClearance + BOTTOM_FADE_ABOVE_TAB_BAR)
                    .background(Brush.verticalGradient(0f to Color.Transparent, BOTTOM_FADE_SOLID_FROM to background, 1f to background)),
            )
            // Below the fade, behind the gesture bar: solid.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsBottomHeight(WindowInsets.safeDrawing)
                    .background(background),
            )

            FloatingTabBar(
                tabs = remember { TABS.map { tab -> tab.item } },
                // -1 while Review is open: it isn't a tab, so the bar's highlight fades out.
                selectedIndex = selectedTabIndex,
                onSelect = { index -> navController.open(TABS[index].route, fromTabBar = true) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = Metrics.tabBarSideMargin)
                    .padding(bottom = Metrics.tabBarBottomMargin),
            )

            val transaction = openTransactionId?.let { id -> ready.database.transactionsById[id] }
            if (transaction != null) {
                TransactionSheet(
                    database = ready.database,
                    transaction = transaction,
                    onOpenTransaction = { other -> openTransactionId = other.id },
                    onSaveEdits = viewModel::saveChange,
                    onUndoChange = viewModel::undoChange,
                    onOpenMerchant = { merchant ->
                        openTransactionId = null
                        navController.open(Route.Merchant(merchant))
                    },
                    loadReceipt = viewModel::downloadReceipt,
                    onDismiss = { openTransactionId = null },
                )
            }

            if (isExporting) {
                ExportSheet(page = page, onDismiss = { isExporting = false })
            }

            // Images or PDFs shared to FinTrack: asks whether to upload them (they are already copied onto the phone).
            if (sharedScreenshots.isNotEmpty()) {
                ShareScreenshotsSheet(
                    screenshots = sharedScreenshots,
                    copyOf = viewModel::copyOf,
                    onUpload = viewModel::uploadSharedScreenshots,
                    onCancel = viewModel::cancelSharedScreenshots,
                )
            }
        }
    }
}

/**
 * Moves to a page. Tabs behave like tabs: each remembers where you were in it, tapping the one you
 * are on does nothing, and Back from any tab leads to Overview, then out of the app.
 *
 * @param fromTabBar true for the tab bar (and app shortcuts), which bring a tab back as you left it;
 *   a link on a page to Activity opens it fresh with the link's filters, as the website's links do
 */
private fun NavHostController.open(route: Route, fromTabBar: Boolean = false) {
    val isTab = TABS.any { tab -> tab.route::class == route::class }

    // Tapping the tab you're on does nothing (it keeps an Activity opened from a link, filters and all).
    if (fromTabBar && currentDestination?.hasRoute(route::class) == true) return

    // A link to Activity on any page opens it on top of that page, so Back comes back there, as on the
    // website.
    if (route is Route.Activity && !fromTabBar) {
        navigate(route)
        return
    }

    // Moving to a tab closes whatever was opened on top of the tabs (Review, a merchant's page, an
    // Activity opened from a link), so the stack is only ever Overview and at most one other tab.
    // Otherwise the tab you opened them from would remember them, and tapping it later would land on them.
    if (isTab) {
        while (hasPagesOnTopOfTabs()) {
            if (!popBackStack()) break
        }
    }

    navigate(route) {
        if (isTab) {
            popUpTo(graph.findStartDestination().id) { saveState = true }
            restoreState = true
        }
        // Each question asked on Ask is a page of its own, so Back steps back through them.
        launchSingleTop = route !is Route.Ask
    }
}

/** A page that isn't a tab: it slides in from the right over the page it was opened from, and back out. */
private inline fun <reified T : Route> NavGraphBuilder.innerPage(noinline content: @Composable (NavBackStackEntry) -> Unit) {
    composable<T>(
        enterTransition = { slideIn() },
        exitTransition = { fadeOut(Motion.quick()) },
        popEnterTransition = { fadeIn(Motion.short()) },
        popExitTransition = { slideOut() },
    ) { entry -> content(entry) }
}

/**
 * Tells the view model the New marks are on screen. AppFrame only exists while the app is unlocked with data
 * ready, and this runs each time the page comes back to the front (the activity's composition survives
 * leaving the app), so it is set again after every return and leaving only saves what was really shown.
 */
@Composable
private fun NewMarksShownEffect(viewModel: AppViewModel) {
    LifecycleResumeEffect(Unit) {
        viewModel.onNewMarksShown()
        onPauseOrDispose {}
    }
}

/**
 * True when anything sits on top of the tab pages: more than Overview and one other tab, or a page
 * that isn't a tab at the top.
 */
private fun NavHostController.hasPagesOnTopOfTabs(): Boolean {
    val pages = currentBackStack.value.filter { entry -> entry.destination !is NavGraph }
    if (pages.size > 2) return true
    return pages.isNotEmpty() && !pages.last().destination.isTab()
}

/** True when this destination is one of the six tabs. */
private fun NavDestination.isTab(): Boolean = TABS.any { tab -> hasRoute(tab.route::class) }

/** A page that isn't a tab arrives from the right, already most of the way in, as One UI's pages do. */
private fun slideIn(): EnterTransition {
    return slideInHorizontally(Motion.medium()) { width -> width / 6 } + fadeIn(Motion.short())
}

private fun slideOut(): ExitTransition {
    return slideOutHorizontally(Motion.medium()) { width -> width / 6 } + fadeOut(Motion.short())
}

/**
 * How small a page gets as you swipe back, and how far below full size the page beneath starts. The
 * library's own version shrinks to 70% on a spring and then vanishes; this is gentler and fades out.
 */
private const val BACK_SWIPE_SMALLEST = 0.86f
private const val BACK_SWIPE_BENEATH_FROM = 0.96f

/**
 * The page you're swiping away stays solid for most of the swipe, so it never shows through to the
 * one beneath, and only fades over the last part, once you've clearly let go or committed.
 */
private const val BACK_SWIPE_FADE_FROM = 0.6f
private val BACK_SWIPE_FADE = Easing { fraction -> ((fraction - BACK_SWIPE_FADE_FROM) / (1f - BACK_SWIPE_FADE_FROM)).coerceIn(0f, 1f) }

/**
 * The page you're swiping away. These are tweens, not springs: the gesture moves them by hand, and a
 * tween can be followed smoothly at any point along the way.
 */
private fun backSwipeExit(): ExitTransition {
    return scaleOut(tween(Motion.MEDIUM_MS, easing = Motion.standard), targetScale = BACK_SWIPE_SMALLEST) +
        fadeOut(tween(Motion.MEDIUM_MS, easing = BACK_SWIPE_FADE))
}

/** The page beneath, coming up to meet you as the other one leaves. */
private fun backSwipeEnter(): EnterTransition {
    return scaleIn(tween(Motion.MEDIUM_MS, easing = Motion.standard), initialScale = BACK_SWIPE_BENEATH_FROM) +
        fadeIn(tween(Motion.MEDIUM_MS, easing = Motion.standard))
}
