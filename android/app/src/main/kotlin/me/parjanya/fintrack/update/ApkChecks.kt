// The last look at a downloaded APK before Android is asked to install it: Android reads the file, and
// core's problemWithApk decides. It must be FinTrack, the build the release named (so newer than this one),
// and signed with exactly the same certificates as the FinTrack on this phone. Anything else is refused in
// plain words and the file is deleted, so a wrong file never even reaches Android's install screen.
//
// Only Android's own classes and :core here, so it type-checks on its own (fwcheck.sh). The installed
// versionCode is passed in, since BuildConfig isn't available to a file checked that way.

package me.parjanya.fintrack.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import me.parjanya.fintrack.core.update.ApkFacts
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.core.update.problemWithApk
import me.parjanya.fintrack.core.update.sha256Hex
import java.io.File

/**
 * Checks the APK at [apk] against this app, and deletes it if it doesn't pass. Answers null when it may be
 * installed. Blocking (Android reads the whole file): call it off the main thread.
 */
fun checkDownloadedApk(context: Context, apk: File, release: AppRelease, installedVersionCode: Long): UpdateProblem? {
    val packageManager = context.packageManager
    val archive = readArchive(packageManager, apk)
    val facts = archive?.let { info -> ApkFacts(info.packageName.orEmpty(), info.longVersionCode, signerFingerprints(info)) }
    val installedSigners = installedSigners(context)

    val problem = problemWithApk(facts, release, context.packageName, installedVersionCode, installedSigners)
    if (problem != null) apk.delete()
    return problem
}

/** The sha256s of the signing certificates of the FinTrack installed on this phone (empty if Android won't say). */
fun installedSigners(context: Context): Set<String> {
    val info = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        return emptySet()
    }
    return signerFingerprints(info)
}

/** Android's reading of an APK file, with its signing certificates, or null when it isn't one. */
private fun readArchive(packageManager: PackageManager, apk: File): PackageInfo? {
    if (!apk.isFile) return null
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
    }
}

/**
 * The sha256 of each signing certificate, as a set: every signer when there are several, otherwise the
 * signer's history (just the one certificate unless the key was ever rotated). Read the same way for the
 * download and for the installed app, so the two sets compare like with like.
 */
private fun signerFingerprints(info: PackageInfo): Set<String> {
    val signingInfo = info.signingInfo ?: return emptySet()
    val certificates = if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
    return certificates.orEmpty().map { certificate -> sha256Hex(certificate.toByteArray()) }.toSet()
}
