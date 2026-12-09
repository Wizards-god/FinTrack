// What every FinTrack widget shares: its glass, its colours, its type, and the data it's drawn from.
//
// The widgets sit on glass, like One UI's own: a see-through tint, a faint light across the top and a
// hairline highlight around the edge, with the launcher's own corner radius (res/drawable/widget_glass_*.xml).
// Android doesn't let an app blur what's behind its widget (One UI blurs only its own), so the tint is a
// little denser than Samsung's frosted glass to keep figures readable on any wallpaper.
//
// The tint comes in two kinds, picked in Accounts (Widget colours):
//   Phone theme  the phone's own palette: on a Galaxy, One UI's colour palette, made from the wallpaper
//                or the colour theme you chose. The glass takes its neutral, the bars its accent.
//   FinTrack     warm paper by day and charcoal by night, with FinTrack's gold for the bars.
// Text is near-white on dark glass and near-black on light glass, following the phone's dark mode. Money
// in stays green and "over" stays red, because those colours mean something. Every colour is a resource
// (res/color*), so Android itself picks the right one for light, dark and the current palette.
//
// Every widget's label line ends with a small "as of Tue" (when the nightly sync last wrote the data). It
// turns amber when the data is 27 hours old or more and the late-sync notice isn't hidden, so a missed
// night shows on the home screen too. Not in the demo, whose data is always old.

package me.parjanya.fintrack.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.updateAll
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.ImageProvider
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import me.parjanya.fintrack.R
import androidx.glance.unit.ColorProvider as colorFromResource
import kotlinx.coroutines.flow.first
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.MainActivity
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.finance.referenceDate
import me.parjanya.fintrack.core.format.DataFreshness
import me.parjanya.fintrack.core.format.dataFreshness
import me.parjanya.fintrack.data.LoadedData
import me.parjanya.fintrack.data.RememberedSource
import me.parjanya.fintrack.data.WidgetColours
import me.parjanya.fintrack.tile.refreshSpendableTile
import java.time.Instant
import java.time.LocalDate

/** Shorter than this, a widget is one row of the home screen, and centres its content. */
private val ONE_ROW_HEIGHT = 100.dp

/** What stands in for an amount while Hide amounts is on. */
const val HIDDEN_AMOUNT = "•••••"

/** The glass and colours a widget is painted with, each named for its job. */
data class WidgetPalette(
    /** The glass behind everything (a drawable: tint, sheen and edge). */
    val glass: Int,
    /** Figures and names. */
    val text: ColorProvider,
    /** Labels and second lines. */
    val muted: ColorProvider,
    /** Filled bars. */
    val accent: ColorProvider,
    /** The empty part of a bar. */
    val track: ColorProvider,
    val positive: ColorProvider,
    val negative: ColorProvider,
    val warning: ColorProvider,
)

// The colours that keep their meaning in both palettes, brightened a touch for dark glass.
private val POSITIVE = ColorProvider(day = Color(0xFF1F7A3A), night = Color(0xFF86D39F))
private val NEGATIVE = ColorProvider(day = Color(0xFFC0392B), night = Color(0xFFFF8A80))
private val WARNING = ColorProvider(day = Color(0xFFB77800), night = Color(0xFFFFC145))

/** The palette for the chosen kind of tint. */
fun widgetPalette(colours: WidgetColours): WidgetPalette {
    val usePhoneTheme = colours == WidgetColours.PHONE_THEME
    return WidgetPalette(
        glass = if (usePhoneTheme) R.drawable.widget_glass_phone else R.drawable.widget_glass_fintrack,
        text = colorFromResource(R.color.widget_text),
        muted = colorFromResource(R.color.widget_text_muted),
        accent = colorFromResource(if (usePhoneTheme) R.color.widget_accent_phone else R.color.widget_accent_fintrack),
        track = colorFromResource(R.color.widget_track),
        positive = POSITIVE,
        negative = NEGATIVE,
        warning = WARNING,
    )
}

/* -------------------------------------------------------------------------- */
/* Type: the few sizes every widget uses, matched to One UI's own widgets      */
/* -------------------------------------------------------------------------- */

/**
 * The big figure: large and medium weight, not bold, like "47 m" on One UI's Screen time widget.
 * A widget only one cell tall uses the compact size, so the figure and its label still fit.
 */
fun bigFigureStyle(color: ColorProvider, compact: Boolean = false): TextStyle {
    return TextStyle(color = color, fontSize = if (compact) 26.sp else 32.sp, fontWeight = FontWeight.Medium)
}

/** A row's name or amount: "Dining Out", "$14.99". */
fun rowStyle(color: ColorProvider, emphasised: Boolean = false): TextStyle {
    return TextStyle(color = color, fontSize = 15.sp, fontWeight = if (emphasised) FontWeight.Medium else FontWeight.Normal)
}

/** Second lines and small notes. */
fun noteStyle(color: ColorProvider): TextStyle = TextStyle(color = color, fontSize = 13.sp)

/**
 * The data a widget draws from, and the choices it needs to respect.
 * Null `data` means nothing is connected yet.
 */
class WidgetInput(
    val data: LoadedData?,
    /** The day the numbers are worked out for (in the demo, the day its history ends). */
    val today: LocalDate,
    val amountsHidden: Boolean,
    val colours: WidgetColours,
    /** The "as of Tue" line for the label, or null (nothing connected, or the demo). */
    val freshness: DataFreshness? = null,
) {
    /** An amount as text, or the stand-in while Hide amounts is on. */
    fun amount(text: String): String = if (amountsHidden) HIDDEN_AMOUNT else text
}

/** The data on screen in the app, or (if the app isn't running) the copy saved on the phone. */
suspend fun loadWidgetInput(context: Context): WidgetInput {
    val app = context.applicationContext as FinTrackApplication
    val preferences = app.preferences.values.first()

    val data: LoadedData? = app.repository.current.value
        ?: when (preferences.rememberedSource) {
            RememberedSource.DRIVE -> app.repository.loadSavedCopy()
            RememberedSource.DEMO -> runCatching { app.repository.loadDemo() }.getOrNull()
            RememberedSource.NONE -> null
        }

    val today = if (data != null) referenceDate(data.database, LocalDate.now()) else LocalDate.now()
    val freshness = data?.database?.takeIf { database -> database.source == DataSource.DRIVE }?.let { database ->
        dataFreshness(database.lastSyncAt, Instant.now(), preferences.lateNoticeHiding)
    }
    return WidgetInput(data, today, preferences.amountsHidden, preferences.widgetColours, freshness)
}

/**
 * The glass card every widget is drawn on: rounded like the launcher's own widgets, padded, and opening
 * the app on [page] when tapped.
 */
@Composable
fun WidgetCard(palette: WidgetPalette, page: String, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val open = Intent(Intent.ACTION_VIEW, Uri.parse("fintrack://open/$page"), context, MainActivity::class.java)

    // One UI's taller widgets start their content at the top, under the label; a one-row widget centres it.
    val isOneRow = LocalSize.current.height < ONE_ROW_HEIGHT

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(palette.glass))
            .cornerRadius(R.dimen.widget_corner)
            .padding(horizontal = 20.dp, vertical = if (isOneRow) 12.dp else 18.dp)
            .clickable(actionStartActivity(open)),
        contentAlignment = if (isOneRow) Alignment.CenterStart else Alignment.TopStart,
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = if (isOneRow) Alignment.CenterVertically else Alignment.Top,
            content = content,
        )
    }
}

/** What a widget says before any data is connected. */
@Composable
fun NotConnectedYet(palette: WidgetPalette) {
    Text(text = "FinTrack", style = TextStyle(color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium))
    Text(text = "Open the app to connect your data", style = TextStyle(color = palette.muted, fontSize = 13.sp))
}

/**
 * The small label at the top of a widget: "Spendable", "Budgets"… Quiet, the way One UI labels its widgets.
 * When [freshness] is given, "as of Tue" sits at the right end of the same line, grey, or amber when the
 * data is late. With [freshnessBesideLabel] it follows the label instead ("Spendable · as of 1:20 am"),
 * for a label that shares its row with another column, where the right end would run into it.
 */
@Composable
fun WidgetLabel(
    text: String,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
    compact: Boolean = false,
    freshness: DataFreshness? = null,
    freshnessBesideLabel: Boolean = false,
) {
    val label = TextStyle(color = palette.muted, fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.Medium)
    if (freshness == null) {
        Text(text = text, modifier = modifier, style = label, maxLines = 1)
        return
    }

    val freshnessStyle = TextStyle(color = if (freshness.isLate) palette.warning else palette.muted, fontSize = 12.sp)
    if (freshnessBesideLabel) {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            Text(text = text, style = label, maxLines = 1)
            Text(text = " · ${freshness.text}", style = freshnessStyle, maxLines = 1)
        }
        return
    }

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text = text, style = label, maxLines = 1)
        Spacer(GlanceModifier.defaultWeight())
        Text(text = freshness.text, style = freshnessStyle, maxLines = 1)
    }
}

/**
 * One UI's note on how much of its grid cell a widget really fills (0.8333 on the S26 Ultra's home
 * screen). It isn't part of Android; other launchers don't send it, and then the whole cell counts.
 */
private const val ONE_UI_RESIZE_RATIO = "hsResizeRatio"

/**
 * How tall a widget really is with the phone upright, in dp, or null if the launcher doesn't say.
 *
 * Measured on the S26 Ultra, two things make the size Glance reports misleading on One UI: it's the
 * smallest size (the landscape one), and the launcher then draws the widget at only part of its cell
 * (hsResizeRatio). A list that fills the widget (Budgets, Coming up) works out how many rows fit from
 * this instead, so it neither leaves room empty nor cuts its last row in half.
 */
suspend fun portraitHeightDp(context: Context, id: GlanceId): Int? {
    return try {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val cellHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { height -> height > 0 } ?: return null
        val shareOfCell = options.getFloat(ONE_UI_RESIZE_RATIO, 1f).takeIf { ratio -> ratio in 0.5f..1f } ?: 1f
        (cellHeight * shareOfCell).toInt()
    } catch (_: Exception) {
        null
    }
}

/**
 * Redraws every FinTrack widget: after a sync, or when Hide amounts or the widget colours change. The Spendable
 * tile in the pull-down shade is asked to work itself out again too.
 */
suspend fun refreshAllWidgets(context: Context) {
    SpendableWidget().updateAllSafely(context)
    SpentWidget().updateAllSafely(context)
    BudgetsWidget().updateAllSafely(context)
    ComingUpWidget().updateAllSafely(context)
    refreshSpendableTile(context)
}

/** Updates every copy of one kind of widget. A widget that can't redraw right now just waits for the next sync. */
private suspend fun GlanceAppWidget.updateAllSafely(context: Context) {
    try {
        updateAll(context)
    } catch (_: Exception) {
        // Nothing to do; it keeps showing what it showed.
    }
}

/** Wide enough for "+ $389.00 one-time" and "+ $1,200.00 housing" to sit side by side on one line. */
private val WIDE_ENOUGH_FOR_BOTH_ON_ONE_LINE = 240.dp

/**
 * The quiet lines that say what is set apart from the number above them: "+ $389.00 one-time" and
 * "+ $1,200.00 housing" (each already written, with its amount marked for Hide amounts, or null when there is none).
 * Housing goes beside the one-time line when the widget is wide enough, otherwise on a line of its own, and only as
 * many lines as [maxLines] allows, so a short widget keeps to what it showed before. [suffix] ends the last line.
 */
fun setApartWidgetLines(oneTime: String?, housing: String?, width: androidx.compose.ui.unit.Dp, maxLines: Int, suffix: String = ""): List<String> {
    val lines = when {
        oneTime != null && housing != null && width >= WIDE_ENOUGH_FOR_BOTH_ON_ONE_LINE -> listOf("$oneTime  $housing$suffix")
        oneTime != null && housing != null -> listOf(oneTime, "$housing$suffix")
        oneTime != null -> listOf("$oneTime$suffix")
        housing != null -> listOf("$housing$suffix")
        else -> emptyList()
    }
    return lines.take(maxOf(maxLines, 0))
}
