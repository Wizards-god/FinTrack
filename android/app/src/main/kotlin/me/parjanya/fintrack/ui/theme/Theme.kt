// The app's theme: picks the colors (light or dark, FinTrack gold or the wallpaper's color), and
// hands them and the text styles to every screen as `FinTrackTheme.colors` and `FinTrackTheme.type`.

package me.parjanya.fintrack.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import me.parjanya.fintrack.data.AppFont

/** Which theme you picked in Accounts. */
enum class ThemeMode {
    /** Follow the phone: dark when the phone is in dark mode. */
    SYSTEM,
    LIGHT,
    DARK,
}

object FinTrackTheme {
    val colors: FinTrackColors
        @Composable @ReadOnlyComposable
        get() = LocalFinTrackColors.current

    val type: FinTrackTypography
        @Composable @ReadOnlyComposable
        get() = LocalFinTrackTypography.current
}

/** How strong the accent's wash is behind selected things. */
private const val ACCENT_TINT_ALPHA_DARK = 0.16f
private const val ACCENT_TINT_ALPHA_LIGHT = 0.11f

/**
 * @param themeMode the theme picked in Accounts
 * @param useWallpaperColors swap FinTrack's gold for the accent One UI derives from the wallpaper
 *   (Settings > Wallpaper and style > Color palette). Needs Android 12 or newer.
 * @param font the typeface picked in Accounts (see Fonts.kt)
 */
@Composable
fun FinTrackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useWallpaperColors: Boolean = false,
    font: AppFont = AppFont.PHONE,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colors = remember(isDark, useWallpaperColors, context) {
        val baseColors = if (isDark) DarkColors else LightColors
        val canUseWallpaperColors = useWallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (!canUseWallpaperColors) {
            baseColors
        } else {
            val wallpaperScheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            baseColors.copy(
                accent = wallpaperScheme.primary,
                onAccent = wallpaperScheme.onPrimary,
                accentTint = wallpaperScheme.primary.copy(alpha = if (isDark) ACCENT_TINT_ALPHA_DARK else ACCENT_TINT_ALPHA_LIGHT),
            )
        }
    }

    val typography = remember(font) { typographyFor(fontFamilyFor(font)) }

    CompositionLocalProvider(
        LocalFinTrackColors provides colors,
        LocalFinTrackTypography provides typography,
    ) {
        // The few ready-made Material pieces the app uses (sheets, switches, text fields, ripples)
        // take their colors from a Material color scheme, so give them one that matches.
        MaterialTheme(colorScheme = materialColorScheme(colors), content = content)
    }
}

/** FinTrack's colors expressed as a Material color scheme, for the ready-made Material components. */
private fun materialColorScheme(colors: FinTrackColors): ColorScheme {
    val scheme = if (colors.isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentTint,
        onPrimaryContainer = colors.text,
        secondary = colors.accent,
        onSecondary = colors.onAccent,
        secondaryContainer = colors.accentTint,
        onSecondaryContainer = colors.text,
        tertiary = colors.accent,
        background = colors.background,
        onBackground = colors.text,
        surface = colors.surface,
        onSurface = colors.text,
        surfaceVariant = colors.surfaceRaised,
        onSurfaceVariant = colors.muted,
        surfaceContainerLowest = colors.background,
        surfaceContainerLow = colors.surface,
        surfaceContainer = colors.surface,
        surfaceContainerHigh = colors.surfaceRaised,
        surfaceContainerHighest = colors.surfaceRaised,
        surfaceTint = Color.Transparent,
        outline = colors.axisLine,
        outlineVariant = colors.border,
        error = colors.negative,
        scrim = colors.scrim,
    )
}
