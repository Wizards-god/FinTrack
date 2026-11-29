// One row in a transaction list: initials badge · merchant and details · amount and time.
// The same information as the website's row (public/js/ui/transaction-row.js), plus a "New" pill on one that
// arrived since you last looked (NewMarks.kt).

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.KIND_DESCRIPTIONS
import me.parjanya.fintrack.core.finance.NEUTRAL_PALETTE_SLOT
import me.parjanya.fintrack.core.finance.categoryLabel
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.format.formatClockTime
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.merchantInitials
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackColors
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/** How strongly the group's color washes the initials badge. */
private const val BADGE_TINT_ALPHA = 0.16f

/** Transactions that count toward nothing (transfers, card payments) are drawn a little fainter. */
private const val EXCLUDED_ROW_ALPHA = 0.62f

/** A transaction's color: its group's, or neutral gray when it doesn't count toward anything. */
fun transactionColor(colors: FinTrackColors, transaction: Transaction): Color {
    val slot = if (transaction.isExcluded) NEUTRAL_PALETTE_SLOT else groupPaletteSlot(transaction.group)
    return colors.paletteColor(slot)
}

/** The short label on a flagged transaction's pill: why the nightly sync wants you to look at it. */
fun flagShortLabel(flagType: String): String = when (flagType) {
    "needs_receipt" -> "Receipt"
    "unclear" -> "Unclear"
    "check" -> "Check"
    "unmatched" -> "Unmatched"
    else -> "Review"
}

/**
 * @param showDate put the date in the gray line (for lists that aren't already grouped by day)
 * @param showFlagReason for flagged rows, show why it was flagged instead of the note
 */
@Composable
fun TransactionRow(
    database: Database,
    transaction: Transaction,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDate: Boolean = false,
    showFlagReason: Boolean = false,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val isMoneyIn = transaction.amount > 0
    val dotColor = transactionColor(colors, transaction)

    // The gray line under the merchant: "Oct 14 · Dining Out · Demo Card"
    // (a one-time purchase says "One-time · was Travel").
    val details = listOfNotNull(
        if (showDate) formatShortDate(transaction.date) else null,
        if (transaction.isExcluded) KIND_DESCRIPTIONS[transaction.kind]?.label else categoryLabel(transaction).ifEmpty { null },
        database.accountName(transaction.accountId).ifEmpty { null },
    ).joinToString(" · ")

    val flag = transaction.flag
    val isNew = transaction.id in LocalNewTransactionIds.current
    val secondLine = if (showFlagReason && flag != null) {
        flag.message
    } else {
        transaction.note.ifEmpty { transaction.receipt?.summary.orEmpty() }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = "Details", onClick = onClick)
            .alpha(if (transaction.isExcluded) EXCLUDED_ROW_ALPHA else 1f)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The round badge with the merchant's initials, washed in its group's color.
        Box(
            modifier = Modifier
                .size(Metrics.rowIcon)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = BADGE_TINT_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = merchantInitials(transaction.merchant),
                style = type.secondary.copy(fontWeight = FontWeight.SemiBold),
                color = if (colors.isDark) dotColor.lighten() else dotColor.darken(),
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = transaction.merchant,
                    style = type.rowTitle,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (transaction.receipt != null) {
                    Icon(FinTrackIcons.Receipt, contentDescription = "Receipt attached", tint = colors.faint, modifier = Modifier.size(14.dp))
                }
                if (flag != null) FlagPill(flagShortLabel(flag.type))
                if (isNew) NewPill()
            }
            if (details.isNotEmpty()) {
                Text(text = details, style = type.secondary, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (secondLine.isNotEmpty()) {
                Text(text = secondLine, style = type.secondary, color = colors.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            AmountText(
                text = formatSignedMoney(transaction.amount),
                color = if (isMoneyIn && !transaction.isExcluded) colors.positive else colors.text,
            )
            if (transaction.time != null) {
                Text(text = formatClockTime(transaction.time), style = type.caption, color = colors.faint)
            }
        }
    }
}

/** The small amber pill on a flagged transaction. */
@Composable
fun FlagPill(text: String, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    Text(
        text = text,
        style = FinTrackTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
        color = colors.warning,
        maxLines = 1,
        modifier = modifier
            .clip(Shapes.pill)
            .background(colors.warning.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** A color moved a third of the way toward white: readable on its own dark wash. */
private fun Color.lighten(): Color = Color(
    red = red + (1f - red) * 0.35f,
    green = green + (1f - green) * 0.35f,
    blue = blue + (1f - blue) * 0.35f,
    alpha = alpha,
)

/** A color moved a quarter of the way toward black: readable on its own light wash. */
private fun Color.darken(): Color = Color(red = red * 0.72f, green = green * 0.72f, blue = blue * 0.72f, alpha = alpha)
