// "This week" on Insights: the last 7 days in a few lines, where the money went, the biggest purchase
// and what's coming up. The same card as the website's thisWeekCard (public/js/views/insights.js).
//
// core/finance/Digest.kt also writes these as plain sentences, for notifications. Here the card is
// built from the numbers instead, so each amount can be hidden by Hide amounts on its own and the
// biggest purchase can be a real row you can tap.

package me.parjanya.fintrack.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.UpcomingCharge
import me.parjanya.fintrack.core.finance.WeeklyDigest
import me.parjanya.fintrack.core.finance.dismissalChecker
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.setApartSentence
import me.parjanya.fintrack.core.finance.weeklyDigest
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/**
 * The weekly digest on screen. Worked out again only when the data, the dismissed items or the day
 * change.
 */
@Composable
fun ThisWeekCard(page: PageContext) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val database = page.database

    val digest = remember(database, page.settings.dismissed, page.today) {
        weeklyDigest(database, page.today, dismissalChecker(page.settings.dismissed))
    }

    val range = "${formatShortDate(digest.from)} – ${formatShortDate(digest.to)}"
    val comparedWith = if (digest.usualWeek != null) " · compared with the 4 weeks before" else ""

    Card(
        title = "This week",
        subtitle = "$range$comparedWith",
        // The biggest purchase is a tappable row, which sits closer to the card's edge than plain text.
        contentPadding = PaddingValues(start = Metrics.cardPadding, end = Metrics.cardPadding, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        Text(text = digest.headline, style = type.bodyStrong, color = colors.text, modifier = Modifier.hiddenWhenPrivate())

        // One-time purchases and housing aren't in the headline's number, so a sentence under it says they exist.
        val oneTimeNote = setApartSentence(digest.oneTime, digest.housing)
        if (oneTimeNote.isNotEmpty()) {
            Text(text = oneTimeNote, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate())
        }

        val usualWeek = digest.usualWeek
        if (usualWeek != null && digest.purchaseCount > 0) {
            Text(
                text = "A usual week, the average of the 4 before this one, comes to ${formatMoney(usualWeek)}.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate(),
            )
        }

        WhereItWent(digest)
        BiggestPurchase(page, digest)
        ComingUp(page, digest.upcoming)
    }
}

/** A small heading inside the card, like "Where it went". */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = FinTrackTheme.colors.muted,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

/** The categories the week's money went to most, with a dot in each one's group color. */
@Composable
private fun WhereItWent(digest: WeeklyDigest) {
    if (digest.topCategories.isEmpty()) return

    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    SectionLabel("Where it went")
    for (top in digest.topCategories) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ColorDot(colors.paletteColor(groupPaletteSlot(top.group)))
            Text(text = top.category, style = type.body, color = colors.text, modifier = Modifier.weight(1f))
            AmountText(text = formatMoney(top.amount))
        }
    }
}

/** The biggest purchase of the week, as a row you can tap to open. */
@Composable
private fun BiggestPurchase(page: PageContext, digest: WeeklyDigest) {
    val transaction = digest.biggestPurchase ?: return

    SectionLabel("Biggest purchase")
    TransactionRow(
        database = page.database,
        transaction = transaction,
        onClick = { page.actions.openTransaction(transaction) },
        showDate = true,
    )
}

/** Recurring charges due in the next 7 days, each opening its merchant's page. */
@Composable
private fun ComingUp(page: PageContext, upcoming: List<UpcomingCharge>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    if (upcoming.isEmpty()) {
        SectionLabel("Coming up")
        Text(text = "No regular charges due in the next 7 days.", style = type.secondary, color = colors.faint)
        return
    }

    SectionLabel("Coming up in the next 7 days")
    for (item in upcoming) {
        // The latest charge is the best guess for the next one: it already has any new price.
        val whenText = "${formatShortDate(item.charge.nextDate)}, ${daysAwayText(item.daysUntil)}" // "Oct 18, in 2 days"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Shapes.inner)
                .pressable(onClick = { page.actions.open(Route.Merchant(item.charge.merchant)) })
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = item.charge.merchant, style = type.rowTitle, color = colors.text)
                Text(text = whenText, style = type.secondary, color = colors.muted)
            }
            AmountText(text = formatMoney(item.charge.latestAmount))
        }
    }
}

/** -2 becomes "not charged yet" (it's late), 0 "today", 1 "tomorrow", 5 "in 5 days". */
private fun daysAwayText(daysUntil: Int): String = when {
    daysUntil < 0 -> "not charged yet"
    daysUntil == 0 -> "today"
    daysUntil == 1 -> "tomorrow"
    else -> "in $daysUntil days"
}
