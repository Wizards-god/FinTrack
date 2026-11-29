// The words for a new build: the notice at the top of every page while one is ready, downloading or
// installing, what went wrong when it didn't install, and Accounts' "App version" row. Kept here, with the
// decisions in Releases.kt, so they are tested (UpdateWordsTest).

package me.parjanya.fintrack.core.update

import me.parjanya.fintrack.core.format.BannerPart
import java.util.Locale

/** Why a new build wasn't installed. Each says what happened and, where there is one, what to do. */
enum class UpdateProblem(val sentence: String) {
    /** The connection dropped, or GitHub's file server answered with an error. */
    DOWNLOAD_STOPPED("The download stopped. Check your connection and try again."),

    /** github.com sent the download on to somewhere that isn't one of GitHub's file servers, or not over https. */
    UNEXPECTED_SERVER("GitHub sent the download somewhere unexpected, so it was stopped."),

    /** The file's size or sha256 isn't what GitHub published (or the APK inside is another build). */
    DOWNLOAD_MISMATCH("The download didn't match what GitHub published, so it was deleted."),

    /** Android couldn't read the file as an app. */
    UNREADABLE_APK("Android couldn't read the downloaded file, so it was deleted."),

    /** The file is some other app. */
    NOT_FINTRACK("The downloaded file isn't FinTrack, so it was deleted."),

    /** The file is this build or an older one. */
    NOT_NEWER("The downloaded file isn't newer than the FinTrack on this phone, so it was deleted."),

    /** The file isn't signed with the same key as the app on the phone. */
    WRONG_KEY("The downloaded file isn't signed with your key, so it was deleted. Nothing was installed."),

    /** The phone ran out of room, downloading or installing. */
    NO_SPACE("There isn't enough space on the phone. Free some up and try again."),

    /** Android (or a policy on the phone) blocked the install. */
    INSTALL_BLOCKED("Android blocked the install. Check that FinTrack may install unknown apps, in Settings."),

    /** Android wouldn't put it over the FinTrack already installed. */
    INSTALL_CONFLICT("Android couldn't put it over the FinTrack on this phone."),

    /** Anything else Android said no for. */
    INSTALL_FAILED("Android couldn't install it. Try again."),
}

/** Where a build on offer is at, as the notice shows it. */
sealed interface UpdateStep {
    /** Found, waiting for Install or Not now. */
    data object Ready : UpdateStep

    /** Install was pressed, but Android doesn't let FinTrack install apps yet: Settings was opened for that. */
    data object NeedsPermission : UpdateStep

    /** Coming down from GitHub. */
    data class Downloading(val percent: Int) : UpdateStep

    /** Handed to Android, which asks you to confirm (or installs it straight away) and then restarts FinTrack. */
    data object Installing : UpdateStep

    /** It didn't install, and why. Install tries again. */
    data class Failed(val problem: UpdateProblem) : UpdateStep
}

/** How far a download has got, as a whole percent from 0 to 100 (never 100 until every byte is there). */
fun downloadPercent(bytesSoFar: Long, totalBytes: Long): Int {
    if (totalBytes <= 0) return 0
    if (bytesSoFar >= totalBytes) return 100
    return (bytesSoFar * 100 / totalBytes).toInt().coerceIn(0, 99)
}

/** A file's size the way Android's Files app writes it: "6.3 MB" (1 MB is 1,000,000 bytes). */
fun formatDownloadSize(bytes: Long): String {
    val megabytes = bytes / 1_000_000.0
    if (megabytes < 0.1) return "0.1 MB"
    return String.format(Locale.US, "%.1f MB", megabytes)
}

/** The notice's sentence for a build on offer: "Build 9 is ready to install. 6.3 MB from GitHub." and the rest. */
fun updateBannerParts(release: AppRelease, step: UpdateStep): List<BannerPart> {
    val build = release.buildNumber
    return when (step) {
        UpdateStep.Ready -> listOf(
            BannerPart("Build $build is ready to install.", isBold = true),
            BannerPart(" ${formatDownloadSize(release.sizeBytes)} from GitHub."),
        )
        UpdateStep.NeedsPermission -> listOf(
            BannerPart("Build $build is ready to install.", isBold = true),
            BannerPart(" Allow FinTrack to install updates, then tap Install again."),
        )
        is UpdateStep.Downloading -> listOf(
            BannerPart("Downloading build $build", isBold = true),
            BannerPart(", ${step.percent}%"),
        )
        UpdateStep.Installing -> listOf(
            BannerPart("Installing build $build.", isBold = true),
            BannerPart(" FinTrack closes while Android puts it in place. Open it again when it's done."),
        )
        is UpdateStep.Failed -> listOf(
            BannerPart("Build $build wasn't installed.", isBold = true),
            BannerPart(" ${step.problem.sentence}"),
        )
    }
}

/** The message after a cancelled install: nothing was changed, and the notice offers it again. */
const val INSTALL_CANCELLED_MESSAGE = "Install cancelled. Nothing changed."

/** The message after a cancelled download: the part that came down is deleted. */
const val DOWNLOAD_CANCELLED_MESSAGE = "Download cancelled."

/** What Accounts' Check for updates found. */
sealed interface UpdateCheckResult {
    /** GitHub answered; [release] is the newest usable build, or null when its latest release has none. */
    data class Answered(val release: AppRelease?) : UpdateCheckResult

    /** GitHub couldn't be reached, or answered with an error (including "too many asks this hour"). */
    data object Unreachable : UpdateCheckResult
}

/** What Check for updates says once GitHub has answered (or hasn't). */
fun updateCheckSentence(result: UpdateCheckResult, installedVersionCode: Long): String {
    val release = when (result) {
        UpdateCheckResult.Unreachable -> return "Couldn't reach GitHub. Try again when you're online."
        is UpdateCheckResult.Answered -> result.release ?: return "GitHub has no build to install yet."
    }
    return when {
        release.buildNumber > installedVersionCode -> "FinTrack build ${release.buildNumber} is ready. Install it from the notice at the top."
        release.buildNumber.toLong() == installedVersionCode -> "You have the newest build."
        else -> "This build is newer than GitHub's newest (build ${release.buildNumber})."
    }
}

/** The notification after an update went in: Android may not let FinTrack reopen by itself, so this is the way back in. */
fun appUpdatedTitle(buildNumber: Int): String = "FinTrack updated to build $buildNumber"

/** Its second line. Nothing private in either line. */
const val APP_UPDATED_BODY = "Tap to open it."

/** Accounts' row title: "App version · build 9", or "App version · built on the PC" for a PC build. */
fun appVersionTitle(installedVersionCode: Long): String {
    if (isPcBuild(installedVersionCode)) return "App version · built on the PC"
    return "App version · build $installedVersionCode"
}

/** The line under it before you've tapped it: Check for updates, and that a PC build only looks when asked. */
fun appVersionDetail(installedVersionCode: Long, versionName: String): String {
    if (isPcBuild(installedVersionCode)) return "Check for updates. Version $versionName doesn't look by itself."
    return "Check for updates"
}

/** The line under it while GitHub is being asked. */
const val CHECKING_FOR_UPDATES = "Checking GitHub…"
