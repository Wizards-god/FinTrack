// The app's icons: the same simple line drawings as the website (public/js/icons.js), on a 24×24
// grid. They are built once, the first time each is used, and take the color they are tinted with.

package me.parjanya.fintrack.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line thickness every icon is drawn with, in the 24-unit grid. */
private const val STROKE_WIDTH = 1.75f

/** Builds one icon from SVG path data. Each string is drawn as its own stroked line. */
private fun lineIcon(name: String, vararg paths: String): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    for (path in paths) {
        builder.addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black), // replaced by the tint when the icon is drawn
            strokeLineWidth = STROKE_WIDTH,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

/** A circle as path data (the website's SVG uses <circle>, which a path can't hold directly). */
private fun circle(centerX: Float, centerY: Float, radius: Float): String {
    val diameter = radius * 2
    return "M${centerX - radius} ${centerY}a$radius $radius 0 1 0 $diameter 0a$radius $radius 0 1 0 ${-diameter} 0z"
}

/** A rounded rectangle as path data (the website's SVG uses <rect rx>). */
private fun roundedRect(x: Float, y: Float, width: Float, height: Float, radius: Float): String {
    val innerWidth = width - radius * 2
    val innerHeight = height - radius * 2
    return "M${x + radius} ${y}h${innerWidth}a$radius $radius 0 0 1 $radius ${radius}v${innerHeight}" +
        "a$radius $radius 0 0 1 ${-radius} ${radius}h${-innerWidth}a$radius $radius 0 0 1 ${-radius} ${-radius}" +
        "v${-innerHeight}a$radius $radius 0 0 1 $radius ${-radius}z"
}

object FinTrackIcons {
    /* ---------------------------------------------------------------------- */
    /* Navigation                                                             */
    /* ---------------------------------------------------------------------- */

    val Overview: ImageVector by lazy {
        lineIcon(
            "Overview",
            roundedRect(3f, 3f, 7f, 9f, 1.5f),
            roundedRect(14f, 3f, 7f, 5f, 1.5f),
            roundedRect(14f, 12f, 7f, 9f, 1.5f),
            roundedRect(3f, 16f, 7f, 5f, 1.5f),
        )
    }

    val Spendable: ImageVector by lazy {
        lineIcon(
            "Spendable",
            circle(12f, 12f, 9f),
            "M15 9.2c-.6-.9-1.7-1.4-3-1.4-1.7 0-3 .8-3 2.1s1.3 1.8 3 2.1 3 .8 3 2.1-1.3 2.1-3 2.1c-1.4 0-2.5-.6-3-1.5M12 6.2v11.6",
        )
    }

    val Activity: ImageVector by lazy {
        lineIcon("Activity", "M8 6h13M8 12h13M8 18h13", circle(3.5f, 6f, 1f), circle(3.5f, 12f, 1f), circle(3.5f, 18f, 1f))
    }

    /** A light bulb: the round glass, its collar, and two lines for the base. */
    val Insights: ImageVector by lazy {
        lineIcon("Insights", "M8.5 14.2a6 6 0 1 1 7 0c-.6.5-1 1.2-1 2v.3h-5v-.3c0-.8-.4-1.5-1-2z", "M9.5 19.5h5M10.5 22h3")
    }

    val Flow: ImageVector by lazy {
        lineIcon("Flow", "M3 6h4c6 0 6 12 12 12h2", "M3 18h4c2.5 0 3.7-2 4.6-4", "M14.4 10C15.3 8 16.5 6 19 6h2")
    }

    val Accounts: ImageVector by lazy {
        lineIcon("Accounts", roundedRect(2.5f, 5f, 19f, 14f, 2f), "M2.5 10h19", "M6.5 15h4")
    }

    /** A flag: things to review. */
    val Review: ImageVector by lazy { lineIcon("Review", "M5 21V4", "M5 4h11l-2 4 2 4H5") }

    /** A speech bubble with a question mark: asking about your money. */
    val Ask: ImageVector by lazy {
        lineIcon(
            "Ask",
            "M21 12a8.5 8.5 0 0 1-12.6 7.4L3 21l1.6-5.4A8.5 8.5 0 1 1 21 12z",
            "M9.8 9.6a2.3 2.3 0 1 1 3.4 2c-.8.5-1.2 1-1.2 1.8",
            "M12 16.2v.1",
        )
    }

    /* ---------------------------------------------------------------------- */
    /* Actions                                                                */
    /* ---------------------------------------------------------------------- */

    /** A pencil. */
    val Edit: ImageVector by lazy { lineIcon("Edit", "M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z", "M13.5 6.5l4 4") }

    /** A camera: Snap a receipt. */
    val Camera: ImageVector by lazy {
        lineIcon("Camera", "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3z", circle(12f, 13f, 3.5f))
    }

    /** A curved arrow back. */
    val Undo: ImageVector by lazy { lineIcon("Undo", "M9 14L4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 0 11H11") }

    /** A target: budgets. */
    val Target: ImageVector by lazy { lineIcon("Target", circle(12f, 12f, 9f), circle(12f, 12f, 5f), circle(12f, 12f, 1f)) }

    /** A line heading on past today: the balance forecast. */
    val Forecast: ImageVector by lazy { lineIcon("Forecast", "M3 17l5-5 4 3 4-6", "M16 9l5-3", "M3 21h18") }

    /** A flame: a no-spend streak. */
    val Flame: ImageVector by lazy {
        lineIcon("Flame", "M12 3c.5 3.2 5.5 5.6 5.5 11a5.5 5.5 0 0 1-11 0c0-2.2 1-3.8 2.2-5 .2 1.6 1 2.6 2 3-.2-2.7.4-6 1.3-9z")
    }

    /** Two arrows chasing each other: something that keeps renewing. */
    val Renew: ImageVector by lazy {
        lineIcon("Renew", "M20 11a8 8 0 0 0-14-4.5L4 8.5", "M4 4v4.5h4.5", "M4 13a8 8 0 0 0 14 4.5l2-2", "M20 20v-4.5h-4.5")
    }

    /** A play triangle: listen to the verse chanted. */
    val Play: ImageVector by lazy { lineIcon("Play", "M8 5.5v13l10.5-6.5z") }

    /** A stop square: stop the chanting. */
    val Stop: ImageVector by lazy { lineIcon("Stop", roundedRect(6.5f, 6.5f, 11f, 11f, 1.5f)) }

    /** A calendar with a star: the year in review. */
    val Year: ImageVector by lazy {
        lineIcon(
            "Year",
            roundedRect(3f, 4.5f, 18f, 16.5f, 2f),
            "M3 9.5h18M8 2.5v4M16 2.5v4",
            "M12 12.2l1.1 2.2 2.4.3-1.8 1.6.5 2.4-2.2-1.2-2.2 1.2.5-2.4-1.8-1.6 2.4-.3z",
        )
    }

    val Sync: ImageVector by lazy {
        lineIcon("Sync", "M20 12a8 8 0 0 1-14.3 4.9", "M4 12A8 8 0 0 1 18.3 7.1", "M18.5 3v4.2h-4.2", "M5.5 21v-4.2h4.2")
    }

    val Sun: ImageVector by lazy {
        lineIcon("Sun", circle(12f, 12f, 4f), "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4")
    }

    val Moon: ImageVector by lazy { lineIcon("Moon", "M20.5 14.5A8.5 8.5 0 0 1 9.5 3.5a8.5 8.5 0 1 0 11 11z") }

    val Close: ImageVector by lazy { lineIcon("Close", "M6 6l12 12M18 6L6 18") }

    val Logout: ImageVector by lazy {
        lineIcon("Logout", "M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3", "M10 17l-5-5 5-5M5 12h11")
    }

    val ExternalLink: ImageVector by lazy {
        lineIcon("ExternalLink", "M14 4h6v6M20 4l-9 9", "M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5")
    }

    val Download: ImageVector by lazy {
        lineIcon("Download", "M12 4v11M7 10l5 5 5-5", "M4 17v2a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-2")
    }

    /** Hide amounts: an open eye while amounts show… */
    val Eye: ImageVector by lazy { lineIcon("Eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", circle(12f, 12f, 3f)) }

    /** …and the same eye struck through while they're hidden. */
    val EyeOff: ImageVector by lazy {
        lineIcon(
            "EyeOff",
            "M6.6 6.6C3.7 8.4 2 12 2 12s3.6 7 10 7c2 0 3.8-.7 5.3-1.6",
            "M9.9 5.2A9.6 9.6 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-2.4 3.4",
            "M14.1 14.1a3 3 0 0 1-4.2-4.2",
            "M3 3l18 18",
        )
    }

    val Bell: ImageVector by lazy { lineIcon("Bell", "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z", "M10.3 20.5a2 2 0 0 0 3.4 0") }

    /** A padlock: the fingerprint lock. */
    val Lock: ImageVector by lazy { lineIcon("Lock", roundedRect(5f, 10.5f, 14f, 10f, 2f), "M8 10.5V8a4 4 0 0 1 8 0v2.5", "M12 14.5v2") }

    /** A paint palette: theme and colors. */
    val Palette: ImageVector by lazy {
        lineIcon(
            "Palette",
            "M12 3a9 9 0 1 0 0 18c1.2 0 2-.9 2-2 0-.5-.2-1-.5-1.4-.3-.4-.5-.8-.5-1.3a2 2 0 0 1 2-2h2.3A3.7 3.7 0 0 0 21 10.6C21 6.4 17 3 12 3z",
            circle(7.5f, 11.5f, 0.6f),
            circle(10.5f, 7.5f, 0.6f),
            circle(15f, 7.5f, 0.6f),
        )
    }

    /* ---------------------------------------------------------------------- */
    /* Arrows                                                                 */
    /* ---------------------------------------------------------------------- */

    /** The back arrow in a top bar. */
    val Back: ImageVector by lazy { lineIcon("Back", "M15 5l-7 7 7 7") }
    val Previous: ImageVector by lazy { lineIcon("Previous", "M15 6l-6 6 6 6") }
    val Next: ImageVector by lazy { lineIcon("Next", "M9 6l6 6-6 6") }
    val ChevronDown: ImageVector by lazy { lineIcon("ChevronDown", "M6 9l6 6 6-6") }
    val Check: ImageVector by lazy { lineIcon("Check", "M5 12.5l4.5 4.5L19 7.5") }
    val ArrowRight: ImageVector by lazy { lineIcon("ArrowRight", "M5 12h14M13 6l6 6-6 6") }
    val ArrowUp: ImageVector by lazy { lineIcon("ArrowUp", "M12 19V5M6 11l6-6 6 6") }
    val ArrowDown: ImageVector by lazy { lineIcon("ArrowDown", "M12 5v14M6 13l6 6 6-6") }

    /* ---------------------------------------------------------------------- */
    /* Things                                                                 */
    /* ---------------------------------------------------------------------- */

    val Calendar: ImageVector by lazy { lineIcon("Calendar", roundedRect(3.5f, 5f, 17f, 15.5f, 2f), "M3.5 10h17M8 3v4M16 3v4") }
    val Search: ImageVector by lazy { lineIcon("Search", circle(11f, 11f, 7f), "M20 20l-3.5-3.5") }
    val Receipt: ImageVector by lazy { lineIcon("Receipt", "M6 3h12v18l-3-2-3 2-3-2-3 2z", "M9 8h6M9 12h6") }

    val GoogleDrive: ImageVector by lazy {
        lineIcon("GoogleDrive", "M8.5 3h7l6 10.5-3.5 6h-12L2.5 13.5z", "M8.5 3l6 10.5h7M15.5 3l-9.5 16.5M2.5 13.5h12")
    }

    /** The FinTrack mark: a rising line ending in a dot. Drawn on the same 24 grid as the other icons. */
    val BrandMark: ImageVector by lazy { lineIcon("BrandMark", "M3.5 17l5-5 3.6 3.2L19.5 7.5", circle(19.5f, 7.5f, 1.4f)) }
}
