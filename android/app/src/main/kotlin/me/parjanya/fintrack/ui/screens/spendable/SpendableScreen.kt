// Spendable: how much you can spend right now without carrying a balance on your card, how that
// number is worked out, and how long it lasts at your recent pace.
// The same page as the website's (public/js/views/spendable.js).

package me.parjanya.fintrack.ui.screens.spendable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Account
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.BurnRate
import me.parjanya.fintrack.core.finance.SpendableMoney
import me.parjanya.fintrack.core.finance.amountOwed
import me.parjanya.fintrack.core.finance.cashIn
import me.parjanya.fintrack.core.finance.forecastSpendable
import me.parjanya.fintrack.core.finance.describeHousingPayments
import me.parjanya.fintrack.core.finance.recentBurnRate
import me.parjanya.fintrack.core.finance.setApartPhrase
import me.parjanya.fintrack.core.finance.spendableRunway
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatTimeAgo
import me.parjanya.fintrack.core.format.formatTimestamp
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.core.format.pluralWord
import me.parjanya.fintrack.core.format.splitAmounts
import me.parjanya.fintrack.core.format.splitMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.Meter
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** Cashflow refreshes the banks daily, so bank data older than this means a refresh was missed. */
private val BANK_DATA_IS_OLD_AFTER: Duration = Duration.ofHours(36)

/** The card balance is only as fresh as your last screenshot. */
private val CARD_DATA_IS_OLD_AFTER: Duration = Duration.ofDays(3)

/** How many days of spending "How long it lasts" looks back over. */
private const val BURN_RATE_DAYS = 30

@Composable
fun SpendableScreen(page: PageContext) {
    val database = page.database
    val money = remember(database) { spendableMoney(database) }
    val burnRate = remember(database, page.today) { recentBurnRate(database, page.today, BURN_RATE_DAYS) }
    val forecast = remember(database, page.today) { forecastSpendable(database, page.today) }

    FinTrackScreen(
        title = "Spendable",
        subtitle = "What you can spend without carrying a balance on your card",
        actions = { StandardBarActions(page) },
    ) {
        item(key = "hero") { SpendableHero(database, money) }
        item(key = "forecast") { ForecastCard(forecast) }
        item(key = "equation") { HowItAddsUpCard(database, money) }
        item(key = "runway") { HowLongItLastsCard(database, money, burnRate, page.today) }
        for (card in money.creditCards) {
            item(key = "card-${card.id}") { CardSummaryCard(page, card) }
        }
    }
}

/** When the newest card-balance reading was taken: the latest screenshot, else the account's as-of. */
private fun cardBalanceTakenAt(database: Database, money: SpendableMoney): String {
    val latestSnapshot = database.card?.snapshots?.lastOrNull()
    return latestSnapshot?.takenAt?.ifEmpty { null } ?: money.creditCards.firstOrNull()?.asOf.orEmpty()
}

@Composable
private fun SpendableHero(database: Database, money: SpendableMoney) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val amount = splitMoney(money.spendable)
    val isNegative = money.spendable < 0

    // Freshness: the oldest bank refresh, and the newest card screenshot.
    val now = Instant.now()
    val oldestBankData = money.bankAccounts.map { account -> account.syncedAt.ifEmpty { account.asOf } }.filter { it.isNotEmpty() }.minOrNull()
    val cardDataTakenAt = cardBalanceTakenAt(database, money)
    // A bare day ("2026-10-16") counts as the end of that day.
    val bankDataTime = oldestBankData?.let { time -> parseTimestamp(if (time.length <= 10) "${time}T23:59:00" else time) }
    val bankDataIsOld = bankDataTime != null && Duration.between(bankDataTime, now) > BANK_DATA_IS_OLD_AFTER
    val cardDataTime = parseTimestamp(cardDataTakenAt)
    val cardDataIsOld = cardDataTime != null && Duration.between(cardDataTime, now) > CARD_DATA_IS_OLD_AFTER

    Card(contentPadding = PaddingValues(24.dp)) {
        Text(text = "Spendable now", style = type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.muted)
        Row(modifier = Modifier.padding(top = 4.dp).hiddenWhenPrivate()) {
            Text(
                text = amount.whole,
                style = type.heroNumber,
                color = if (isNegative) colors.negative else colors.text,
                modifier = Modifier.alignByBaseline(),
            )
            Text(text = amount.cents, style = type.heroCents, color = colors.muted, modifier = Modifier.alignByBaseline())
        }

        Spacer(Modifier.height(14.dp))

        if (isNegative) {
            Text(
                text = "You owe ${formatMoney(-money.spendable)} more on your card than you have in your bank accounts.",
                style = type.secondary,
                color = colors.muted,
                modifier = Modifier.hiddenWhenPrivate(),
            )
        } else {
            Text(
                text = "Everything in your bank accounts minus what you owe on your card. Spend up to this and you can still pay the card off in full.",
                style = type.secondary,
                color = colors.muted,
            )
        }

        if (bankDataIsOld || cardDataIsOld) {
            val bankPart = if (bankDataIsOld) "Bank balances are from ${formatTimestamp(oldestBankData.orEmpty())}. " else ""
            val cardPart = if (cardDataIsOld) {
                "The card balance is from a screenshot taken ${formatTimeAgo(cardDataTakenAt, now)}; take a new one for an exact number."
            } else {
                ""
            }
            Text(text = (bankPart + cardPart).trim(), style = type.secondary, color = colors.warning, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** The working: each bank account, their total, minus each card, equals spendable. */
@Composable
private fun HowItAddsUpCard(database: Database, money: SpendableMoney) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val cardDataTakenAt = cardBalanceTakenAt(database, money)

    Card(title = "How it adds up", subtitle = "Available balances, so pending debits are already taken out") {
        for (account in money.bankAccounts) {
            val mask = if (account.mask.isNotEmpty()) "··${account.mask} · " else ""
            val asOfTime = account.syncedAt.ifEmpty { account.asOf }
            val asOf = if (asOfTime.isNotEmpty()) "as of ${formatTimestamp(asOfTime)}" else ""
            LabelValueRow(label = account.name, detail = (mask + asOf).ifEmpty { null }, value = formatMoney(cashIn(account)), isAmount = true)
        }

        RowDivider(Modifier.padding(vertical = 4.dp))
        LabelValueRow(label = "Cash in your accounts", value = formatMoney(money.cash), isAmount = true, isStrong = true)

        for (card in money.creditCards) {
            LabelValueRow(
                label = "${card.name} owed",
                detail = if (cardDataTakenAt.isNotEmpty()) "from your card screenshot, ${formatTimestamp(cardDataTakenAt)}" else null,
                value = "−${formatMoney(amountOwed(card))}",
                isAmount = true,
            )
        }

        RowDivider(Modifier.padding(vertical = 4.dp))
        LabelValueRow(
            label = "Spendable",
            value = formatBalance(money.spendable),
            isAmount = true,
            isStrong = true,
            valueColor = if (money.spendable < 0) colors.text else colors.positive,
        )

        Spacer(Modifier.height(12.dp))
        SplitBar(money)

        Text(
            text = "Money you've moved into investments isn't counted.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** A bar split into "spendable" (green) and "set aside for the card" (hatched), with its legend. */
@Composable
private fun SplitBar(money: SpendableMoney) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val spendableFraction = if (money.cash > 0) (money.spendable / money.cash).coerceIn(0.0, 1.0).toFloat() else 0f
    val setAside = minOf(money.owed, maxOf(money.cash, 0.0))
    val description = "${formatMoney(money.spendable)} spendable and ${formatMoney(money.owed)} set aside for the card, out of ${formatMoney(money.cash)} cash"

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(Shapes.pill)
            .semantics { contentDescription = description },
    ) {
        val splitAt = size.width * spendableFraction
        drawRect(colors.track)
        drawRect(colors.positive, size = Size(splitAt, size.height))

        // The part set aside for the card: diagonal stripes, like the hatching on the website.
        clipRect(left = splitAt) {
            val stripeGap = 6.dp.toPx()
            var x = splitAt - size.height
            while (x < size.width) {
                drawLine(colors.axisLine, start = Offset(x, size.height), end = Offset(x + size.height, 0f), strokeWidth = 2.dp.toPx())
                x += stripeGap
            }
        }
    }

    Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorDot(colors.positive)
            Text(text = "Spendable", style = type.secondary, color = colors.muted, modifier = Modifier.weight(1f))
            AmountText(text = formatMoney(maxOf(money.spendable, 0.0)), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorDot(colors.axisLine)
            Text(text = "Set aside for the card", style = type.secondary, color = colors.muted, modifier = Modifier.weight(1f))
            AmountText(text = formatMoney(setAside), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.muted)
        }
    }
}

/** The days in a year, for "more than 3 years". */
private const val DAYS_IN_A_YEAR = 365

/**
 * Spending pace over the last 30 days, and how long spendable lasts at that pace. One-time purchases and housing
 * aren't in the pace, so it says how much was left out; the rent comes back in as a dip on each due day.
 */
@Composable
private fun HowLongItLastsCard(database: Database, money: SpendableMoney, burnRate: BurnRate, today: LocalDate) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val runway = remember(database, money.spendable, burnRate, today) { spendableRunway(database, money.spendable, burnRate, today) }
    val setApart = setApartPhrase(burnRate.oneTime, burnRate.housing, ::formatMoney)

    Card(title = "How long it lasts", subtitle = "At your pace over the last $BURN_RATE_DAYS days") {
        if (burnRate.total <= 0 && setApart.isNotEmpty()) {
            // Only one-time purchases or housing in the window: say so, rather than claim nothing left the accounts.
            EmptyState(
                title = "No regular spending in the last $BURN_RATE_DAYS days",
                messageParts = splitAmounts("$setApart left your accounts, not counted.").map { part -> SentencePart(part.text, part.isAmount) },
            )
        } else if (burnRate.total <= 0) {
            EmptyState(title = "No spending in the last $BURN_RATE_DAYS days", message = "Nothing left your accounts for purchases or card bills.")
        } else {
            Row(modifier = Modifier.hiddenWhenPrivate()) {
                Text(text = formatMoney(burnRate.perDay), style = type.statNumber, color = colors.text, modifier = Modifier.alignByBaseline())
                Text(text = " / day", style = type.secondary, color = colors.muted, modifier = Modifier.alignByBaseline())
            }
            // One-time purchases and housing aren't in the pace, so say how much was left out.
            val leftOut = if (setApart.isNotEmpty()) ", not counting $setApart" else ""
            Text(
                text = "${formatMoney(burnRate.total)} left your accounts for purchases and card bills since ${formatShortDate(burnRate.start)}$leftOut.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(top = 4.dp).hiddenWhenPrivate(),
            )

            if (runway != null) {
                // The big number, and the sentence under it with the rent it counted (see spendableRunway).
                val rentClause = if (runway.payments.isNotEmpty()) ", counting ${describeHousingPayments(runway.payments, ::formatMoney)}" else ""
                val years = (runway.moreThanDays ?: 0) / DAYS_IN_A_YEAR
                val bigNumber = if (runway.moreThanDays != null) "More than $years" else runway.days.toString()
                val unit = if (runway.moreThanDays != null) pluralWord(years, "year") else pluralWord(runway.days ?: 0, "day")
                Row(modifier = Modifier.padding(top = 16.dp)) {
                    Text(text = bigNumber, style = type.heroNumber.copy(fontSize = type.statNumber.fontSize * 1.5f), color = colors.text, modifier = Modifier.alignByBaseline())
                    Text(text = " $unit", style = type.body, color = colors.muted, modifier = Modifier.alignByBaseline())
                }
                val runsOutOn = runway.runsOutOn
                val sentence = if (runsOutOn != null) {
                    "Spendable runs out around ${formatShortDate(runsOutOn)} if nothing new comes in$rentClause."
                } else {
                    "Spendable lasts more than $years ${pluralWord(years, "year")} at this pace if nothing new comes in$rentClause."
                }
                SentenceWithAmounts(
                    parts = splitAmounts(sentence).map { part -> SentencePart(part.text, part.isAmount) },
                    style = type.secondary,
                    color = colors.faint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            } else if (money.spendable < 0) {
                Text(text = "Nothing to run down: spendable is below zero.", style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 12.dp))
            }
        }

        Text(
            text = "Transfers between your own accounts, tuition and investing aren't counted. Card charges are counted when you pay the card.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

/** What it takes to clear the card, how much of the limit is used, and any stretch no screenshot covers. */
@Composable
private fun CardSummaryCard(page: PageContext, card: Account) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val database = page.database

    val owed = amountOwed(card)
    val limit = card.limit ?: database.card?.limit
    val percentUsed = if (limit != null && limit > 0) minOf(100.0, owed / limit * 100) else null
    val gaps = database.card?.gaps.orEmpty()

    val availability = if (limit != null) " · ${formatMoney(limit - owed)} of ${formatMoney(limit)} available" else ""

    Card(
        title = card.name,
        subtitle = "Pay ${formatMoney(owed)} to clear it$availability",
        action = { CardLink("Card details", onClick = { page.actions.open(Route.Accounts) }) },
    ) {
        if (percentUsed != null) {
            Meter(fraction = (percentUsed / 100).toFloat(), color = colors.paletteColor(1))
            LabelValueRow(
                label = "${String.format(Locale.US, "%.1f", percentUsed)}% of the limit used",
                value = formatMoney(owed),
                isAmount = true,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (gaps.isNotEmpty()) {
            val stretches = gaps.joinToString(", ") { gap -> gapText(gap.from, gap.to) }
            Text(
                text = "The balance is exact (it's read from your screenshot), but some charges aren't itemized yet: no screenshot covers $stretches.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** "Sep 1 – Sep 14" for a stretch of days given as text; the raw text when a day can't be read. */
internal fun gapText(from: String, to: String): String {
    val fromDay = me.parjanya.fintrack.core.data.parseDateOrNull(from)
    val toDay = me.parjanya.fintrack.core.data.parseDateOrNull(to)
    return "${fromDay?.let(::formatShortDate) ?: from} – ${toDay?.let(::formatShortDate) ?: to}"
}
