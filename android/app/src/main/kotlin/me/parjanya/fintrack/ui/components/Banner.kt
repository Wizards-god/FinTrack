// The notices at the top of every page, as on the website (ui/shell.js bannersHtml):
//   - "You're offline", with how old the saved copy is;
//   - "Heads up.", one for each problem the nightly sync reported (meta.json alerts);
//   - "The nightly sync last ran ...", when that was more than 36 hours ago;
//   - "Showing your saved copy from ...", with a Refresh button, until a sync works after the app opens.
//
// The app's frame works out which of them apply (pageBanners) and hands them to every page through
// LocalBanners; FinTrackScreen draws them under the page's title.

package me.parjanya.fintrack.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.format.formatTimeAgo
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.Duration
import java.time.Instant

/** The nightly sync counts as late when it last ran more than this many hours ago (the website's number). */
private const val HOURS_BEFORE_SYNC_COUNTS_AS_LATE = 36

private const val SECONDS_IN_AN_HOUR = 3600L

/** One piece of a banner's sentence: plain words, bold words, or an amount that blurs under Hide amounts. */
data class BannerPart(val text: String, val isAmount: Boolean = false, val isBold: Boolean = false)

/**
 * One notice.
 *
 * @param refresh when given, the banner has a Refresh button that does this
 */
data class Banner(val parts: List<BannerPart>, val refresh: (() -> Unit)? = null)

/** The notices every page shows under its title. The app's frame sets it; FinTrackScreen reads it. */
val LocalBanners = compositionLocalOf<List<Banner>> { emptyList() }

/**
 * Which notices apply right now, in the website's order: offline, the sync's alerts, a late sync,
 * the saved copy. None for the demo (it's made up, so none of this matters there).
 *
 * @param isOnline the phone has a network connection
 * @param hasSyncedThisSession a sync with Drive has worked since the app opened; until then what's
 *   on screen is the copy saved on the phone
 * @param refresh what the Refresh button does (a sync)
 */
fun pageBanners(
    database: Database,
    now: Instant,
    isOnline: Boolean,
    hasSyncedThisSession: Boolean,
    refresh: () -> Unit,
): List<Banner> {
    if (database.source != DataSource.DRIVE) return emptyList()
    val banners = mutableListOf<Banner>()

    if (!isOnline) {
        banners.add(Banner(listOf(BannerPart("You're offline.", isBold = true), BannerPart(" Showing the copy saved ${formatTimeAgo(database.fetchedAt, now)}."))))
    }

    // Problems the nightly sync found, in its own words. Amounts in them blur under Hide amounts.
    for (alert in database.alerts) {
        banners.add(Banner(listOf(BannerPart("Heads up.", isBold = true), BannerPart(" ")) + splitAmounts(alert)))
    }

    val lastSync = parseTimestamp(database.lastSyncAt)
    if (lastSync != null && Duration.between(lastSync, now).seconds > HOURS_BEFORE_SYNC_COUNTS_AS_LATE * SECONDS_IN_AN_HOUR) {
        banners.add(
            Banner(
                listOf(
                    BannerPart("The nightly sync last ran "),
                    BannerPart(formatTimeAgo(database.lastSyncAt, now), isBold = true),
                    BannerPart(". Newer bank activity may be missing."),
                ),
            ),
        )
    }

    // Offline, the banner above already says this is a saved copy, and Refresh couldn't work anyway.
    if (!hasSyncedThisSession && isOnline) {
        banners.add(Banner(listOf(BannerPart("Showing your saved copy from ${formatTimeAgo(database.fetchedAt, now)}.")), refresh = refresh))
    }

    return banners
}

/** A dollar amount written in a sentence: "$18.40", "-$1,200", "+$5". The website's AMOUNT_IN_TEXT. */
private val AMOUNT_IN_TEXT = Regex("""[−+-]?\$\d+(?:,\d{3})*(?:\.\d+)?""")

/** A sentence cut into plain words and the amounts in it, so only the amounts blur: "Two $18.40 charges". */
private fun splitAmounts(sentence: String): List<BannerPart> {
    val parts = mutableListOf<BannerPart>()
    var textStart = 0
    for (match in AMOUNT_IN_TEXT.findAll(sentence)) {
        if (match.range.first > textStart) parts.add(BannerPart(sentence.substring(textStart, match.range.first)))
        parts.add(BannerPart(match.value, isAmount = true))
        textStart = match.range.last + 1
    }
    if (textStart < sentence.length) parts.add(BannerPart(sentence.substring(textStart)))
    return parts
}

/** The banners, one box each, stacked. Draws nothing when there are none. */
@Composable
fun BannerStack(banners: List<Banner>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (banner in banners) BannerBox(banner)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BannerBox(banner: Banner) {
    val colors = FinTrackTheme.colors
    val style = FinTrackTheme.type.secondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .background(colors.surface)
            .border(BorderStroke(1.dp, colors.border), Shapes.inner)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Words wrap one by one, like a sentence; an amount never breaks.
        FlowRow(modifier = Modifier.weight(1f)) {
            for (part in banner.parts) {
                if (part.isAmount) {
                    AmountText(text = part.text, style = style, color = colors.muted)
                    continue
                }
                val color = if (part.isBold) colors.text else colors.muted
                val weight = if (part.isBold) FontWeight.Medium else null
                for (word in WORD_WITH_SPACE.findAll(part.text).map { match -> match.value }) {
                    Text(text = word, style = if (weight != null) style.copy(fontWeight = weight) else style, color = color, maxLines = 1, softWrap = false)
                }
            }
        }
        if (banner.refresh != null) {
            FinTrackButton(text = "Refresh", onClick = banner.refresh, icon = FinTrackIcons.Sync)
        }
    }
}

/** A word with the spaces after it (or a run of spaces), so a line can break between words. */
private val WORD_WITH_SPACE = Regex("""\S+\s*|\s+""")

/* -------------------------------------------------------------------------- */
/* Being online                                                               */
/* -------------------------------------------------------------------------- */

/** True while the phone has a network connection; the page redraws when that changes (the website's navigator.onLine). */
@Composable
fun rememberIsOnline(): Boolean {
    val context = LocalContext.current
    var isOnline by remember { mutableStateOf(hasConnection(context)) }

    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        var currentNetwork: Network? = null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                currentNetwork = network
                isOnline = true
            }

            override fun onLost(network: Network) {
                // Switching from Wi-Fi to mobile data loses the old network after the new one arrived:
                // only losing the one in use means offline.
                if (network == currentNetwork) isOnline = false
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }

    return isOnline
}

private fun hasConnection(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
