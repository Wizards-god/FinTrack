// The new-build notice, drawn like the page's other notices (ui/components/Banner.kt) and shown on every page
// while there is one: "Build 9 is ready to install" with Install and Not now, the download's progress with
// Cancel, and what went wrong with Try again. The words come from :core (core/update/UpdateWords.kt).

package me.parjanya.fintrack.update

import me.parjanya.fintrack.core.update.UpdateStep
import me.parjanya.fintrack.core.update.updateBannerParts
import me.parjanya.fintrack.ui.components.Banner
import me.parjanya.fintrack.ui.components.BannerButton
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.icons.FinTrackIcons

/**
 * The notice for [offer], with its buttons.
 *
 * @param install Install (and Try again): downloads and installs the build, or first opens Settings to allow it
 * @param notNow hides the notice until a newer build
 * @param cancel stops a download under way
 * @param openInstaller opens Android's confirm screen again, if it didn't come up by itself
 */
fun updateBanner(offer: UpdateOffer, install: () -> Unit, notNow: () -> Unit, cancel: () -> Unit, openInstaller: () -> Unit): Banner {
    val parts = updateBannerParts(offer.release, offer.step)
    val notNowButton = BannerButton("Not now", icon = null, onClick = notNow, style = ButtonStyle.TEXT)

    return when (val step = offer.step) {
        UpdateStep.Ready, UpdateStep.NeedsPermission -> Banner(
            parts = parts,
            button = BannerButton("Install", FinTrackIcons.Download, install, ButtonStyle.PRIMARY),
            secondButton = notNowButton,
        )
        is UpdateStep.Downloading -> Banner(
            parts = parts,
            button = BannerButton("Cancel", FinTrackIcons.Close, cancel),
            progress = step.percent / 100f,
        )
        UpdateStep.Installing -> Banner(
            parts = parts,
            button = if (offer.canOpenInstaller) BannerButton("Open installer", FinTrackIcons.ExternalLink, openInstaller) else null,
        )
        is UpdateStep.Failed -> Banner(
            parts = parts,
            button = BannerButton("Try again", FinTrackIcons.Sync, install),
            secondButton = notNowButton,
        )
    }
}
