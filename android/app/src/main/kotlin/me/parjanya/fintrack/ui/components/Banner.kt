// The notices at the top of every page, as on the website (ui/shell.js bannersHtml):
//   - "You're offline", with how old the saved copy is;
//   - "Heads up.", one for each problem the nightly sync reported (meta.json alerts);
//   - "The nightly sync last ran ...", when that was more than 27 hours ago, with "Nothing new, hide for a day";
//   - "Tonight's data looks incomplete ...", when a download failed its checks and the saved copy is shown;
//   - "Showing your saved copy from ...", with a Refresh button, until a sync works after the app opens.
//
// Overview and Review also show "N changes waiting on this phone" (WaitingOnPhoneNotice), drawn the same way,
// and every page shows "Build 9 is ready to install" while GitHub has a newer build (update/UpdateBanner.kt).
//
// The app's frame works out which of them apply (pageBanners, from :core's bannerContents) and hands them to every page through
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.core.format.LateNoticeHiding
import me.parjanya.fintrack.core.format.bannerContents
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.Instant

/**
 * One notice.
 *
 * @param refresh when given, the banner has a Refresh button that does this
 * @param button when given, the banner has this button under its sentence (its words are too long to sit beside it)
 * @param secondButton a second one beside it ("Not now" beside "Install")
 * @param progress from 0 to 1, drawn as a meter under the sentence (a download), or null for none
 */
data class Banner(
    val parts: List<BannerPart>,
    val refresh: (() -> Unit)? = null,
    val button: BannerButton? = null,
    val secondButton: BannerButton? = null,
    val progress: Float? = null,
)

/** A button under a notice's sentence: "Nothing new, hide for a day", "Sign in", "Install". */
data class BannerButton(val text: String, val icon: ImageVector?, val onClick: () -> Unit, val style: ButtonStyle = ButtonStyle.TONAL)

/** The notices every page shows under its title. The app's frame sets it; FinTrackScreen reads it. */
val LocalBanners = compositionLocalOf<List<Banner>> { emptyList() }

/**
 * Which notices apply right now (the rules live in :core, checked against the website's): offline,
 * the sync's alerts, a late sync, a download that looked incomplete, the saved copy. None for the demo.
 *
 * @param lateNoticeHiding what "Nothing new, hide for a day" remembered, or null
 * @param downloadLooksIncomplete the last download failed its checks, so the saved copy is what's shown
 * @param refresh what the Refresh button does (a sync)
 * @param hideLateNotice what "Nothing new, hide for a day" does
 */
fun pageBanners(
    database: Database,
    now: Instant,
    isOnline: Boolean,
    hasSyncedThisSession: Boolean,
    lateNoticeHiding: LateNoticeHiding?,
    downloadLooksIncomplete: Boolean,
    refresh: () -> Unit,
    hideLateNotice: () -> Unit,
): List<Banner> {
    return bannerContents(database, now, isOnline, hasSyncedThisSession, lateNoticeHiding, downloadLooksIncomplete).map { content ->
        Banner(
            parts = content.parts,
            refresh = if (content.hasRefresh) refresh else null,
            button = if (content.hasHideButton) BannerButton("Nothing new, hide for a day", FinTrackIcons.Check, hideLateNotice) else null,
        )
    }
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .background(colors.surface)
            .border(BorderStroke(1.dp, colors.border), Shapes.inner)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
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
        if (banner.progress != null) {
            Meter(fraction = banner.progress)
        }
        if (banner.button != null || banner.secondButton != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (button in listOfNotNull(banner.button, banner.secondButton)) {
                    FinTrackButton(text = button.text, onClick = button.onClick, icon = button.icon, style = button.style)
                }
            }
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
