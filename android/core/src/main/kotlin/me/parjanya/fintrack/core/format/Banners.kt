// The notices at the top of every page: which ones apply, and the words in them. This is the
// website's bannersHtml (ui/shell.js) and escapeHtmlMarkingAmounts (core/dom.js) without the drawing,
// so it can be checked against the website's answers (BannersAnswersTest). The app draws them.

package me.parjanya.fintrack.core.format

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import java.time.Duration
import java.time.Instant

/** The nightly sync counts as late when it last ran more than this many hours ago (the website's number). */
private const val HOURS_BEFORE_SYNC_COUNTS_AS_LATE = 36

private const val SECONDS_IN_AN_HOUR = 3600L

/** One piece of a banner's sentence: plain words, bold words, or an amount that blurs under Hide amounts. */
data class BannerPart(val text: String, val isAmount: Boolean = false, val isBold: Boolean = false)

/** One notice: its sentence, and whether it has a Refresh button. */
data class BannerContent(val parts: List<BannerPart>, val hasRefresh: Boolean = false)

/**
 * Which notices apply right now, in the website's order: offline, the sync's alerts, a late sync,
 * the saved copy. None for the demo (the website's demo notice is about leaving the demo; the app
 * has its own way of showing that, and being offline or late means nothing for made-up data).
 *
 * @param isOnline the phone has a network connection
 * @param hasSyncedThisSession a sync with Drive has worked since the app opened; until then what's
 *   on screen is the copy saved on the phone
 */
fun bannerContents(database: Database, now: Instant, isOnline: Boolean, hasSyncedThisSession: Boolean): List<BannerContent> {
    if (database.source != DataSource.DRIVE) return emptyList()
    val banners = mutableListOf<BannerContent>()

    if (!isOnline) {
        banners.add(BannerContent(listOf(BannerPart("You're offline.", isBold = true), BannerPart(" Showing the copy saved ${formatTimeAgo(database.fetchedAt, now)}."))))
    }

    // Problems the nightly sync found, in its own words. Amounts in them blur under Hide amounts.
    for (alert in database.alerts) {
        banners.add(BannerContent(listOf(BannerPart("Heads up.", isBold = true), BannerPart(" ")) + splitAmounts(alert)))
    }

    val lastSync = parseTimestamp(database.lastSyncAt)
    if (lastSync != null && Duration.between(lastSync, now).seconds > HOURS_BEFORE_SYNC_COUNTS_AS_LATE * SECONDS_IN_AN_HOUR) {
        banners.add(
            BannerContent(
                listOf(
                    BannerPart("The nightly sync last ran "),
                    BannerPart(formatTimeAgo(database.lastSyncAt, now), isBold = true),
                    BannerPart(". Newer bank activity may be missing."),
                ),
            ),
        )
    }

    // Offline, the banner above already says this is a saved copy, and Refresh couldn't work anyway.
    if (!hasSyncedThisSession && isOnline) {
        banners.add(BannerContent(listOf(BannerPart("Showing your saved copy from ${formatTimeAgo(database.fetchedAt, now)}.")), hasRefresh = true))
    }

    return banners
}

/**
 * A dollar amount written in a sentence: "$18.40", "-$1,200", "+$5". The commas must come in
 * threes, so a comma that ends a clause ("$750, then...") stays outside. The website's AMOUNT_IN_TEXT.
 */
private val AMOUNT_IN_TEXT = Regex("""[−+-]?\$\d+(?:,\d{3})*(?:\.\d+)?""")

/** A sentence cut into plain words and the amounts in it, so only the amounts blur: "Two $18.40 charges". */
fun splitAmounts(sentence: String): List<BannerPart> {
    val parts = mutableListOf<BannerPart>()
    var textStart = 0
    for (match in AMOUNT_IN_TEXT.findAll(sentence)) {
        if (match.range.first > textStart) parts.add(BannerPart(sentence.substring(textStart, match.range.first)))
        parts.add(BannerPart(match.value, isAmount = true))
        textStart = match.range.last + 1
    }
    if (textStart < sentence.length) parts.add(BannerPart(sentence.substring(textStart)))
    return parts
}
