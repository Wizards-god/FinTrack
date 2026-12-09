// The daily sync: every morning at about 5 am, FinTrack downloads the database the nightly job wrote
// to Drive (it finishes around 1 am) and posts the morning summary, without the app being opened.
// In the first week of a month it also sends last month's recap (notify/MonthlyRecaps.kt).
//
// Android decides the exact minute. To save battery it may run the sync somewhat later than 5:00,
// for example when the phone is next awake, and it waits for an internet connection.

package me.parjanya.fintrack.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.bestEffort
import me.parjanya.fintrack.data.RememberedSource
import me.parjanya.fintrack.data.drive.AccessTokenResult
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.SignInNeeded
import me.parjanya.fintrack.core.format.syncIsLate
import me.parjanya.fintrack.notify.HeadsUps
import me.parjanya.fintrack.notify.MonthlyRecaps
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** When the daily sync runs, on this phone's clock. */
private val SYNC_TIME: LocalTime = LocalTime.of(5, 0)

private const val WORK_NAME = "daily-sync"

/** If a sync fails (no signal, Drive hiccup), try again after this long, then twice as long, and so on. */
private const val RETRY_AFTER_MINUTES = 15L

/** After this many failed tries, give up until tomorrow. */
private const val MOST_TRIES = 4

object DailySync {
    /** Turns the daily sync on. Safe to call again: an existing schedule is kept. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<DailySyncWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(timeUntilNextSync(ZonedDateTime.now()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_AFTER_MINUTES, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Turns the daily sync off (signing out). */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** How long from [now] until the next 5:00 am. */
    internal fun timeUntilNextSync(now: ZonedDateTime): Duration {
        var nextSync = now.with(SYNC_TIME)
        if (!nextSync.isAfter(now)) nextSync = nextSync.plusDays(1)
        return Duration.between(now, nextSync)
    }
}

class DailySyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as FinTrackApplication
        val preferences = app.preferences.values.first()

        // Only real data syncs. In the demo, or signed out, there is nothing to do.
        if (preferences.rememberedSource != RememberedSource.DRIVE) return Result.success()

        // Asking to save as well as read, once you've allowed it. If Google wants to ask again about
        // saving, the sync still runs read-only (edits wait on the phone) rather than not at all.
        var access = app.googleAuth.accessToken(canSave = preferences.savingAllowed)
        if (access is AccessTokenResult.NeedsConsent && preferences.savingAllowed) {
            access = app.googleAuth.accessToken(canSave = false)
        }
        return when (access) {
            is AccessTokenResult.Granted -> syncWith(app, access.token, isSecondTry = false)
            // Google wants the consent screen again, which needs you. Say so and wait for tomorrow.
            is AccessTokenResult.NeedsConsent -> askToSignInAgain(app)
            is AccessTokenResult.Failed -> retryOrGiveUp()
        }
    }

    private suspend fun syncWith(app: FinTrackApplication, token: String, isSecondTry: Boolean): Result {
        val preferences = app.preferences.values.first()
        return try {
            val data = app.repository.syncFromDrive(token)

            // Notes written in the app that haven't gone yet go now, so tonight's run sees them.
            // A note that can't go stays on the phone for next time; it never fails the sync.
            if (app.notes.all.value.isNotEmpty()) {
                bestEffort { app.notes.sendAndCheck(DriveClient(token), data.database.folderId) }
            }
            // And screenshots shared to FinTrack that couldn't go at the time (offline, sign-in needed).
            if (preferences.savingAllowed && app.screenshots.waitingCount() > 0) {
                bestEffort { app.screenshots.sendAll(DriveClient(token), data.database.folderId) }
            }
            // The same for edits made in the app (a category, a budget…) that couldn't go at the time.
            if (preferences.savingAllowed && app.repository.hasEditsToSend()) {
                bestEffort { app.repository.sendEdits(token) }
            }

            val today = LocalDate.now()
            val alreadySentToday = preferences.lastSummaryDate == today.toString()
            if (preferences.notificationsEnabled && !alreadySentToday) {
                app.notifier.postMorningSummary(data, today, amountsHidden = preferences.amountsHidden)
                app.preferences.setLastSummaryDate(today.toString())
            }

            // Then whatever else is new: unusual activity, a budget over, money getting tight.
            // Each is remembered once sent, so a retried sync never repeats them.
            HeadsUps.sendNew(app, data)

            // On the 1st (or the first sync after it, that week), last month in one line.
            MonthlyRecaps.sendIfDue(app, data)

            // And if tonight's run never happened, say so (once for each missed night).
            warnIfTheNightlySyncDidNotRun(app, data.database.lastSyncAt)
            Result.success()
        } catch (_: SignInNeeded) {
            // The token had gone stale. Drop it and try once more with a fresh one.
            app.googleAuth.forgetToken(token)
            // Drive refused a fresh token too: only signing in again will help.
            if (isSecondTry) return askToSignInAgain(app)
            when (val freshAccess = app.googleAuth.accessToken(canSave = app.preferences.values.first().savingAllowed)) {
                is AccessTokenResult.Granted -> syncWith(app, freshAccess.token, isSecondTry = true)
                is AccessTokenResult.NeedsConsent -> askToSignInAgain(app)
                is AccessTokenResult.Failed -> retryOrGiveUp()
            }
        } catch (_: IOException) {
            retryOrGiveUp()
        }
    }

    /**
     * "Open FinTrack to sign in again". Always posted, whatever the morning summary switch says: without
     * signing in nothing syncs any more, and the numbers go quietly out of date. Nothing more to try today.
     */
    private fun askToSignInAgain(app: FinTrackApplication): Result {
        app.notifier.postSignInNeeded()
        return Result.success()
    }

    /**
     * One discreet heads-up when the data just downloaded is 27 hours old or more, meaning the nightly sync
     * didn't run. It is remembered by the meta.updated it was posted for, so a sync retried (or run again in
     * the app) the same morning doesn't repeat it, and it comes again for the next missed night. It is sent
     * even when the morning summary is switched off.
     */
    private suspend fun warnIfTheNightlySyncDidNotRun(app: FinTrackApplication, lastSyncAt: String) {
        if (!syncIsLate(lastSyncAt, Instant.now())) return
        if (app.preferences.values.first().lateSyncAlertedFor == lastSyncAt) return
        if (app.notifier.postSyncDidntRun()) app.preferences.setLateSyncAlertedFor(lastSyncAt)
    }

    private fun retryOrGiveUp(): Result = if (runAttemptCount < MOST_TRIES) Result.retry() else Result.failure()
}
