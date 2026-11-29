// Checks reading GitHub's latest release, the download addresses the app accepts, the sha256 and APK
// checks, and when the app looks for a new build and offers it. The release JSON is GitHub's real answer
// for build 8 (Nov 28), trimmed of the fields nothing reads.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.update.ApkFacts
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.core.update.isAllowedDownloadUrl
import me.parjanya.fintrack.core.update.isAllowedRedirect
import me.parjanya.fintrack.core.update.isPcBuild
import me.parjanya.fintrack.core.update.isSameSha256
import me.parjanya.fintrack.core.update.isUpdateCheckDue
import me.parjanya.fintrack.core.update.parseLatestRelease
import me.parjanya.fintrack.core.update.problemWithApk
import me.parjanya.fintrack.core.update.problemWithDownload
import me.parjanya.fintrack.core.update.sha256Hex
import me.parjanya.fintrack.core.update.shouldOfferRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private const val SHA = "151b9a8842f5b2a5ec88fe333a9df8636f8f306370dca2fc68fa1520ed43a472"
private const val APK_URL = "https://github.com/Wizards-god/FinTrack/releases/download/android-build-8/FinTrack-8.apk"

/** GitHub's answer, with a few fields swappable for the tests. */
private fun releaseJson(
    tag: String = "android-build-8",
    draft: Boolean = false,
    prerelease: Boolean = false,
    assetName: String = "FinTrack-8.apk",
    state: String = "uploaded",
    size: Long = 6341285,
    digest: String? = "sha256:$SHA",
    url: String = APK_URL,
): String {
    val digestJson = if (digest == null) "null" else "\"$digest\""
    return """
        {"url":"https://api.github.com/repos/Wizards-god/FinTrack/releases/461764925",
         "html_url":"https://github.com/Wizards-god/FinTrack/releases/tag/$tag","id":461764925,
         "author":{"login":"github-actions[bot]","id":41898282,"type":"Bot"},
         "tag_name":"$tag","target_commitish":"6ca979b9574006859a7d330c1fb00918df3ca104",
         "name":"FinTrack for Android, build 8","draft":$draft,"immutable":false,"prerelease":$prerelease,
         "created_at":"2026-11-28T18:01:53Z","updated_at":"2026-11-28T18:23:03Z","published_at":"2026-11-28T18:23:03Z",
         "assets":[{"url":"https://api.github.com/repos/Wizards-god/FinTrack/releases/assets/805547548","id":805547548,
           "name":"$assetName","label":"","uploader":{"login":"github-actions[bot]"},
           "content_type":"application/vnd.android.package-archive","state":"$state","size":$size,
           "digest":$digestJson,"download_count":2,"created_at":"2026-11-28T18:23:02Z","updated_at":"2026-11-28T18:23:02Z",
           "browser_download_url":"$url"}],
         "tarball_url":"https://api.github.com/repos/Wizards-god/FinTrack/tarball/$tag",
         "body":"Built from 6ca979b9574006859a7d330c1fb00918df3ca104."}
    """.trimIndent()
}

private val build8 = AppRelease(buildNumber = 8, publishedAt = "2026-11-28T18:23:03Z", apkUrl = APK_URL, sizeBytes = 6341285, sha256 = SHA)

class ReleasesTest {
    @Test
    fun `GitHub's answer for build 8 reads as build 8`() {
        assertEquals(build8, parseLatestRelease(releaseJson()))
    }

    @Test
    fun `an upper-case digest is kept in lower case`() {
        assertEquals(SHA, parseLatestRelease(releaseJson(digest = "sha256:${SHA.uppercase()}"))?.sha256)
    }

    @Test
    fun `drafts, pre-releases and other tags are not offered`() {
        assertNull(parseLatestRelease(releaseJson(draft = true)))
        assertNull(parseLatestRelease(releaseJson(prerelease = true)))
        assertNull(parseLatestRelease(releaseJson(tag = "v1.0")))
        assertNull(parseLatestRelease(releaseJson(tag = "android-build-8-test")))
        assertNull(parseLatestRelease(releaseJson(tag = "android-build-08")))
        assertNull(parseLatestRelease(releaseJson(tag = "web-build-8")))
    }

    @Test
    fun `the APK has to be there, finished, with a sha256 and a sensible size`() {
        assertNull(parseLatestRelease(releaseJson(assetName = "FinTrack-7.apk"))) // another build's file
        assertNull(parseLatestRelease(releaseJson(assetName = "app-release.apk")))
        assertNull(parseLatestRelease(releaseJson(state = "open"))) // still uploading
        assertNull(parseLatestRelease(releaseJson(digest = null)))
        assertNull(parseLatestRelease(releaseJson(digest = "sha1:da39a3ee5e6b4b0d3255bfef95601890afd80709")))
        assertNull(parseLatestRelease(releaseJson(digest = "sha256:abc")))
        assertNull(parseLatestRelease(releaseJson(size = 0)))
        assertNull(parseLatestRelease(releaseJson(size = 500_000_000)))
    }

    @Test
    fun `a download address from anywhere else is not offered`() {
        assertNull(parseLatestRelease(releaseJson(url = "http://github.com/Wizards-god/FinTrack/releases/download/android-build-8/FinTrack-8.apk")))
        assertNull(parseLatestRelease(releaseJson(url = "https://example.com/FinTrack-8.apk")))
    }

    @Test
    fun `text that isn't a release is nothing`() {
        assertNull(parseLatestRelease(""))
        assertNull(parseLatestRelease("not json"))
        assertNull(parseLatestRelease("""{"message":"Not Found","documentation_url":"https://docs.github.com/rest"}"""))
        assertNull(parseLatestRelease("""{"message":"API rate limit exceeded for 1.2.3.4."}"""))
        assertNull(parseLatestRelease("[]"))
    }

    @Test
    fun `downloads start only from this repository's releases on github dot com`() {
        assertTrue(isAllowedDownloadUrl(APK_URL))
        assertTrue(isAllowedDownloadUrl("https://GitHub.com/Wizards-god/FinTrack/releases/download/android-build-8/FinTrack-8.apk"))
        assertTrue(isAllowedDownloadUrl("https://github.com:443/Wizards-god/FinTrack/releases/download/android-build-8/FinTrack-8.apk"))

        assertFalse(isAllowedDownloadUrl("http://github.com/Wizards-god/FinTrack/releases/download/android-build-8/FinTrack-8.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com.evil.example/Wizards-god/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://evil.example/Wizards-god/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com@evil.example/Wizards-god/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://someone@github.com/Wizards-god/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com:8443/Wizards-god/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com/Someone-else/FinTrack/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com/Wizards-god/FinTrack/releases/download/../../../Someone-else/x/releases/download/a/b.apk"))
        assertFalse(isAllowedDownloadUrl("https://github.com/Wizards-god/FinTrack/releases/download/"))
        assertFalse(isAllowedDownloadUrl("https://github.com/Wizards-god/FinTrack/releases/download/a/b.apk?x=1"))
        assertFalse(isAllowedDownloadUrl("https://github.com/Wizards-god/FinTrack/archive/main.zip"))
        assertFalse(isAllowedDownloadUrl("file:///sdcard/FinTrack-8.apk"))
        assertFalse(isAllowedDownloadUrl("not a url at all"))
        assertFalse(isAllowedDownloadUrl(""))
    }

    @Test
    fun `a download follows redirects only to GitHub's file servers, over https`() {
        assertTrue(isAllowedRedirect("https://objects.githubusercontent.com/github-production-release-asset-2e65be/1/2?X-Amz-Signature=abc"))
        assertTrue(isAllowedRedirect("https://release-assets.githubusercontent.com/github-production-release-asset/1/2?sp=r&sig=abc"))
        assertTrue(isAllowedRedirect(APK_URL))

        assertFalse(isAllowedRedirect("http://objects.githubusercontent.com/x"))
        assertFalse(isAllowedRedirect("https://githubusercontent.com.evil.example/x"))
        assertFalse(isAllowedRedirect("https://evil.example/x"))
        assertFalse(isAllowedRedirect("https://user@objects.githubusercontent.com/x"))
    }

    @Test
    fun `sha256 in hex, compared without minding case`() {
        // The sha256 of "abc", from FIPS 180-2.
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(abc, sha256Hex("abc".toByteArray()))
        assertTrue(isSameSha256(abc, abc.uppercase()))
        assertFalse(isSameSha256(abc, SHA))
        assertFalse(isSameSha256("", ""))
    }

    @Test
    fun `a download must be the size and sha256 GitHub published`() {
        assertNull(problemWithDownload(build8, 6341285, SHA))
        assertNull(problemWithDownload(build8, 6341285, SHA.uppercase()))
        assertEquals(UpdateProblem.DOWNLOAD_MISMATCH, problemWithDownload(build8, 6341284, SHA))
        assertEquals(UpdateProblem.DOWNLOAD_MISMATCH, problemWithDownload(build8, 6341285, sha256Hex(byteArrayOf(1))))
    }

    @Test
    fun `an APK is installed only when it is FinTrack, the build on offer, and signed with the same key`() {
        val ourKey = setOf("aa11")
        val good = ApkFacts(packageName = "me.parjanya.fintrack", versionCode = 8, signers = setOf("AA11"))
        fun check(apk: ApkFacts?, installed: Long = 7) = problemWithApk(apk, build8, "me.parjanya.fintrack", installed, ourKey)

        assertNull(check(good))
        assertNull(check(good, installed = 1)) // over a PC build
        assertEquals(UpdateProblem.UNREADABLE_APK, check(null))
        assertEquals(UpdateProblem.NOT_FINTRACK, check(good.copy(packageName = "com.example.other")))
        assertEquals(UpdateProblem.NOT_NEWER, check(good, installed = 8))
        assertEquals(UpdateProblem.NOT_NEWER, check(good.copy(versionCode = 6)))
        assertEquals(UpdateProblem.DOWNLOAD_MISMATCH, check(good.copy(versionCode = 9))) // not the build the release named
        assertEquals(UpdateProblem.WRONG_KEY, check(good.copy(signers = setOf("bb22"))))
        assertEquals(UpdateProblem.WRONG_KEY, check(good.copy(signers = setOf("aa11", "bb22")))) // an extra signer is a different set
        assertEquals(UpdateProblem.WRONG_KEY, check(good.copy(signers = emptySet())))
        assertEquals(UpdateProblem.WRONG_KEY, problemWithApk(good, build8, "me.parjanya.fintrack", 7, emptySet()))
    }

    @Test
    fun `a newer build is offered until Not now is pressed for it, and a newer one after that is offered again`() {
        assertTrue(shouldOfferRelease(build8, installedVersionCode = 7, dismissedBuild = 0))
        assertTrue(shouldOfferRelease(build8, installedVersionCode = 1, dismissedBuild = 0)) // a PC build is offered one when you check
        assertFalse(shouldOfferRelease(build8, installedVersionCode = 8, dismissedBuild = 0))
        assertFalse(shouldOfferRelease(build8, installedVersionCode = 9, dismissedBuild = 0))
        assertFalse(shouldOfferRelease(build8, installedVersionCode = 7, dismissedBuild = 8))
        assertTrue(shouldOfferRelease(build8, installedVersionCode = 7, dismissedBuild = 7))
        assertFalse(shouldOfferRelease(null, installedVersionCode = 7, dismissedBuild = 0))
    }

    @Test
    fun `the app looks at most every six hours, and never by itself on a PC build`() {
        val now = Instant.parse("2026-11-29T12:00:00Z")
        assertTrue(isUpdateCheckDue(null, null, now, installedVersionCode = 8))
        assertFalse(isUpdateCheckDue(now.minus(Duration.ofHours(5)), null, now, installedVersionCode = 8))
        assertFalse(isUpdateCheckDue(now.minus(Duration.ofMinutes(359)), null, now, installedVersionCode = 8))
        assertTrue(isUpdateCheckDue(now.minus(Duration.ofHours(6)), null, now, installedVersionCode = 8))
        assertTrue(isUpdateCheckDue(now.minus(Duration.ofDays(3)), null, now, installedVersionCode = 8))
        assertTrue(isUpdateCheckDue(now.plus(Duration.ofHours(1)), null, now, installedVersionCode = 8)) // the clock went back

        assertTrue(isPcBuild(1))
        assertFalse(isPcBuild(2))
        assertFalse(isUpdateCheckDue(null, null, now, installedVersionCode = 1))
        assertFalse(isUpdateCheckDue(now.minus(Duration.ofDays(30)), null, now, installedVersionCode = 1))
    }

    @Test
    fun `a failed check is not repeated for 15 minutes, but a manual check is not held back by it`() {
        val now = Instant.parse("2026-11-29T12:00:00Z")
        val longAgo = now.minus(Duration.ofDays(2))
        // Never answered, and tried a moment ago (offline): wait.
        assertFalse(isUpdateCheckDue(null, now.minus(Duration.ofMinutes(1)), now, installedVersionCode = 8))
        // Answered long ago, but tried 14 minutes ago and failed: still wait.
        assertFalse(isUpdateCheckDue(longAgo, now.minus(Duration.ofMinutes(14)), now, installedVersionCode = 8))
        // 15 minutes on, with a stale answer: ask again.
        assertTrue(isUpdateCheckDue(longAgo, now.minus(Duration.ofMinutes(15)), now, installedVersionCode = 8))
        // A fresh answer within six hours stays not due, however old the last try is.
        assertFalse(isUpdateCheckDue(now.minus(Duration.ofHours(1)), now.minus(Duration.ofHours(1)), now, installedVersionCode = 8))
        // The phone's clock went back, so the last try is "in the future": it doesn't hold the check off.
        assertTrue(isUpdateCheckDue(longAgo, now.plus(Duration.ofHours(1)), now, installedVersionCode = 8))
        // A PC build is never due, whatever the times.
        assertFalse(isUpdateCheckDue(null, null, now, installedVersionCode = 1))
        assertFalse(isUpdateCheckDue(longAgo, now.minus(Duration.ofHours(3)), now, installedVersionCode = 1))
    }
}
