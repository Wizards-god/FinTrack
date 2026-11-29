// FinTrack's notifications.
//
// Each one is posted as two versions. The full version, with amounts, is marked private, and comes
// with a "public version" that never names an amount or a merchant: "October is running 15% ahead of
// September". (This is Android's VISIBILITY_PRIVATE, the thing the website could never do.)
//
// One catch, found by testing: Android only swaps in the public version on the lock screen when the
// PHONE is set to hide sensitive notification content. With the phone's default ("show all content"),
// Android puts the private version on the lock screen as it is, and an app can't override that.
// So FinTrack checks the phone's setting first (see lockScreenHidesContent), and only includes
// amounts when the lock screen will hide them. Otherwise both versions are the discreet one, and
// Accounts says how to switch the phone's setting.
//
// While Hide amounts is on, even the unlocked version stays free of figures.
//
// The monthly recap on the 1st (last month in one line) follows the same rule, on its own channel; see
// postMonthlyRecap, and MonthlyRecaps.kt for when it is sent.
//
// Besides the morning summary there are the heads-ups the website sends after a sync: new unusual
// activity, a budget over or heading over, and money getting tight. They are posted the same way
// (see postHeadsUp); notify/HeadsUps.kt decides which ones are due.
//
// One more is about the app itself: "FinTrack updated to build N", posted after an in-app update because Android
// may not let the app reopen by itself. Nothing private in it (postAppUpdated).
//
// Two are about the sync itself and never carry anything private: "Open FinTrack to sign in again" and
// "FinTrack's nightly sync didn't run". Both are posted whatever the morning summary switch says
// (DailySync decides when), because a missed night or an expired sign-in is worth knowing either way.

package me.parjanya.fintrack.notify

import android.Manifest
import android.app.Notification
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import me.parjanya.fintrack.MainActivity
import me.parjanya.fintrack.R
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.notify.MonthlyRecap
import me.parjanya.fintrack.core.notify.MorningMessage
import me.parjanya.fintrack.core.notify.monthlyRecap
import me.parjanya.fintrack.core.notify.morningMessage
import me.parjanya.fintrack.core.update.APP_UPDATED_BODY
import me.parjanya.fintrack.core.update.appUpdatedTitle
import me.parjanya.fintrack.data.LoadedData
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** The channel the daily summary arrives on. You can silence or restyle it in the phone's settings. */
private const val SUMMARY_CHANNEL_ID = "daily-summary"

/** The channel the monthly recap arrives on, on the 1st. */
private const val RECAP_CHANNEL_ID = "monthly-recap"

/** The channel for "open FinTrack to sign in again". */
private const val ACCOUNT_CHANNEL_ID = "account"

/** The channel for "FinTrack updated to build N", after an update from GitHub. */
private const val UPDATED_CHANNEL_ID = "app-updated"

/** One id per kind of notification, so a new summary replaces yesterday's instead of piling up. */
private const val SUMMARY_NOTIFICATION_ID = 1
private const val SIGN_IN_NOTIFICATION_ID = 2
private const val APP_UPDATED_NOTIFICATION_ID = 5

/** One for the recap, so a sample sent from Accounts replaces the last one rather than adding another. */
private const val RECAP_NOTIFICATION_ID = 4

/** Every heads-up shares this id and is told apart by its tag (an item's id), so each item has its own. */
private const val HEADS_UP_NOTIFICATION_ID = 3

/** The phone's "show sensitive content on the lock screen" setting (Settings.Secure, not in the public API). */
private const val ALLOW_PRIVATE_NOTIFICATIONS_SETTING = "lock_screen_allow_private_notifications"

/** FinTrack gold, for the small icon. */
private const val ACCENT_COLOR = 0xFFC6A15E.toInt()

/**
 * The channels the heads-ups arrive on. Each can be silenced on its own in the phone's settings.
 *
 * @param page the page tapping the notification opens (fintrack://open/<page>), as on the website
 */
enum class HeadsUpChannel(val id: String, val displayName: String, val description: String, val page: String) {
    UNUSUAL_ACTIVITY("unusual-activity", "Unusual activity", "When something new looks unusual", "insights"),
    BUDGETS("budgets", "Budgets", "When a budget is over, or heading over", "overview"),
    FORECAST("forecast", "Money getting tight", "When spendable money looks like it will run short", "spendable"),
    SYNC_LATE("sync-late", "Late sync", "When the nightly sync didn't run", "overview"),
}

/** What one notification says. */
data class NotificationText(val title: String, val body: String)

class Notifier(private val context: Context) {
    /**
     * Tells Android about FinTrack's kinds of notification. Safe to call every time the app starts.
     * Each channel is marked private too, so the phone's "hide sensitive content" setting applies.
     */
    fun createChannels() {
        val summary = NotificationChannel(SUMMARY_CHANNEL_ID, "Daily summary", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A short summary each morning, after the daily sync"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val account = NotificationChannel(ACCOUNT_CHANNEL_ID, "Sign-in", NotificationManager.IMPORTANCE_LOW).apply {
            description = "When FinTrack needs you to sign in to Google again"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val updated = NotificationChannel(UPDATED_CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
            description = "When FinTrack has updated itself to a new build"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC // nothing private in it
        }
        val recap = NotificationChannel(RECAP_CHANNEL_ID, "Monthly recap", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Last month in one line, on the 1st"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(summary)
        manager.createNotificationChannel(recap)
        manager.createNotificationChannel(account)
        manager.createNotificationChannel(updated)
        for (channel in HeadsUpChannel.entries) {
            val headsUp = NotificationChannel(channel.id, channel.displayName, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = channel.description
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(headsUp)
        }
    }

    /** True when Android will actually show a notification: the permission is given and they aren't blocked. */
    fun canNotify(): Boolean {
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return hasPermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Whether the lock screen will hide what a private notification says: true only when the phone has
     * a secure lock (PIN, pattern, password or biometrics) AND is set to hide sensitive content on the
     * lock screen. Null when Android won't say.
     *
     * The setting is "lock_screen_allow_private_notifications": 1 shows everything, 0 hides content.
     * On a Galaxy it's Settings > Notifications > Lock screen notifications > Hide content.
     */
    fun lockScreenHidesContent(): Boolean? {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) return false // anyone can open the phone, so nothing is hidden from them

        return try {
            val allowsPrivateContent = Settings.Secure.getInt(context.contentResolver, ALLOW_PRIVATE_NOTIFICATIONS_SETTING, 1)
            allowsPrivateContent == 0
        } catch (_: SecurityException) {
            null // this Android version doesn't let apps read it
        }
    }

    /**
     * Posts the morning summary for [today].
     *
     * @param amountsHidden Hide amounts is on, so the unlocked version stays free of figures as well
     */
    fun postMorningSummary(data: LoadedData, today: LocalDate, amountsHidden: Boolean) {
        if (!canNotify()) return

        // Amounts only when they're safe: the lock screen will hide them, and Hide amounts is off.
        val amountsAreSafe = lockScreenHidesContent() == true && !amountsHidden
        // Whether the data is old is judged at this moment. The demo's data is always old, so it is judged
        // as of the morning the message is for.
        val judgedAt = if (data.database.source == DataSource.DRIVE) Instant.now() else null
        val discreet = morningMessage(data.database, data.settings.budgets, today, showAmounts = false, now = judgedAt)
        val detailed = if (amountsAreSafe) morningMessage(data.database, data.settings.budgets, today, showAmounts = true, now = judgedAt) else discreet

        val lockScreenVersion = summaryBuilder(discreet).build()
        val notification = summaryBuilder(detailed)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreenVersion)
            .build()

        post(SUMMARY_NOTIFICATION_ID, notification)
    }

    /**
     * Posts the monthly recap for [month], with the morning summary's lock-screen rule: amounts only when the
     * lock screen will hide them and Hide amounts is off; the lock screen itself only ever gets the percentage.
     * Tapping it opens Compare for that month against the one before.
     *
     * @return true when it was posted; false when the month has no data, or Android won't show notifications
     */
    fun postMonthlyRecap(data: LoadedData, month: YearMonth, amountsHidden: Boolean): Boolean {
        if (!canNotify()) return false
        val discreet = monthlyRecap(data.database, month, showAmounts = false) ?: return false

        val amountsAreSafe = lockScreenHidesContent() == true && !amountsHidden
        val detailed = if (amountsAreSafe) monthlyRecap(data.database, month, showAmounts = true) ?: discreet else discreet

        val lockScreenVersion = recapBuilder(discreet).build()
        val notification = recapBuilder(detailed)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreenVersion)
            .build()

        return post(RECAP_NOTIFICATION_ID, notification)
    }

    /**
     * Posts one heads-up. Like the morning summary it comes as two versions: [full] for the unlocked
     * phone and [lockScreen], which never names an amount, a merchant or a category.
     *
     * @param tag tells this heads-up from the others; the same tag replaces the earlier one
     * @return true when it was posted; false when Android won't show notifications (nothing is lost:
     *   the caller then doesn't remember it as sent, so the next sync tries again)
     */
    fun postHeadsUp(channel: HeadsUpChannel, tag: String, full: NotificationText, lockScreen: NotificationText): Boolean {
        if (!canNotify()) return false

        val lockScreenVersion = headsUpBuilder(channel, lockScreen).build()
        val notification = headsUpBuilder(channel, full)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreenVersion)
            .build()

        return post(HEADS_UP_NOTIFICATION_ID, notification, tag)
    }

    /**
     * "FinTrack's nightly sync didn't run": the data is more than 27 hours old when the daily sync downloads it.
     * Nothing private in it, so the lock screen shows the same words.
     *
     * @return true when it was posted; false when Android won't show notifications (the caller then tries
     *   again at the next sync rather than remembering it as sent)
     */
    fun postSyncDidntRun(): Boolean {
        val text = NotificationText(title = "FinTrack's nightly sync didn't run", body = "Your numbers may be out of date.")
        return postHeadsUp(HeadsUpChannel.SYNC_LATE, tag = "sync-late", full = text, lockScreen = text)
    }

    /** The daily sync couldn't run because Google wants you to sign in again. */
    fun postSignInNeeded() {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, ACCOUNT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT_COLOR)
            .setContentTitle("Open FinTrack to sign in again")
            .setContentText("Today's sync is waiting for Google sign-in.")
            .setContentIntent(openApp("accounts"))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // nothing private in it
            .build()
        post(SIGN_IN_NOTIFICATION_ID, notification)
    }

    /**
     * "FinTrack updated to build N": a tap opens the app. Posted after an in-app update, since Android 10 and
     * later often won't let the app reopen by itself. Nothing private in it.
     */
    fun postAppUpdated(buildNumber: Int) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, UPDATED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT_COLOR)
            .setContentTitle(appUpdatedTitle(buildNumber))
            .setContentText(APP_UPDATED_BODY)
            .setContentIntent(openApp("overview"))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // nothing private in it
            .build()
        post(APP_UPDATED_NOTIFICATION_ID, notification)
    }

    /** Takes "FinTrack updated to build N" away: FinTrack is open, so it has done its job. */
    fun clearAppUpdated() {
        NotificationManagerCompat.from(context).cancel(APP_UPDATED_NOTIFICATION_ID)
    }

    private fun summaryBuilder(message: MorningMessage): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, SUMMARY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT_COLOR)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body)) // room for the whole message when expanded
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp("overview"))
            .setAutoCancel(true)
    }

    private fun recapBuilder(recap: MonthlyRecap): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, RECAP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT_COLOR)
            .setContentTitle(recap.title)
            .setContentText(recap.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(recap.body))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openLink(recap.link))
            .setAutoCancel(true)
    }

    private fun headsUpBuilder(channel: HeadsUpChannel, text: NotificationText): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT_COLOR)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.body))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp(channel.page))
            .setAutoCancel(true)
    }

    /** Tapping a notification opens FinTrack on a page: fintrack://open/<page>. */
    private fun openApp(page: String): PendingIntent = openLink("fintrack://open/$page")

    /** Tapping a notification opens one of FinTrack's links (see routeForLink): "fintrack://compare?a=2026-09&b=2026-10". */
    private fun openLink(link: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link), context, MainActivity::class.java)
        return PendingIntent.getActivity(context, link.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** @return false when the permission was taken away between the check and the post */
    private fun post(id: Int, notification: Notification, tag: String? = null): Boolean {
        return try {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
            true
        } catch (_: SecurityException) {
            false // nothing to show, then
        }
    }
}
