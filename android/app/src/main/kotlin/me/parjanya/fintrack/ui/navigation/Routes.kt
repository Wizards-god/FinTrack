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

    /**
     * @param category when set, Activity opens already filtered to this category
     * @param query when set, Activity opens with these filters, written as the website writes them in
     *   its address ("cat=Shopping&q=month%3A2026-10"); see ui/screens/activity/SavedSearches.kt
     */
    @Serializable
    data class Activity(val category: String? = null, val query: String? = null) : Route

    @Serializable
    data object Insights : Route

    @Serializable
    data object Flow : Route

    @Serializable
    data object Accounts : Route

    @Serializable
    data object Review : Route

    /* Pages that open from a card, a link or the detail sheet. Like Review, they aren't tabs. */

    /** Every purchase at one place. */
    @Serializable
    data class Merchant(val name: String) : Route

    /**
     * Two periods side by side.
     *
     * @param first the first period as the website writes it ("2026-09", or "2026-09-01..2026-09-15");
     *   null starts on the month before the one on screen, as the website does
     * @param second the second period, the same way
     */
    @Serializable
    data class Compare(val first: String? = null, val second: String? = null) : Route

    /** When you spend: the hour-by-weekday grid and the calendar of every day. */
    @Serializable
    data object Patterns : Route

    /** A whole year at a glance. @param year e.g. 2026; null for the newest */
    @Serializable
    data class Year(val year: Int? = null) : Route

    /** Days without spending, overall or in one category. */
    @Serializable
    data class Streaks(val category: String? = null) : Route

    /** Every subscription, what it costs a year, and your keep or cancel decisions. */
    @Serializable
    data object Subscriptions : Route

    /** Questions about your money in plain English. @param question asked straight away when set */
    @Serializable
    data class Ask(val question: String? = null) : Route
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
 * The page one of the website's own links stands for: "/activity?q=uber", "/merchant?m=uber",
 * "/compare?a=2026-09&b=2026-10", "/spendable". The money logic in :core builds these links exactly as
 * the website does (an Ask answer's rows, a comparison sentence), so the app follows them the same way.
 * Null for a link with no page in the app.
 */
fun routeForWebsiteLink(href: String?): Route? {
    if (href.isNullOrEmpty() || !href.startsWith("/")) return null
    // Read as an address on a made-up host, so Uri splits the path from the query.
    val address = Uri.parse("https://fintrack.invalid$href")
    return when (address.path?.trimEnd('/')) {
        "/activity" -> Route.Activity(query = address.encodedQuery.orEmpty())
        "/merchant" -> address.getQueryParameter("m")?.let { merchant -> Route.Merchant(merchant) }
        "/compare" -> Route.Compare(first = address.getQueryParameter("a"), second = address.getQueryParameter("b"))
        "/year" -> Route.Year(address.getQueryParameter("y")?.toIntOrNull())
        "/streaks" -> Route.Streaks(address.getQueryParameter("cat"))
        "/subscriptions" -> Route.Subscriptions
        "/ask" -> Route.Ask(address.getQueryParameter("q"))
        "/review" -> Route.Review
        "", "/overview" -> Route.Overview
        "/spendable" -> Route.Spendable
        "/insights" -> Route.Insights
        "/flow" -> Route.Flow
        "/accounts" -> Route.Accounts
        else -> null
    }
}

/**
 * The page a link asks for, or null when the link isn't one of FinTrack's.
 * App shortcuts, widgets and Samsung Routines open the app with these links.
 */
fun routeForLink(link: Uri?): Route? {
    if (link == null || link.scheme != LINK_SCHEME || link.host != LINK_HOST) return null
    val path = link.pathSegments.firstOrNull() ?: return null
    if (path == "review") return Route.Review
    if (path == "ask") return Route.Ask(link.getQueryParameter("q"))
    if (path == "subscriptions") return Route.Subscriptions
    if (path == "year") return Route.Year()
    return TABS.firstOrNull { tab -> tab.path == path }?.route
}
