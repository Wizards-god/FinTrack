// The heads-up notifications sent after a sync: new unusual activity, a budget over (or heading
// over), and money getting tight. They are the website's notifyAboutNewInsights (ui/notifications.js),
// minus the weekly digest, which the morning summary already covers.
//
// Each one is sent once: its id is remembered in AppPreferences when Android really showed it, so a
// notification Android refused (permission off) is tried again at the next sync.
//
// What a notification may say follows the phone's lock-screen setting, as the morning summary does
// (see Notifier.kt): amounts, merchants and categories appear only when the lock screen hides
// notification content and Hide amounts is off. Otherwise there is one safe notification per kind
// ("2 new things to look at"), like the website's discreet mode. Either way the lock screen only
// ever shows the safe version.
//
// Never for the demo: that data is made up.

package me.parjanya.fintrack.notify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.finance.activeAnomalies
import me.parjanya.fintrack.core.finance.budgetAlerts
import me.parjanya.fintrack.core.finance.budgetAlertsSummary
import me.parjanya.fintrack.core.finance.forecastAlert
import me.parjanya.fintrack.core.finance.referenceDate
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.data.LoadedData
import me.parjanya.fintrack.data.NotifiedKind
import java.time.LocalDate

/** One each for the first 3 new items, then one summary for the rest. */
private const val MOST_SEPARATE_NOTIFICATIONS = 3

/** Older unusual items aren't news any more; they are waiting on the Insights page. */
private const val NEWS_WITHIN_DAYS = 7

object HeadsUps {
    /** A sync in the app and the 5 am sync may finish together; one at a time keeps an item from being sent twice. */
    private val oneAtATime = Mutex()

    /**
     * Sends whatever is new in [data]. Called after the 5 am sync and after a sync in the app.
     * Does nothing for the demo, when the notifications are switched off, or when Android won't show them.
     */
    suspend fun sendNew(app: FinTrackApplication, data: LoadedData) {
        if (data.database.source != DataSource.DRIVE) return

        oneAtATime.withLock {
            val preferences = app.preferences.values.first()
            if (!preferences.notificationsEnabled || !app.notifier.canNotify()) return

            val today = referenceDate(data.database, LocalDate.now())
            // Amounts are only safe when the lock screen hides them and Hide amounts is off.
            val mayShowDetails = app.notifier.lockScreenHidesContent() == true && !preferences.amountsHidden
            val sender = Sender(app, data, today, mayShowDetails)

            // One kind failing is never worth interrupting the others (or the sync) over.
            // Being cancelled is not a failure, though: that one is passed on so the work really stops.
            attempt { sender.sendUnusualActivity(preferences.notifiedUnusualActivity.toSet()) }
            attempt { sender.sendBudgets(preferences.notifiedBudgets.toSet()) }
            attempt { sender.sendForecast(preferences.notifiedForecast.toSet()) }
        }
    }
}

/** Runs one kind of sending, ignoring any failure except being cancelled (which must stop the work). */
private suspend fun attempt(sendOneKind: suspend () -> Unit) {
    try {
        sendOneKind()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Left unsent; the next sync tries again, since nothing was remembered as sent.
    }
}

/** Everything one round of sending needs, so the three kinds below read without long parameter lists. */
private class Sender(
    private val app: FinTrackApplication,
    private val data: LoadedData,
    private val today: LocalDate,
    private val mayShowDetails: Boolean,
) {
    /**
     * Unusual items from the last 7 days that haven't been sent. Detailed: one notification per item,
     * up to 3, then one "2 more things" summary. Discreet: one notification saying how many.
     */
    suspend fun sendUnusualActivity(alreadySent: Set<String>) {
        val oldestWorthSending = today.minusDays((NEWS_WITHIN_DAYS - 1).toLong())
        val newItems = activeAnomalies(data.database, data.settings.dismissed, today)
            .filter { anomaly -> anomaly.id !in alreadySent && anomaly.date >= oldestWorthSending }
        if (newItems.isEmpty()) return

        val channel = HeadsUpChannel.UNUSUAL_ACTIVITY
        val idsShown = mutableListOf<String>()
        val safeForLockScreen = NotificationText("A new thing to look at", "Open FinTrack to see what looks unusual.")

        if (mayShowDetails) {
            for (anomaly in newItems.take(MOST_SEPARATE_NOTIFICATIONS)) {
                // The tag is the item's id: if it were ever shown again, it replaces the old notification.
                val wasShown = app.notifier.postHeadsUp(channel, anomaly.id, NotificationText(anomaly.title, anomaly.message), safeForLockScreen)
                if (wasShown) idsShown.add(anomaly.id)
            }
            val summarized = newItems.drop(MOST_SEPARATE_NOTIFICATIONS)
            if (summarized.isNotEmpty()) {
                val summary = NotificationText("${countOf(summarized.size, "more thing")} to look at", "Open FinTrack to see everything that looks unusual.")
                val wasShown = app.notifier.postHeadsUp(channel, "insights-summary", summary, summary)
                if (wasShown) idsShown.addAll(summarized.map { anomaly -> anomaly.id }) // the summary covers all of them
            }
        } else {
            val summary = NotificationText("${countOf(newItems.size, "new thing")} to look at", "Open FinTrack to see what looks unusual.")
            val wasShown = app.notifier.postHeadsUp(channel, "insights-summary", summary, summary)
            if (wasShown) idsShown.addAll(newItems.map { anomaly -> anomaly.id })
        }

        app.preferences.addNotifiedIds(NotifiedKind.UNUSUAL_ACTIVITY, idsShown)
    }

    /**
     * Budgets that are over, or heading over, this month. Each is sent once (its id includes the
     * month, the category and which of the two it is). Detailed: a notification per category, up to 3,
     * then a summary. Discreet: one that says only that a budget needs a look.
     */
    suspend fun sendBudgets(alreadySent: Set<String>) {
        val newAlerts = budgetAlerts(data.database, data.settings.budgets, today)
            .filter { alert -> alert.id !in alreadySent }
        if (newAlerts.isEmpty()) return

        val channel = HeadsUpChannel.BUDGETS
        val idsShown = mutableListOf<String>()

        if (mayShowDetails) {
            for (alert in newAlerts.take(MOST_SEPARATE_NOTIFICATIONS)) {
                val safeForLockScreen = NotificationText(alert.discreetTitle, alert.discreetMessage)
                val wasShown = app.notifier.postHeadsUp(channel, alert.id, NotificationText(alert.title, alert.message), safeForLockScreen)
                if (wasShown) idsShown.add(alert.id)
            }
            val summarized = newAlerts.drop(MOST_SEPARATE_NOTIFICATIONS)
            if (summarized.isNotEmpty()) {
                val summary = NotificationText("${countOf(summarized.size, "more budget")} to look at", "Open FinTrack to see where you stand.")
                val wasShown = app.notifier.postHeadsUp(channel, "budget-summary", summary, summary)
                if (wasShown) idsShown.addAll(summarized.map { alert -> alert.id }) // the summary covers all of them
            }
        } else {
            val summary = NotificationText(budgetAlertsSummary(newAlerts.size), newAlerts.first().discreetMessage)
            val wasShown = app.notifier.postHeadsUp(channel, "budget-summary", summary, summary)
            if (wasShown) idsShown.addAll(newAlerts.map { alert -> alert.id })
        }

        app.preferences.addNotifiedIds(NotifiedKind.BUDGETS, idsShown)
    }

    /**
     * "At your usual pace, money gets tight around Nov 28." The forecast says when there's something
     * to warn about; its id includes the level and the month, so the same trouble is sent once.
     * Detailed ones give the date; discreet ones just say there's something to look at.
     */
    suspend fun sendForecast(alreadySent: Set<String>) {
        val alert = forecastAlert(data.database, today) ?: return
        if (alert.id in alreadySent) return

        val safeForLockScreen = NotificationText(alert.discreetTitle, alert.discreetMessage)
        val full = if (mayShowDetails) NotificationText(alert.title, alert.message) else safeForLockScreen
        val wasShown = app.notifier.postHeadsUp(HeadsUpChannel.FORECAST, "forecast", full, safeForLockScreen)
        if (wasShown) app.preferences.addNotifiedIds(NotifiedKind.FORECAST, listOf(alert.id))
    }
}
