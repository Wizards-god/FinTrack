// The app's pages, and the links that open them.
//
// Six of them are tabs. Review isn't a tab: it opens from the flag button in the top bar, the same
// arrangement as the website on a phone.

package me.parjanya.fintrack.ui.navigation

import android.net.Uri
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable
import me.parjanya.fintrack.ui.components.TabItem
import me.parjanya.fintrack.ui.icons.FinTrackIcons

/** Each page is one of these. Navigation moves between them. */
sealed interface Route {
    @Serializable
    data object Overview : Route

    @Serializable
    data object Spendable : Route

    /** @param category when set, Activity opens already filtered to this category */
    @Serializable
    data class Activity(val category: String? = null) : Route

    @Serializable
    data object Insights : Route

    @Serializable
    data object Flow : Route

    @Serializable
    data object Accounts : Route

    @Serializable
    data object Review : Route
}

/** One tab in the tab bar. */
data class Tab(
    val route: Route,
    val label: String,
    val icon: ImageVector,
    /** The last part of the page's link: fintrack://open/<path>. */
    val path: String,
) {
    val item: TabItem get() = TabItem(label, icon)
}

/** The tabs, in the order they sit in the bar. */
val TABS: List<Tab> = listOf(
    Tab(Route.Overview, "Overview", FinTrackIcons.Overview, "overview"),
    Tab(Route.Spendable, "Spendable", FinTrackIcons.Spendable, "spendable"),
    Tab(Route.Activity(), "Activity", FinTrackIcons.Activity, "activity"),
    Tab(Route.Insights, "Insights", FinTrackIcons.Insights, "insights"),
    Tab(Route.Flow, "Flow", FinTrackIcons.Flow, "flow"),
    Tab(Route.Accounts, "Accounts", FinTrackIcons.Accounts, "accounts"),
)

/** The scheme and host of a link into the app: fintrack://open/spendable. */
private const val LINK_SCHEME = "fintrack"
private const val LINK_HOST = "open"

/**
 * The page a link asks for, or null when the link isn't one of FinTrack's.
 * App shortcuts, widgets and Samsung Routines open the app with these links.
 */
fun routeForLink(link: Uri?): Route? {
    if (link == null || link.scheme != LINK_SCHEME || link.host != LINK_HOST) return null
    val path = link.pathSegments.firstOrNull() ?: return null
    if (path == "review") return Route.Review
    return TABS.firstOrNull { tab -> tab.path == path }?.route
}
