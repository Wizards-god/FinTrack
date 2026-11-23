// The frame around the pages once a database is loaded: the pages themselves, the tab bar floating
// over their bottom edge, and the sheet with a transaction's details.

package me.parjanya.fintrack.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import me.parjanya.fintrack.AppState
import me.parjanya.fintrack.AppViewModel
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.data.PreferenceValues
import me.parjanya.fintrack.ui.components.FloatingTabBar
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.components.LocalBottomClearance
import me.parjanya.fintrack.ui.screens.accounts.AccountsScreen
import me.parjanya.fintrack.ui.screens.activity.ActivityScreen
import me.parjanya.fintrack.ui.screens.flow.FlowScreen
import me.parjanya.fintrack.ui.screens.insights.InsightsScreen
import me.parjanya.fintrack.ui.screens.overview.OverviewScreen
import me.parjanya.fintrack.ui.screens.review.ReviewScreen
import me.parjanya.fintrack.ui.screens.spendable.SpendableScreen
import me.parjanya.fintrack.ui.screens.transaction.TransactionSheet
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Motion

/** How far above the tab bar the page starts fading out. */
private val BOTTOM_FADE_ABOVE_TAB_BAR = 28.dp

/** How far down the fade the background becomes solid (0 is the top of the fade, 1 the bottom). */
private const val BOTTOM_FADE_SOLID_FROM = 0.62f

/**
 * Everything waiting on you: flagged transactions, receipts that never matched, and card stretches
 * with no screenshot. (Unusual activity joins this count once its page is in the app.)
 */
private fun needsReviewCount(database: Database): Int {
    val flagged = database.transactions.count { transaction -> transaction.flag != null }
    val staleReceipts = database.pendingReceipts.count { receipt -> receipt.isStale }
    val cardGaps = database.card?.gaps?.size ?: 0
    return flagged + staleReceipts + cardGaps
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
    onSetNotificationsEnabled: (Boolean) -> Unit,
) {
    val navController = rememberNavController()

    // The transaction whose details are showing in the sheet, if any.
    var openTransaction by remember { mutableStateOf<Transaction?>(null) }

    val actions = remember(navController, viewModel, onSetNotificationsEnabled) {
        PageActions(
            selectPeriod = viewModel::selectPeriod,
            openTransaction = { transaction -> openTransaction = transaction },
            open = { route -> navController.open(route) },
            goBack = { navController.popBackStack() },
            setAmountsHidden = viewModel::setAmountsHidden,
            setThemeMode = viewModel::setThemeMode,
            setUseWallpaperColors = viewModel::setUseWallpaperColors,
            setFont = viewModel::setFont,
            setWidgetColours = viewModel::setWidgetColours,
            setNotificationsEnabled = onSetNotificationsEnabled,
            sendSampleNotification = viewModel::sendSampleNotification,
            syncNow = viewModel::syncFromDrive,
            signOut = viewModel::signOut,
            addNote = viewModel::addNote,
            undoNote = viewModel::undoNote,
            exitDemo = viewModel::exitDemo,
        )
    }

    val reviewCount = remember(ready.database) { needsReviewCount(ready.database) }
    val notes by viewModel.notes.collectAsStateWithLifecycle()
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
        syncStatus = syncStatus,
        notes = notes,
        actions = actions,
    )

    // A shortcut, a widget or a Routine asked for a page: go there once.
    LaunchedEffect(pendingLink) {
        if (pendingLink != null) {
            navController.open(pendingLink)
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
            ) {
                composable<Route.Overview> { OverviewScreen(page) }
                composable<Route.Spendable> { SpendableScreen(page) }
                composable<Route.Activity> { entry -> ActivityScreen(page, startCategory = entry.toRoute<Route.Activity>().category) }
                composable<Route.Insights> { InsightsScreen(page) }
                composable<Route.Flow> { FlowScreen(page) }
                composable<Route.Accounts> { AccountsScreen(page) }
                composable<Route.Review>(
                    enterTransition = { slideIn() },
                    exitTransition = { fadeOut(Motion.quick()) },
                    popEnterTransition = { fadeIn(Motion.short()) },
                    popExitTransition = { slideOut() },
                ) { ReviewScreen(page) }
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
                onSelect = { index -> navController.open(TABS[index].route) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = Metrics.tabBarSideMargin)
                    .padding(bottom = Metrics.tabBarBottomMargin),
            )

            val transaction = openTransaction
            if (transaction != null) {
                TransactionSheet(
                    database = ready.database,
                    transaction = transaction,
                    onOpenTransaction = { other -> openTransaction = other },
                    onDismiss = { openTransaction = null },
                )
            }
        }
    }
}

/**
 * Moves to a page. Tabs behave like tabs: each remembers where you were in it, tapping the one you
 * are on does nothing, and Back from any tab leads to Overview, then out of the app.
 */
private fun NavHostController.open(route: Route) {
    val isTab = TABS.any { tab -> tab.route::class == route::class }

    // Pages that aren't tabs (Review) close when you move to a tab. Otherwise the tab you opened
    // them from would remember them, and tapping that tab later would land on Review again.
    if (isTab) {
        while (currentDestination?.isTab() == false) {
            if (!popBackStack()) break
        }
    }

    navigate(route) {
        if (isTab) {
            popUpTo(graph.findStartDestination().id) { saveState = true }
            restoreState = true
        }
        launchSingleTop = true
    }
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
