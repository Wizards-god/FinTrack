// Checks the words for a new build: the notice at each step, Check for updates' answers, and the App version row.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.core.update.UpdateCheckResult
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.core.update.UpdateStep
import me.parjanya.fintrack.core.update.APP_UPDATED_BODY
import me.parjanya.fintrack.core.update.appUpdatedTitle
import me.parjanya.fintrack.core.update.appVersionDetail
import me.parjanya.fintrack.core.update.appVersionTitle
import me.parjanya.fintrack.core.update.downloadPercent
import me.parjanya.fintrack.core.update.formatDownloadSize
import me.parjanya.fintrack.core.update.updateBannerParts
import me.parjanya.fintrack.core.update.updateCheckSentence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val build9 = AppRelease(
    buildNumber = 9,
    publishedAt = "2026-11-29T08:00:00Z",
    apkUrl = "https://github.com/Wizards-god/FinTrack/releases/download/android-build-9/FinTrack-9.apk",
    sizeBytes = 6341285,
    sha256 = "151b9a8842f5b2a5ec88fe333a9df8636f8f306370dca2fc68fa1520ed43a472",
)

/** The notice as one plain sentence, the way it reads on screen. */
private fun sentence(parts: List<BannerPart>) = parts.joinToString("") { part -> part.text }

class UpdateWordsTest {
    @Test
    fun `the notice at each step`() {
        assertEquals("Build 9 is ready to install. 6.3 MB from GitHub.", sentence(updateBannerParts(build9, UpdateStep.Ready)))
        assertEquals(
            "Build 9 is ready to install. Allow FinTrack to install updates, then tap Install again.",
            sentence(updateBannerParts(build9, UpdateStep.NeedsPermission)),
        )
        assertEquals("Downloading build 9, 45%", sentence(updateBannerParts(build9, UpdateStep.Downloading(45))))
        assertEquals(
            "Installing build 9. FinTrack closes while Android puts it in place. Open it again when it's done.",
            sentence(updateBannerParts(build9, UpdateStep.Installing)),
        )
        assertEquals(
            "Build 9 wasn't installed. The downloaded file isn't signed with your key, so it was deleted. Nothing was installed.",
            sentence(updateBannerParts(build9, UpdateStep.Failed(UpdateProblem.WRONG_KEY))),
        )
    }

    @Test
    fun `the first words of each notice are bold, the rest plain`() {
        for (step in listOf(UpdateStep.Ready, UpdateStep.NeedsPermission, UpdateStep.Downloading(3), UpdateStep.Installing, UpdateStep.Failed(UpdateProblem.NO_SPACE))) {
            val parts = updateBannerParts(build9, step)
            assertTrue(parts.first().isBold)
            assertTrue(parts.drop(1).none { part -> part.isBold || part.isAmount })
        }
    }

    @Test
    fun `every problem ends with a full stop and has no dashes`() {
        for (problem in UpdateProblem.entries) {
            assertTrue(problem.name, problem.sentence.endsWith("."))
            assertTrue(problem.name, !problem.sentence.contains("—") && !problem.sentence.contains(" - "))
        }
    }

    @Test
    fun `download progress is a whole percent, and 100 only at the end`() {
        assertEquals(0, downloadPercent(0, 6341285))
        assertEquals(44, downloadPercent(2853578, 6341285)) // rounded down: 44.99% is not 45% yet
        assertEquals(45, downloadPercent(2853579, 6341285))
        assertEquals(99, downloadPercent(6341284, 6341285))
        assertEquals(100, downloadPercent(6341285, 6341285))
        assertEquals(0, downloadPercent(10, 0))
    }

    @Test
    fun `sizes in megabytes`() {
        assertEquals("6.3 MB", formatDownloadSize(6341285))
        assertEquals("12.0 MB", formatDownloadSize(12_000_000))
        assertEquals("0.1 MB", formatDownloadSize(500))
    }

    @Test
    fun `what Check for updates says`() {
        assertEquals("FinTrack build 9 is ready. Install it from the notice at the top.", updateCheckSentence(UpdateCheckResult.Answered(build9), 8))
        assertEquals("FinTrack build 9 is ready. Install it from the notice at the top.", updateCheckSentence(UpdateCheckResult.Answered(build9), 1))
        assertEquals("You have the newest build.", updateCheckSentence(UpdateCheckResult.Answered(build9), 9))
        assertEquals("This build is newer than GitHub's newest (build 9).", updateCheckSentence(UpdateCheckResult.Answered(build9), 10))
        assertEquals("GitHub has no build to install yet.", updateCheckSentence(UpdateCheckResult.Answered(null), 8))
        assertEquals("Couldn't reach GitHub. Try again when you're online.", updateCheckSentence(UpdateCheckResult.Unreachable, 8))
    }

    @Test
    fun `the App version row`() {
        assertEquals("App version · build 8", appVersionTitle(8))
        assertEquals("App version · built on the PC", appVersionTitle(1))
        assertEquals("Check for updates", appVersionDetail(8, "0.1.8"))
        assertEquals("Check for updates. Version 0.1.0 doesn't look by itself.", appVersionDetail(1, "0.1.0"))
    }

    @Test
    fun `the notification after an update names the build and nothing private`() {
        assertEquals("FinTrack updated to build 9", appUpdatedTitle(9))
        assertEquals("Tap to open it.", APP_UPDATED_BODY)
    }
}
