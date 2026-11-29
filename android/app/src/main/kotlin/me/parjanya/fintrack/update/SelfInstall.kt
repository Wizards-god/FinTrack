// Installing a checked APK over this FinTrack, with Android's PackageInstaller: the same way an app store
// does it, so nothing has to be opened in the Files app.
//
//   1. The APK is written into an install session (the session keeps its own copy, so the downloaded file is
//      deleted straight away) and committed.
//   2. Android answers on InstallStatusReceiver. The first time, it nearly always wants you to confirm: the
//      receiver opens Android's own "Do you want to update this app?" screen. Once FinTrack itself has
//      installed an update, Android may let the next ones go without asking (setRequireUserAction).
//   3. Android stops FinTrack, swaps in the new build, and tells the new build it replaced the old one
//      (MY_PACKAGE_REPLACED): AppUpdatedReceiver, but only after an update FinTrack started, so a build put on
//      with adb or the Files app says nothing. It tries to open the app again, which Android 10 and later often
//      refuse (an app with no window may not start one), so it also posts a discreet "FinTrack updated to
//      build N" notification: tapping it opens the app.
//   A cancel on Android's screen, or a refusal, comes back to the receiver, which says so in a toast and
//   leaves a report (InstallReports) for the notice to show.
//
// Only Android's own classes, kotlinx and :core here, so it type-checks against Android's API on its own
// (fwcheck.sh). Both receivers are declared in the manifest, not exported: only Android reaches them.

package me.parjanya.fintrack.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.parjanya.fintrack.core.update.INSTALL_CANCELLED_MESSAGE
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.notify.Notifier
import java.io.File
import java.io.IOException

/** Where downloads wait, in the app's cache (so Android may clear it, and it never goes into a backup). */
fun updatesFolder(context: Context): File = File(context.cacheDir, "updates")

/** True when Android lets FinTrack install apps ("Install unknown apps", which you allow once in Settings). */
fun canInstallUpdates(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

/** The Settings page where FinTrack may be allowed to install unknown apps, opened at FinTrack's own switch. */
fun unknownAppsSettingsIntent(context: Context): Intent {
    return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
}

/**
 * Hands the APK at [apk] to Android to install over this app. Answers null once it's committed (what Android
 * does next arrives on InstallStatusReceiver), or why it couldn't be. The file is deleted either way: the
 * session has its own copy. Blocking (it copies the file): call it off the main thread.
 */
fun installApk(context: Context, apk: File, buildNumber: Int): UpdateProblem? {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setAppPackageName(context.packageName)
    params.setSize(apk.length())
    params.setInstallReason(PackageManager.INSTALL_REASON_USER)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Android asks you to confirm unless FinTrack is the app that installed the build already on the phone, so
        // the first update (over one opened from the Files app) asks; later ones may go straight in after Install.
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }

    var sessionId = -1
    try {
        sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("FinTrack-$buildNumber.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            // Remembered before committing (and written at once), since Android may stop FinTrack any moment after.
            InstallReports.rememberUpdating(context, buildNumber)
            session.commit(statusReceiver(context, sessionId))
        }
        return null
    } catch (exception: IOException) {
        abandon(installer, sessionId)
        InstallReports.forgetUpdating(context)
        val message = exception.message.orEmpty()
        val isFull = message.contains("ENOSPC") || message.contains("space", ignoreCase = true)
        return if (isFull) UpdateProblem.NO_SPACE else UpdateProblem.INSTALL_FAILED
    } catch (_: SecurityException) {
        abandon(installer, sessionId)
        InstallReports.forgetUpdating(context)
        return UpdateProblem.INSTALL_BLOCKED
    } catch (_: RuntimeException) {
        // The installer can also refuse with IllegalStateException (too many open sessions) or
        // IllegalArgumentException. This comes after the SecurityException above, which is one of these too.
        abandon(installer, sessionId)
        InstallReports.forgetUpdating(context)
        return UpdateProblem.INSTALL_FAILED
    } finally {
        apk.delete()
    }
}

/**
 * Clears up after anything that never finished: downloads left in the cache, and install sessions of
 * FinTrack's that were opened but never committed (the app was stopped while writing one). A committed
 * session waiting on Android's confirm screen is left alone. Call it when the app starts, off the main thread.
 */
fun clearUnfinishedUpdates(context: Context) {
    updatesFolder(context).listFiles()?.forEach { file -> file.delete() }
    val installer = context.packageManager.packageInstaller
    for (session in installer.mySessions) {
        if (!session.isCommitted) abandon(installer, session.sessionId)
    }
}

private fun abandon(installer: PackageInstaller, sessionId: Int) {
    if (sessionId < 0) return
    try {
        installer.abandonSession(sessionId)
    } catch (_: SecurityException) {
        // Already gone.
    }
}

/**
 * Where Android sends the session's answers: InstallStatusReceiver, by name. Mutable, because Android adds
 * the status (and its confirm screen) to the intent; Android 12 and later make that explicit.
 */
private fun statusReceiver(context: Context, sessionId: Int): IntentSender {
    val intent = Intent(context, InstallStatusReceiver::class.java).setPackage(context.packageName)
    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    return PendingIntent.getBroadcast(context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender
}

/** Android's answer to an install, put in the app's words. */
private fun problemForStatus(status: Int): UpdateProblem = when (status) {
    PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateProblem.NO_SPACE
    PackageInstaller.STATUS_FAILURE_BLOCKED -> UpdateProblem.INSTALL_BLOCKED
    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> UpdateProblem.INSTALL_CONFLICT
    PackageInstaller.STATUS_FAILURE_INVALID -> UpdateProblem.UNREADABLE_APK
    else -> UpdateProblem.INSTALL_FAILED
}

/** Hears how an install went, from Android. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> showConfirmScreen(context, intent)
            // Often heard only by the new build, after Android has swapped it in. AppUpdatedReceiver opens it, and
            // may hear first, so the update marker is left for it.
            PackageInstaller.STATUS_SUCCESS -> InstallReports.clearReport(context)
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                InstallReports.post(context, InstallReport.Cancelled)
                Toast.makeText(context, INSTALL_CANCELLED_MESSAGE, Toast.LENGTH_LONG).show()
            }
            else -> {
                val problem = problemForStatus(status)
                InstallReports.post(context, InstallReport.Failed(problem))
                Toast.makeText(context, problem.sentence, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Opens Android's "Do you want to update this app?" screen, and keeps it so the notice can open it again. */
    private fun showConfirmScreen(context: Context, intent: Intent) {
        val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        if (confirm == null) {
            InstallReports.post(context, InstallReport.Failed(UpdateProblem.INSTALL_FAILED))
            return
        }
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        InstallReports.keepConfirmScreen(confirm)
        // If FinTrack was sent to the background meanwhile, Android may not let it open the screen now; the
        // notice's "Open installer" opens the same screen later.
        openConfirmScreen(context)
    }
}

/** Opens Android's confirm screen for the install waiting on it, if there is one. True when it opened. */
fun openConfirmScreen(context: Context): Boolean {
    val confirm = InstallReports.confirmScreen ?: return false
    return try {
        context.startActivity(confirm)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/**
 * Hears that the new build has replaced the old one (Android tells only the app itself), when FinTrack started
 * that update in the last half hour. It tries to open FinTrack again, and posts a notification that does the same
 * on a tap, because Android 10 and later may silently refuse to start an activity from here.
 */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val build = InstallReports.takeUpdatingTo(context) ?: return

        val installedVersion = try {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        } catch (_: PackageManager.NameNotFoundException) {
            return
        }
        if (installedVersion < build) return

        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                // A best effort: Android 10 and later usually drop this without an error.
                context.startActivity(launch)
            } catch (_: ActivityNotFoundException) {
                // Nothing to open: the update is in, and FinTrack's icon opens it.
            } catch (_: SecurityException) {
                // Android didn't let it open by itself; the notification below is the way back in.
            }
        }

        // The sure way: a tap on a notification is always allowed to open the app. Skipped quietly when
        // notifications aren't allowed (Notifier checks).
        val notifier = Notifier(context)
        notifier.createChannels()
        notifier.postAppUpdated(build)
    }
}

/** What happened to an install that didn't go in, for the notice. */
sealed interface InstallReport {
    /** Cancel on Android's screen: nothing changed, and the build is offered again. */
    data object Cancelled : InstallReport

    /** Android refused it. */
    data class Failed(val problem: UpdateProblem) : InstallReport
}

/**
 * The receivers' side of an install, shared with AppUpdates.kt: the last report (kept in a small preferences
 * file, so one that arrives while no screen is open is still shown next time), Android's confirm screen while
 * one is waiting, and which build an update FinTrack started is going to.
 */
object InstallReports {
    private const val FILE = "fintrack-updates"
    private const val KEY_REPORT = "report"
    private const val KEY_UPDATING_TO = "updating_to_build"
    private const val KEY_UPDATING_SINCE = "updating_since_ms"
    private const val CANCELLED = "cancelled"
    private const val FAILED_PREFIX = "failed:"

    /** An update FinTrack started counts as its own for this long (AppUpdatedReceiver). */
    private const val UPDATING_COUNTS_FOR_MS = 30 * 60 * 1000L

    private val mutableChanges = MutableStateFlow(0)

    /** Goes up by one whenever there is something new: a report, or a confirm screen to open. */
    val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    /** Android's confirm screen for the install waiting on it, or null. Kept in memory only. */
    @Volatile
    var confirmScreen: Intent? = null
        private set

    private fun store(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun keepConfirmScreen(confirm: Intent) {
        confirmScreen = confirm
        mutableChanges.update { count -> count + 1 }
    }

    /** The install didn't go in. Keeps the report for the notice, and clears the confirm screen and the update marker. */
    fun post(context: Context, report: InstallReport) {
        val stored = when (report) {
            InstallReport.Cancelled -> CANCELLED
            is InstallReport.Failed -> FAILED_PREFIX + report.problem.name
        }
        store(context).edit()
            .putString(KEY_REPORT, stored)
            .remove(KEY_UPDATING_TO)
            .remove(KEY_UPDATING_SINCE)
            .apply()
        confirmScreen = null
        mutableChanges.update { count -> count + 1 }
    }

    /** The install went in: there is nothing to report, and no confirm screen waiting. */
    fun clearReport(context: Context) {
        store(context).edit().remove(KEY_REPORT).apply()
        confirmScreen = null
        mutableChanges.update { count -> count + 1 }
    }

    /** The report waiting to be shown, if any, and forgets it. */
    fun take(context: Context): InstallReport? {
        val preferences = store(context)
        val stored = preferences.getString(KEY_REPORT, null) ?: return null
        preferences.edit().remove(KEY_REPORT).apply()
        if (stored == CANCELLED) return InstallReport.Cancelled
        val name = stored.removePrefix(FAILED_PREFIX)
        val problem = UpdateProblem.entries.firstOrNull { entry -> entry.name == name } ?: UpdateProblem.INSTALL_FAILED
        return InstallReport.Failed(problem)
    }

    /** FinTrack is about to commit an update to [buildNumber]. Written at once (commit), since Android may stop the app next. */
    fun rememberUpdating(context: Context, buildNumber: Int) {
        store(context).edit()
            .putInt(KEY_UPDATING_TO, buildNumber)
            .putLong(KEY_UPDATING_SINCE, System.currentTimeMillis())
            .commit()
    }

    fun forgetUpdating(context: Context) {
        store(context).edit().remove(KEY_UPDATING_TO).remove(KEY_UPDATING_SINCE).apply()
    }

    /** The build an update FinTrack started in the last half hour was going to, or null; forgets it either way. */
    fun takeUpdatingTo(context: Context): Int? {
        val preferences = store(context)
        val build = preferences.getInt(KEY_UPDATING_TO, 0)
        val since = preferences.getLong(KEY_UPDATING_SINCE, 0L)
        forgetUpdating(context)
        if (build <= 0) return null
        val age = System.currentTimeMillis() - since
        return if (age in 0..UPDATING_COUNTS_FOR_MS) build else null
    }
}
