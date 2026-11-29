// New builds from GitHub, from finding one to installing it: the part of updating that knows about the rest of
// the app (the preferences, the build's own version). The network, the checks on the file and Android's
// installer are in ReleaseDownloads.kt, ApkChecks.kt and SelfInstall.kt; the decisions and the words are in
// :core (core/update).
//
//   - When FinTrack opens or comes back, it asks GitHub for the newest release, at most every 6 hours, and never
//     by itself on a build made on the PC (versionCode 1), which was put on the phone on purpose. After a try
//     that got no answer it waits 15 minutes, so coming back to the app again and again doesn't keep asking.
//   - A newer build shows a notice on every page: Install or Not now (Not now hides it until a newer build).
//   - Install downloads it, checks it, and hands it to Android, with the progress in the notice.
//
// It belongs to the whole process (FinTrackApplication), not to a screen, so a download carries on through a
// rotation, and the install's answer from Android has somewhere to go.

package me.parjanya.fintrack.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.BuildConfig
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.core.update.UpdateCheckResult
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.core.update.UpdateStep
import me.parjanya.fintrack.core.update.isUpdateCheckDue
import me.parjanya.fintrack.core.update.parseLatestRelease
import me.parjanya.fintrack.core.update.shouldOfferRelease
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * The build on offer and where it's at, for the notice.
 *
 * @param canOpenInstaller Android's confirm screen is waiting, and can be opened again from the notice
 */
data class UpdateOffer(val release: AppRelease, val step: UpdateStep, val canOpenInstaller: Boolean = false)

class AppUpdates(private val app: FinTrackApplication) {
    /** This build's number: the N of the GitHub release it came from (android-build-N), or 1 for a build made on the PC. */
    val installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Where the build on offer is at. Only Install, Cancel, Not now and Android's answers move it. */
    private val step = MutableStateFlow<UpdateStep>(UpdateStep.Ready)

    /** The download and install under way, if one is. */
    private var installJob: Job? = null

    /** One question to GitHub at a time (opening the app and Check for updates can ask together). */
    private val checkLock = Mutex()

    /** The build the notice offers, or null when there's none (none newer, or Not now was pressed for it). */
    val offer: StateFlow<UpdateOffer?> = combine(app.preferences.values, step, InstallReports.changes) { preferences, currentStep, _ ->
        val release = preferences.updateRelease
        if (release == null || !shouldOfferRelease(release, installedVersionCode, preferences.updateDismissedBuild)) {
            null
        } else {
            UpdateOffer(release, currentStep, canOpenInstaller = currentStep == UpdateStep.Installing && InstallReports.confirmScreen != null)
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        // A download or a half-written install left from last time (the app was stopped) is cleared away.
        scope.launch(Dispatchers.IO) { clearUnfinishedUpdates(app) }

        // Android's answers to an install: a cancel offers the build again, a refusal says why. A report left
        // while no screen was open (or by the previous process) is picked up here when the app starts.
        scope.launch {
            InstallReports.changes.collect {
                when (val report = InstallReports.take(app)) {
                    null -> {}
                    InstallReport.Cancelled -> { step.value = UpdateStep.Ready }
                    is InstallReport.Failed -> { step.value = UpdateStep.Failed(report.problem) }
                }
            }
        }
    }

    /**
     * FinTrack opened or came back: asks GitHub, if it's been 6 hours and the last try wasn't in the last
     * 15 minutes (never by itself on a PC build).
     */
    fun checkIfDue() {
        scope.launch {
            val preferences = app.preferences.values.first()
            val lastCheckedAt = parseTimestamp(preferences.updateLastCheckedAt)
            val lastAttemptedAt = parseTimestamp(preferences.updateLastAttemptedAt)
            if (isUpdateCheckDue(lastCheckedAt, lastAttemptedAt, Instant.now(), installedVersionCode)) askGitHub()
        }
    }

    /**
     * Accounts' Check for updates: asks GitHub now, on any build. Asking is wanting to know, so a build that
     * Not now had hidden is offered again.
     */
    suspend fun checkNow(): UpdateCheckResult {
        val result = askGitHub()
        if (result is UpdateCheckResult.Answered && result.release != null) app.preferences.setUpdateDismissedBuild(0)
        return result
    }

    private suspend fun askGitHub(): UpdateCheckResult = checkLock.withLock {
        val result = withContext(Dispatchers.IO) {
            try {
                UpdateCheckResult.Answered(parseLatestRelease(fetchLatestReleaseText()))
            } catch (_: IOException) {
                UpdateCheckResult.Unreachable
            } catch (_: SecurityException) {
                UpdateCheckResult.Unreachable
            }
        }
        // Every try is noted, so a failed one isn't repeated at once (checkIfDue); only an answer counts as
        // checked, so after a failure the next try still comes in 15 minutes, not 6 hours.
        app.preferences.setUpdateAttempt(Instant.now())
        if (result is UpdateCheckResult.Answered) {
            val previous = app.preferences.values.first().updateRelease
            app.preferences.setUpdateCheck(Instant.now(), result.release)
            // A different build than the one the notice was about starts afresh (an old failure isn't about it).
            if (result.release?.buildNumber != previous?.buildNumber && installJob?.isActive != true) step.value = UpdateStep.Ready
        }
        result
    }

    /**
     * Install on the notice. If Android doesn't let FinTrack install apps yet, opens the Settings switch for it
     * and says to tap Install again; otherwise downloads, checks and installs the build on offer.
     *
     * @param context the screen it was pressed on, to open Settings from
     */
    fun install(context: Context) {
        val release = offer.value?.release ?: return
        if (installJob?.isActive == true || step.value == UpdateStep.Installing) return

        if (!canInstallUpdates(app)) {
            step.value = UpdateStep.NeedsPermission
            val settings = unknownAppsSettingsIntent(app)
            if (context !is Activity) settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(settings)
            } catch (_: ActivityNotFoundException) {
                // The notice still says what to allow; it's under Settings > Apps > FinTrack too.
            }
            return
        }

        installJob = scope.launch { downloadCheckAndInstall(release) }
    }

    private suspend fun downloadCheckAndInstall(release: AppRelease) {
        step.value = UpdateStep.Downloading(0)
        val apk = File(updatesFolder(app), "FinTrack-${release.buildNumber}.apk")
        try {
            val problem = downloadApk(release, apk) { percent -> step.value = UpdateStep.Downloading(percent) }
                ?: withContext(Dispatchers.IO) { checkDownloadedApk(app, apk, release, installedVersionCode) }
                ?: installCheckedApk(apk, release)
            if (problem != null) {
                withContext(Dispatchers.IO) { apk.delete() }
                step.value = UpdateStep.Failed(problem)
            }
        } catch (cancelled: CancellationException) {
            // Cancel on the notice: downloadApk has deleted what came down; this makes sure of it.
            withContext(NonCancellable + Dispatchers.IO) { apk.delete() }
            step.value = UpdateStep.Ready
            throw cancelled
        } catch (_: RuntimeException) {
            // Something unexpected. This runs on a scope with no handler, so left alone it would stop the app,
            // and the notice would stay on Installing. The "updating" mark is forgotten too, so a later
            // reopen of the app isn't taken for the end of an update.
            withContext(NonCancellable + Dispatchers.IO) {
                apk.delete()
                InstallReports.forgetUpdating(app)
            }
            step.value = UpdateStep.Failed(UpdateProblem.INSTALL_FAILED)
        }
    }

    /** Hands the checked file to Android. From here on only Android's answer (InstallReports) moves the notice on. */
    private suspend fun installCheckedApk(apk: File, release: AppRelease) = withContext(NonCancellable + Dispatchers.IO) {
        step.value = UpdateStep.Installing
        installApk(app, apk, release.buildNumber)
    }

    /** Cancel on the notice while downloading. Nothing that came down is kept. */
    fun cancelDownload() {
        if (step.value is UpdateStep.Downloading) installJob?.cancel()
    }

    /** Not now on the notice: hidden until a newer build than this one. */
    fun notNow() {
        val release = offer.value?.release ?: return
        if (installJob?.isActive == true) return
        step.value = UpdateStep.Ready
        scope.launch { app.preferences.setUpdateDismissedBuild(release.buildNumber) }
    }

    /** Open installer on the notice: Android's confirm screen again, when it didn't come up by itself. */
    fun openInstaller(context: Context) {
        openConfirmScreen(context)
    }
}
