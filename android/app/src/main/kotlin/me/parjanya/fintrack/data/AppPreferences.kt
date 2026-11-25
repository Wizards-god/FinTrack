// The handful of choices that stay on this phone: the theme, Hide amounts, and where the data came
// from last time. They are kept in a small preferences file (Jetpack DataStore), never in Drive.

package me.parjanya.fintrack.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.parjanya.fintrack.ui.theme.ThemeMode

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
)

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

    suspend fun setLastSummaryDate(date: String) {
        context.preferencesStore.edit { stored -> stored[Keys.lastSummaryDate] = date }
    }
}

/** Reads a saved enum name back, falling back to [default] for a name this version doesn't know. */
private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
    return enumValues<T>().firstOrNull { value -> value.name == name } ?: default
}
