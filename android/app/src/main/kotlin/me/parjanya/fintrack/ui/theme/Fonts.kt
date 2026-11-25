// The typefaces the app can be set in (Accounts → Appearance → Font).
//
// "Same as phone" uses the phone's own font: One UI Sans on a Galaxy, or whatever is picked in
// Settings > Display > Font size and style. The others are Google Fonts, fetched by Google Play
// services on the phone the first time they're needed and kept there, so nothing is bundled in the app.
// Until a font has arrived (or with no connection the very first time), text shows in the phone's font.
//
// Play services is checked against Google's own certificates (res/values/font_certs.xml) before any
// font it hands over is used.

package me.parjanya.fintrack.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import me.parjanya.fintrack.R
import me.parjanya.fintrack.data.AppFont

/** Who serves Google Fonts on an Android phone: Google Play services. */
private val googleFontsProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

/** The weights the app's text styles use (see Type.kt). */
private val WEIGHTS_USED = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

/** A Google Font in every weight the app uses. */
private fun googleFontFamily(name: String): FontFamily {
    val font = GoogleFont(name)
    return FontFamily(WEIGHTS_USED.map { weight -> Font(googleFont = font, fontProvider = googleFontsProvider, weight = weight) })
}

/** How each choice is named in Accounts, with a word on what it's like. */
data class FontChoice(
    val font: AppFont,
    val name: String,
    val description: String,
)

val FONT_CHOICES: List<FontChoice> = listOf(
    FontChoice(AppFont.PHONE, "Same as phone", "One UI Sans, or your phone's font"),
    FontChoice(AppFont.POPPINS, "Poppins", "Round and friendly, like the website"),
    FontChoice(AppFont.INTER, "Inter", "Clear and compact"),
    FontChoice(AppFont.DM_SANS, "DM Sans", "Low-contrast and modern"),
    FontChoice(AppFont.NUNITO, "Nunito", "Soft, rounded ends"),
)

// Built once and reused: a font family object identifies the font to Compose's cache.
private val poppins by lazy { googleFontFamily("Poppins") }
private val inter by lazy { googleFontFamily("Inter") }
private val dmSans by lazy { googleFontFamily("DM Sans") }
private val nunito by lazy { googleFontFamily("Nunito") }

/**
 * The verses' Devanagari, as on the website: Tiro Devanagari Sanskrit, with the phone's own Devanagari
 * font until it has arrived (One UI has one built in).
 */
val sanskritFontFamily: FontFamily by lazy {
    FontFamily(Font(googleFont = GoogleFont("Tiro Devanagari Sanskrit"), fontProvider = googleFontsProvider, weight = FontWeight.Normal))
}

/** The font family for a choice. */
fun fontFamilyFor(font: AppFont): FontFamily = when (font) {
    AppFont.PHONE -> FontFamily.Default
    AppFont.POPPINS -> poppins
    AppFont.INTER -> inter
    AppFont.DM_SANS -> dmSans
    AppFont.NUNITO -> nunito
}
