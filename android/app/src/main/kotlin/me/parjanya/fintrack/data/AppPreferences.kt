// The handful of choices that stay on this phone: the theme, Hide amounts, where the data came
// from last time, and what the app last heard from GitHub about a new build. They are kept in a small preferences file (Jetpack DataStore), never in Drive.

package me.parjanya.fintrack.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.core.format.LateNoticeHiding
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.ui.theme.ThemeMode
import java.time.Instant

private val Context.preferencesStore: DataStore<Preferences> by preferencesDataStore(name = "fintrack-preferences")

/** Where the database shown last time came from. */
enum class RememberedSource {
    /** Nothing yet: show the welcome screen. */
    NONE,
    DEMO,
    DRIVE,
}

/** Where the home-screen widgets take their colours from. */
enum class WidgetColours {
    /** The phone's colour palette (One UI's, from the wallpaper or the chosen colour theme). */
    PHONE_THEME,

    /** FinTrack's own gold and charcoal. */
    FINTRACK,
}

/** The typeface the app's text is set in. See ui/theme/Fonts.kt. */
enum class AppFont {
    /** Whatever the phone uses: One UI Sans, or the font picked in Settings. */
    PHONE,
    POPPINS,
    INTER,
    DM_SANS,
    NUNITO,
}

/**
 * The kinds of heads-up FinTrack sends besides the morning summary, each with its own "sent already"
 * list (the website's ft.notified, ft.notifiedBudgets and ft.notifiedForecast).
 */
enum class NotifiedKind {
    /** New unusual activity: the ids of the items already sent. */
    UNUSUAL_ACTIVITY,

    /** Budgets over or heading over: ids like "budget:2026-10:Dining Out:over". */
    BUDGETS,

    /** The money-gets-tight warning: ids like "forecast:below-zero:2026-11". */
    FORECAST,
}

/** The choices as they are right now. */
data class PreferenceValues(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useWallpaperColors: Boolean = false,
    val amountsHidden: Boolean = false,
    val rememberedSource: RememberedSource = RememberedSource.NONE,
    /** The morning summary is wanted. (Android's own permission is asked for when this is switched on.) */
    val notificationsEnabled: Boolean = false,
    /** The day the last morning summary was posted ("2026-10-17"), so a retried sync never sends two. */
    val lastSummaryDate: String = "",
    val widgetColours: WidgetColours = WidgetColours.PHONE_THEME,
    /** You've written a note, so FinTrack asks Google for permission to save as well as read. */
    val savingAllowed: Boolean = false,
    val font: AppFont = AppFont.PHONE,
    /** "Lock FinTrack": ask for a fingerprint, face or PIN when the app opens (security/AppLock.kt). */
    val appLockEnabled: Boolean = false,
    /** The Google account FinTrack last signed in with, shown in Accounts. Empty until Drive has told us. */
    val signedInEmail: String = "",
    /** Ids of the heads-up notifications already sent, oldest first, so each is sent only once. */
    val notifiedUnusualActivity: List<String> = emptyList(),
    val notifiedBudgets: List<String> = emptyList(),
    val notifiedForecast: List<String> = emptyList(),
    /** "Nothing new, hide for a day" was pressed: the late-sync notice and the widgets' amber line stay quiet until then. */
    val lateNoticeHiding: LateNoticeHiding? = null,
    /** The meta.updated the "nightly sync didn't run" heads-up was last posted for, so it comes once per missed night. */
    val lateSyncAlertedFor: String = "",
    /**
     * Android's "Allow FinTrack to send notifications?" has been asked once after Drive was connected, so it is
     * never asked again, whatever the answer. (The morning summary switch asks on its own when it is turned on.)
     */
    val notificationPermissionAsked: Boolean = false,
    /**
     * The monthly recap on the 1st (notify/MonthlyRecaps.kt). On unless switched off; it still only arrives when
     * Android allows FinTrack's notifications.
     */
    val monthlyRecapEnabled: Boolean = true,
    /** The month whose recap was last sent or skipped ("2026-10"), so each month's comes once. "" before the first. */
    val lastRecapMonth: String = "",
    /** When GitHub last answered about a new build ("2026-11-29T08:00:00Z"), "" for never (update/AppUpdates.kt). */
    val updateLastCheckedAt: String = "",
    /** When the app last asked GitHub, answered or not, so a failed check waits 15 minutes; "" for never. */
    val updateLastAttemptedAt: String = "",
    /** The newest build GitHub offered then, kept so the notice stays up between checks; null for none. */
    val updateRelease: AppRelease? = null,
    /** The build "Not now" was pressed for, 0 for never: the notice stays away until a newer one. */
    val updateDismissedBuild: Int = 0,
)

/** Ids already sent are kept to this many; the oldest are dropped so the list can't grow forever (as on the website). */
private const val MOST_IDS_REMEMBERED = 500

class AppPreferences(private val context: Context) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val useWallpaperColors = booleanPreferencesKey("use_wallpaper_colors")
        val amountsHidden = booleanPreferencesKey("amounts_hidden")
        val rememberedSource = stringPreferencesKey("data_source")
        val notificationsEnabled = booleanPreferencesKey("notifications_enabled")
        val lastSummaryDate = stringPreferencesKey("last_summary_date")
        val widgetColours = stringPreferencesKey("widget_colours")
        val font = stringPreferencesKey("font")
        val savingAllowed = booleanPreferencesKey("saving_allowed")
        val appLockEnabled = booleanPreferencesKey("app_lock_enabled")
        val signedInEmail = stringPreferencesKey("signed_in_email")
        val lateNoticeHiddenUntil = stringPreferencesKey("late_notice_hidden_until")
        val lateNoticeHiddenFor = stringPreferencesKey("late_notice_hidden_for")
        val lateSyncAlertedFor = stringPreferencesKey("late_sync_alerted_for")
        val notificationPermissionAsked = booleanPreferencesKey("notification_permission_asked")
        val monthlyRecapEnabled = booleanPreferencesKey("monthly_recap_enabled")
        val lastRecapMonth = stringPreferencesKey("last_recap_month")
        val updateLastCheckedAt = stringPreferencesKey("update_last_checked_at")
        val updateLastAttemptedAt = stringPreferencesKey("update_last_attempted_at")
        val updateRelease = stringPreferencesKey("update_release") // core's AppRelease as JSON
        val updateDismissedBuild = intPreferencesKey("update_dismissed_build")

        // Each list of sent ids is stored as one piece of JSON text: a list of strings, in order.
        val notifiedUnusualActivity = stringPreferencesKey("notified_unusual_activity")
        val notifiedBudgets = stringPreferencesKey("notified_budgets")
        val notifiedForecast = stringPreferencesKey("notified_forecast")

        fun forNotified(kind: NotifiedKind) = when (kind) {
            NotifiedKind.UNUSUAL_ACTIVITY -> notifiedUnusualActivity
            NotifiedKind.BUDGETS -> notifiedBudgets
            NotifiedKind.FORECAST -> notifiedForecast
        }
    }

    /** The choices, and every change to them from then on. */
    val values: Flow<PreferenceValues> = context.preferencesStore.data.map { stored ->
        PreferenceValues(
            themeMode = enumOrDefault(stored[Keys.themeMode], ThemeMode.SYSTEM),
            useWallpaperColors = stored[Keys.useWallpaperColors] ?: false,
            amountsHidden = stored[Keys.amountsHidden] ?: false,
            rememberedSource = enumOrDefault(stored[Keys.rememberedSource], RememberedSource.NONE),
            notificationsEnabled = stored[Keys.notificationsEnabled] ?: false,
            lastSummaryDate = stored[Keys.lastSummaryDate].orEmpty(),
            widgetColours = enumOrDefault(stored[Keys.widgetColours], WidgetColours.PHONE_THEME),
            font = enumOrDefault(stored[Keys.font], AppFont.PHONE),
            savingAllowed = stored[Keys.savingAllowed] ?: false,
            appLockEnabled = stored[Keys.appLockEnabled] ?: false,
            signedInEmail = stored[Keys.signedInEmail].orEmpty(),
            notifiedUnusualActivity = readIdList(stored[Keys.notifiedUnusualActivity]),
            notifiedBudgets = readIdList(stored[Keys.notifiedBudgets]),
            notifiedForecast = readIdList(stored[Keys.notifiedForecast]),
            lateNoticeHiding = readLateNoticeHiding(stored[Keys.lateNoticeHiddenUntil], stored[Keys.lateNoticeHiddenFor]),
            lateSyncAlertedFor = stored[Keys.lateSyncAlertedFor].orEmpty(),
            notificationPermissionAsked = stored[Keys.notificationPermissionAsked] ?: false,
            monthlyRecapEnabled = stored[Keys.monthlyRecapEnabled] ?: true,
            lastRecapMonth = stored[Keys.lastRecapMonth].orEmpty(),
            updateLastCheckedAt = stored[Keys.updateLastCheckedAt].orEmpty(),
            updateLastAttemptedAt = stored[Keys.updateLastAttemptedAt].orEmpty(),
            updateRelease = readRelease(stored[Keys.updateRelease]),
            updateDismissedBuild = stored[Keys.updateDismissedBuild] ?: 0,
        )
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.preferencesStore.edit { stored -> stored[Keys.themeMode] = themeMode.name }
    }

    suspend fun setUseWallpaperColors(useWallpaperColors: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.useWallpaperColors] = useWallpaperColors }
    }

    suspend fun setAmountsHidden(amountsHidden: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.amountsHidden] = amountsHidden }
    }

    suspend fun setRememberedSource(source: RememberedSource) {
        context.preferencesStore.edit { stored -> stored[Keys.rememberedSource] = source.name }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.notificationsEnabled] = enabled }
    }

    suspend fun setWidgetColours(widgetColours: WidgetColours) {
        context.preferencesStore.edit { stored -> stored[Keys.widgetColours] = widgetColours.name }
    }

    suspend fun setSavingAllowed(allowed: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.savingAllowed] = allowed }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.appLockEnabled] = enabled }
    }

    /** Remembers which Google account is signed in; an empty answer forgets it (signing out). */
    suspend fun setSignedInEmail(email: String) {
        context.preferencesStore.edit { stored -> stored[Keys.signedInEmail] = email }
    }

    suspend fun setFont(font: AppFont) {
        context.preferencesStore.edit { stored -> stored[Keys.font] = font.name }
    }

    /** Remembers "Nothing new, hide for a day" (the website keeps the same two things in localStorage). */
    suspend fun setLateNoticeHiding(hiding: LateNoticeHiding) {
        context.preferencesStore.edit { stored ->
            stored[Keys.lateNoticeHiddenUntil] = hiding.until
            stored[Keys.lateNoticeHiddenFor] = hiding.updated
        }
    }

    /** Remembers that the "nightly sync didn't run" heads-up was posted for the data last written at [updated]. */
    suspend fun setLateSyncAlertedFor(updated: String) {
        context.preferencesStore.edit { stored -> stored[Keys.lateSyncAlertedFor] = updated }
    }

    /** Remembers that Android's notification question was asked, so it is never asked again. */
    suspend fun setNotificationPermissionAsked(asked: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.notificationPermissionAsked] = asked }
    }

    /** Remembers that the app asked GitHub at [attemptedAt], whether or not it got an answer. */
    suspend fun setUpdateAttempt(attemptedAt: Instant) {
        context.preferencesStore.edit { stored -> stored[Keys.updateLastAttemptedAt] = attemptedAt.toString() }
    }

    /** Remembers that GitHub answered at [checkedAt], and the build it offered (null forgets the last one). */
    suspend fun setUpdateCheck(checkedAt: Instant, release: AppRelease?) {
        context.preferencesStore.edit { stored ->
            stored[Keys.updateLastCheckedAt] = checkedAt.toString()
            if (release == null) {
                stored.remove(Keys.updateRelease)
            } else {
                stored[Keys.updateRelease] = Json.encodeToString(AppRelease.serializer(), release)
            }
        }
    }

    /** "Not now" on the new-build notice, for [buildNumber]; 0 forgets it (Check for updates in Accounts). */
    suspend fun setUpdateDismissedBuild(buildNumber: Int) {
        context.preferencesStore.edit { stored -> stored[Keys.updateDismissedBuild] = buildNumber }
    }

    suspend fun setLastSummaryDate(date: String) {
        context.preferencesStore.edit { stored -> stored[Keys.lastSummaryDate] = date }
    }

    suspend fun setMonthlyRecapEnabled(enabled: Boolean) {
        context.preferencesStore.edit { stored -> stored[Keys.monthlyRecapEnabled] = enabled }
    }

    /** Remembers that the recap for [month] ("2026-10") was sent or skipped, so it never comes twice. */
    suspend fun setLastRecapMonth(month: String) {
        context.preferencesStore.edit { stored -> stored[Keys.lastRecapMonth] = month }
    }

    /**
     * Remembers that these notifications were sent, after the ones remembered already. Only the newest
     * 500 ids are kept.
     */
    suspend fun addNotifiedIds(kind: NotifiedKind, ids: List<String>) {
        if (ids.isEmpty()) return
        context.preferencesStore.edit { stored ->
            val key = Keys.forNotified(kind)
            val remembered = readIdList(stored[key]) + ids
            stored[key] = Json.encodeToString(idListSerializer, remembered.takeLast(MOST_IDS_REMEMBERED))
        }
    }
}

/** The hiding that was remembered, or null when "Nothing new, hide for a day" was never pressed. */
private fun readLateNoticeHiding(until: String?, updated: String?): LateNoticeHiding? {
    if (until.isNullOrEmpty() || updated.isNullOrEmpty()) return null
    return LateNoticeHiding(until = until, updated = updated)
}

/** The build last offered, or null when there's none stored (or this version can't read what is). */
private fun readRelease(stored: String?): AppRelease? {
    if (stored.isNullOrEmpty()) return null
    return try {
        Json.decodeFromString(AppRelease.serializer(), stored)
    } catch (_: Exception) {
        null
    }
}

private val idListSerializer = ListSerializer(String.serializer())

/** A stored list of ids, or an empty list when there's nothing (or something unreadable) stored. */
private fun readIdList(stored: String?): List<String> {
    if (stored.isNullOrEmpty()) return emptyList()
    return try {
        Json.decodeFromString(idListSerializer, stored)
    } catch (_: Exception) {
        emptyList()
    }
}

/** Reads a saved enum name back, falling back to [default] for a name this version doesn't know. */
private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
    return enumValues<T>().firstOrNull { value -> value.name == name } ?: default
}
