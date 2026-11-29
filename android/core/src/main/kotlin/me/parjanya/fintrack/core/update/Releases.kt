// New builds from GitHub Releases: reading GitHub's answer about the newest release, deciding whether to
// offer it, and the checks a download has to pass before Android is asked to install it.
//
// Every push to main that changes the app publishes a release (.github/workflows/release.yml): tag android-build-N,
// named "FinTrack for Android, build N", with one file, FinTrack-N.apk, and GitHub's own sha256 of that file.
// The app's versionCode is N (app/build.gradle.kts), so comparing the two numbers says whether the release is
// newer than what's on the phone. A build made on the PC is versionCode 1.
//
// The app does the network and Android's side (app/update); everything that can be decided from text and
// numbers is here, so it's tested (ReleasesTest).

package me.parjanya.fintrack.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/** GitHub's answer about the newest release. The repository is public, so no token is needed (60 asks an hour per address). */
const val LATEST_RELEASE_URL = "https://api.github.com/repos/Wizards-god/FinTrack/releases/latest"

/** Where every release's files are downloaded from, on github.com. */
const val RELEASE_DOWNLOAD_PATH = "/Wizards-god/FinTrack/releases/download/"

/** A build made on the PC has this versionCode (app/build.gradle.kts). It's a deliberate install, so it never checks by itself. */
const val PC_BUILD_VERSION_CODE = 1L

/** The app looks for a new build when it opens or comes back, at most this often. */
val UPDATE_CHECK_EVERY: Duration = Duration.ofHours(6)

/**
 * After GitHub didn't answer (offline, rate-limited, an error), the app leaves it alone for this long before
 * asking by itself again, so coming back to the app over and over doesn't ask every time.
 */
val UPDATE_RETRY_AFTER_FAILURE: Duration = Duration.ofMinutes(15)

/** No FinTrack APK comes near this (they are about 6 MB); a bigger "release" is not downloaded at all. */
const val MOST_APK_BYTES = 100L * 1000 * 1000

/** "android-build-9": the release workflow's tag. */
private val BUILD_TAG = Regex("""^android-build-([1-9][0-9]{0,8})$""")

/** "sha256:<64 hex digits>": GitHub's digest of an uploaded file. */
private val SHA256_DIGEST = Regex("""^sha256:([0-9a-fA-F]{64})$""")

/** A build that can be offered: everything the app needs to download it and check what it got. */
@Serializable
data class AppRelease(
    /** N in android-build-N, which is also the APK's versionCode. */
    val buildNumber: Int,
    /** When GitHub published it ("2026-11-28T18:23:03Z"), or "" when GitHub didn't say. */
    val publishedAt: String,
    /** FinTrack-N.apk on github.com (it redirects to GitHub's file servers). */
    val apkUrl: String,
    /** The file's size in bytes, as GitHub has it. */
    val sizeBytes: Long,
    /** The file's sha256 as GitHub worked it out, 64 lower-case hex digits. */
    val sha256: String,
)

/** The parts of GitHub's release JSON that matter here. Everything else in it is ignored. */
@Serializable
private class ReleaseJson(
    @SerialName("tag_name") val tagName: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<AssetJson> = emptyList(),
)

@Serializable
private class AssetJson(
    val name: String = "",
    val size: Long = 0,
    /** "uploaded" once the file is all there; "open" while it is still going up. */
    val state: String = "",
    val digest: String? = null,
    @SerialName("browser_download_url") val downloadUrl: String = "",
)

private val releaseJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true // a null where a default exists reads as the default
}

/**
 * The build GitHub's latest release offers, or null when there's nothing usable in it: a draft or a
 * pre-release, a tag that isn't android-build-N, no FinTrack-N.apk (or one still uploading), no sha256 for
 * it, a size that makes no sense, a download address that isn't this repository's, or text that isn't JSON.
 */
fun parseLatestRelease(text: String): AppRelease? {
    val release = try {
        releaseJson.decodeFromString(ReleaseJson.serializer(), text)
    } catch (_: IllegalArgumentException) {
        return null // SerializationException is an IllegalArgumentException
    }
    if (release.draft || release.prerelease) return null

    val buildNumber = BUILD_TAG.matchEntire(release.tagName)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val apk = release.assets.firstOrNull { asset -> asset.name == "FinTrack-$buildNumber.apk" } ?: return null
    if (apk.state != "uploaded") return null

    val sha256 = SHA256_DIGEST.matchEntire(apk.digest.orEmpty())?.groupValues?.get(1)?.lowercase() ?: return null
    if (apk.size <= 0 || apk.size > MOST_APK_BYTES) return null
    if (!isAllowedDownloadUrl(apk.downloadUrl)) return null

    return AppRelease(
        buildNumber = buildNumber,
        publishedAt = release.publishedAt.orEmpty(),
        apkUrl = apk.downloadUrl,
        sizeBytes = apk.size,
        sha256 = sha256,
    )
}

/**
 * True for an address the app will start a download from: https, on github.com itself (no other port, no
 * user name), under this repository's release downloads, with no ".." and nothing after a ? or #.
 */
fun isAllowedDownloadUrl(url: String): Boolean {
    val uri = parseUri(url) ?: return false
    if (!isPlainHttps(uri)) return false
    if (uri.host.lowercase() != "github.com") return false
    if (uri.rawQuery != null || uri.rawFragment != null) return false

    val path = uri.rawPath ?: return false
    if (uri.normalize().rawPath != path) return false // a "/../" would climb out of the releases
    return path.startsWith(RELEASE_DOWNLOAD_PATH) && path.length > RELEASE_DOWNLOAD_PATH.length
}

/**
 * True for an address a download may be redirected to: https, on github.com or one of GitHub's file servers
 * (objects.githubusercontent.com, release-assets.githubusercontent.com). What arrives is still checked against
 * GitHub's sha256 and the app's own signing key, so the host is a first line, not the only one.
 */
fun isAllowedRedirect(url: String): Boolean {
    val uri = parseUri(url) ?: return false
    if (!isPlainHttps(uri)) return false
    val host = uri.host.lowercase()
    return host == "github.com" || host.endsWith(".githubusercontent.com")
}

private fun parseUri(url: String): URI? {
    return try {
        URI(url)
    } catch (_: URISyntaxException) {
        null
    }
}

/** https, a host, the usual port, and no user name or password in front of the host. */
private fun isPlainHttps(uri: URI): Boolean {
    if (uri.scheme?.lowercase() != "https") return false
    if (uri.host.isNullOrEmpty()) return false
    if (uri.rawUserInfo != null) return false
    return uri.port == -1 || uri.port == 443
}

/** Bytes as lower-case hex: a sha256's 32 bytes become 64 digits. */
fun hexOf(bytes: ByteArray): String = bytes.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

/** The sha256 of [bytes], as 64 lower-case hex digits. */
fun sha256Hex(bytes: ByteArray): String = hexOf(MessageDigest.getInstance("SHA-256").digest(bytes))

/** True when two sha256s in hex are the same (case doesn't matter), and both are real ones. */
fun isSameSha256(first: String, second: String): Boolean {
    return first.length == 64 && second.length == 64 && first.equals(second, ignoreCase = true)
}

/** True for a build made on the PC (versionCode 1): it was put there on purpose, so it never looks for updates by itself. */
fun isPcBuild(versionCode: Long): Boolean = versionCode <= PC_BUILD_VERSION_CODE

/**
 * True when the app should ask GitHub again by itself: never on a PC build, and not within 15 minutes of the
 * last try (an answer or not, so a failed check isn't repeated on every return to the app). Otherwise when it
 * never has been answered, or last was more than six hours ago (or "in the future", after the phone's clock
 * was moved back). The manual "Check for updates" doesn't use this: it always asks.
 *
 * @param lastCheckedAt when GitHub last answered, null for never
 * @param lastAttemptedAt when the app last asked, whatever came back, null for never
 */
fun isUpdateCheckDue(lastCheckedAt: Instant?, lastAttemptedAt: Instant?, now: Instant, installedVersionCode: Long): Boolean {
    if (isPcBuild(installedVersionCode)) return false
    if (lastAttemptedAt != null && !lastAttemptedAt.isAfter(now) && Duration.between(lastAttemptedAt, now) < UPDATE_RETRY_AFTER_FAILURE) {
        return false
    }
    if (lastCheckedAt == null || lastCheckedAt.isAfter(now)) return true
    return Duration.between(lastCheckedAt, now) >= UPDATE_CHECK_EVERY
}

/**
 * True when the notice should offer [release]: it's newer than the app on the phone, and "Not now" wasn't
 * pressed for it (or a newer one). A newer build after "Not now" is offered again.
 *
 * @param dismissedBuild the build "Not now" was last pressed for, 0 for never
 */
fun shouldOfferRelease(release: AppRelease?, installedVersionCode: Long, dismissedBuild: Int): Boolean {
    if (release == null) return false
    return release.buildNumber > installedVersionCode && release.buildNumber > dismissedBuild
}

/**
 * What's wrong with a finished download, or null when it's the file GitHub described: the same number of
 * bytes and the same sha256.
 */
fun problemWithDownload(release: AppRelease, byteCount: Long, sha256: String): UpdateProblem? {
    if (byteCount != release.sizeBytes) return UpdateProblem.DOWNLOAD_MISMATCH
    if (!isSameSha256(sha256, release.sha256)) return UpdateProblem.DOWNLOAD_MISMATCH
    return null
}

/**
 * What Android read from a downloaded APK, before it is installed.
 *
 * @param signers the sha256 of each of its signing certificates, in hex
 */
data class ApkFacts(val packageName: String, val versionCode: Long, val signers: Set<String>)

/**
 * What's wrong with a downloaded APK, or null when it's safe to hand to Android: it is FinTrack, it is the
 * build the release said (so newer than the app on the phone), and it is signed with exactly the same
 * certificates as the app on the phone. Android would refuse a different key anyway, but this says why in
 * plain words, and never even asks.
 *
 * @param apk what Android read from the file, or null when it couldn't read it as an APK
 * @param installedSigners the sha256s of the installed app's own signing certificates
 */
fun problemWithApk(
    apk: ApkFacts?,
    release: AppRelease,
    installedPackage: String,
    installedVersionCode: Long,
    installedSigners: Set<String>,
): UpdateProblem? {
    if (apk == null) return UpdateProblem.UNREADABLE_APK
    if (apk.packageName != installedPackage) return UpdateProblem.NOT_FINTRACK
    if (apk.versionCode <= installedVersionCode) return UpdateProblem.NOT_NEWER
    if (apk.versionCode != release.buildNumber.toLong()) return UpdateProblem.DOWNLOAD_MISMATCH
    if (apk.signers.isEmpty() || installedSigners.isEmpty()) return UpdateProblem.WRONG_KEY
    if (apk.signers.map { signer -> signer.lowercase() }.toSet() != installedSigners.map { signer -> signer.lowercase() }.toSet()) {
        return UpdateProblem.WRONG_KEY
    }
    return null
}
