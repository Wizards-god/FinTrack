// "3 changes waiting on this phone", with a Sign in (or Sync now) button: shown on Overview and Review when
// edits or notes are waiting on the phone and can't go, because Google needs you to sign in again, the last
// sync failed, or the phone is offline. Otherwise they are sent within a moment of being made, so a notice
// would only flash. It is drawn like the page's other notices (Banner.kt).

package me.parjanya.fintrack.ui.components

import androidx.compose.runtime.Composable
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext

/** The notice for what's waiting on the phone, or null when there is nothing to say (nothing waiting, or it is about to go). */
@Composable
fun rememberWaitingOnPhoneBanner(page: PageContext): Banner? {
    val isOnline = rememberIsOnline()
    val waiting = page.waitingOnPhone

    if (page.database.source != DataSource.DRIVE || waiting.isNothing) return null
    if (page.syncStatus == SyncStatus.Syncing) return null

    val cannotGo = page.needsSignIn || page.syncStatus is SyncStatus.Failed || !isOnline
    if (!cannotGo) return null

    val advice = if (page.needsSignIn) " Sign in to send them." else " They go at the next sync."
    return Banner(
        parts = listOf(BannerPart(waiting.noticeSentence() + ".", isBold = true), BannerPart(advice)),
        button = BannerButton(
            text = if (page.needsSignIn) "Sign in" else "Sync now",
            icon = FinTrackIcons.Sync,
            onClick = page.actions.syncNow,
        ),
    )
}