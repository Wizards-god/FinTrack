// Subscription watch: the page that keeps an eye on everything that renews. It shows what changed (a
// price rise, a trial that turned into a subscription, something new, a charge from something you
// planned to cancel), asks "Still using it?" because a bank can't know, tracks what you plan to
// cancel, and lists everything that renews. The same page as the website's
// (public/js/views/subscriptions.js); the numbers come from core finance/Subscriptions.kt.
//
// Your decisions (keep, plan to cancel, "got it") are app settings, so they go through
// page.actions.changeSettings and reach Google Drive like budgets do. Every button names its
// merchant for a screen reader ("Keep: StreamBox"), so five buttons aren't all called "Keep".

package me.parjanya.fintrack.ui.screens.subscriptions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.SubscriptionMark
import me.parjanya.fintrack.core.data.SubscriptionStatus
import me.parjanya.fintrack.core.data.dismissChange
import me.parjanya.fintrack.core.data.markSubscriptionChange
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.finance.CancelledSubscription
import me.parjanya.fintrack.core.finance.CancellingSubscription
import me.parjanya.fintrack.core.finance.SubscriptionAlert
import me.parjanya.fintrack.core.finance.SubscriptionAlertType
import me.parjanya.fintrack.core.finance.SubscriptionItem
import me.parjanya.fintrack.core.finance.SubscriptionWatch
import me.parjanya.fintrack.core.finance.subscriptionWatch
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.Pill
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.navigation.ExportBarAction
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/* -------------------------------------------------------------------------- */
/* Numbers                                                                    */
/* -------------------------------------------------------------------------- */

/** "Still using it?" asks about this many at a time, biggest cost first, so the page stays short. */
private const val MOST_TO_REVIEW_AT_ONCE = 5


/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

/** The Subscription watch page. */
@Composable
fun SubscriptionsScreen(page: PageContext) {
    val marks = page.settings.subscriptionMarks

    // Heavy work: only worked out again when the data, the day, or a decision changes.
    val watch = remember(page.database, page.today, page.settings) {
        subscriptionWatch(
            database = page.database,
            today = page.today,
            marks = page.settings.subscriptionMarks,
            dismissed = page.settings.dismissed,
        )
    }

    val alertCount = watch.alerts.size
    val subtitle = if (alertCount > 0) "${countOf(alertCount, "thing")} to look at" else "Nothing new"

    FinTrackScreen(title = "Subscription watch", subtitle = subtitle, onBack = page.actions.goBack, actions = { ExportBarAction(page) }) {
        if (!hasAnythingToShow(watch)) {
            item(key = "empty") {
                Card {
                    EmptyState(
                        title = "Nothing regular yet",
                        message = "Subscriptions show up here once they’ve charged on a schedule a couple of times.",
                    )
                }
            }
            return@FinTrackScreen
        }

        item(key = "hero") { HeroCard(watch) }
        item(key = "alerts") { AlertsCard(page, watch.alerts, marks) }
        if (watch.toReview.isNotEmpty()) {
            item(key = "review") { StillUsingItCard(page, watch.toReview) }
        }
        if (watch.cancelling.isNotEmpty()) {
            item(key = "cancelling") { CancellingCard(page, watch.cancelling) }
        }
        if (watch.cancelled.isNotEmpty()) {
            item(key = "cancelled") { CancelledCard(watch.cancelled) }
        }
        if (watch.lapsed.isNotEmpty()) {
            item(key = "lapsed") { LapsedCard(page, watch.lapsed) }
        }
        val renewing = watch.items.filter { item -> !item.charge.isLapsed }
        if (renewing.isNotEmpty()) {
            item(key = "everything") { EverythingCard(page, renewing) }
        }
    }
}

/**
 * True when the page has something to say. Not only when charges recur: a trial that just turned into a
 * subscription, or a plan to cancel, matters even before anything has charged on a schedule twice.
 */
private fun hasAnythingToShow(watch: SubscriptionWatch): Boolean {
    return watch.items.isNotEmpty() || watch.alerts.isNotEmpty() || watch.cancelling.isNotEmpty() || watch.cancelled.isNotEmpty()
}

/* -------------------------------------------------------------------------- */
/* Saving decisions                                                           */
/* -------------------------------------------------------------------------- */

/**
 * Records a decision about one subscription. [price] is one charge of it: a later purchase only counts
 * as "it charged again" when it costs about that much.
 */
private fun saveDecision(
    page: PageContext,
    status: SubscriptionStatus,
    key: String,
    merchant: String,
    yearlyCost: Double,
    price: Double,
) {
    val mark = SubscriptionMark(status = status, at = page.today.toString(), merchant = merchant, yearlyCost = yearlyCost, price = price)
    page.actions.changeSettings(markSubscriptionChange(key, mark))

    // The website's toast, worded the same way.
    val message = if (status == SubscriptionStatus.KEEP) "Keeping $merchant" else "Planning to cancel $merchant"
    page.actions.showMessage(message)
}

/** Takes a decision back ("Changed my mind"). */
private fun forgetDecision(page: PageContext, key: String) {
    page.actions.changeSettings(markSubscriptionChange(key, null))
    page.actions.showMessage("Plan removed")
}

/* -------------------------------------------------------------------------- */
/* Small pieces                                                               */
/* -------------------------------------------------------------------------- */

/** A button whose spoken name includes the merchant: "Keep: StreamBox". */
@Composable
private fun MerchantButton(label: String, merchant: String, onClick: () -> Unit, style: ButtonStyle = ButtonStyle.TONAL) {
    FinTrackButton(
        text = label,
        style = style,
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = "$label: $merchant" },
    )
}

/** The row of buttons under a subscription. They wrap onto a second line on a narrow phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonRow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

/**
 * A merchant's name with a gray detail under it: "StreamBox" over "Oct 16".
 *
 * @param isDetailAnAmount true when the detail is a cost ("$14.99 a month"): under Hide amounts only the
 *   detail is blurred, never the merchant's name
 */
@Composable
private fun NameWithDetail(name: String, detail: String, modifier: Modifier = Modifier, isDetailAnAmount: Boolean = false) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val detailModifier = if (isDetailAnAmount) Modifier.hiddenWhenPrivate() else Modifier
    Column(modifier = modifier) {
        Text(text = name, style = type.rowTitle, color = colors.text)
        Text(text = detail, style = type.secondary, color = colors.faint, modifier = detailModifier)
    }
}

/** A date written as text in the settings ("2026-10-16") shown as "Oct 16"; anything unreadable is shown as it is. */
private fun shortDateOfText(text: String): String {
    val date = parseDateOrNull(text) ?: return text
    return formatShortDate(date)
}

/** "every 2 weeks" becomes "Every 2 weeks". */
private fun sentenceCase(text: String): String {
    return text.replaceFirstChar { letter -> letter.uppercase() }
}

/** "$14.99 a month" or "$120.00 a year": what one item costs on its own schedule. */
private fun costText(item: SubscriptionItem): String {
    return if (item.charge.cadence == "yearly") "${formatMoney(item.charge.yearlyCost)} a year" else "${formatMoney(item.charge.monthlyCost)} a month"
}

/* -------------------------------------------------------------------------- */
/* The top card                                                               */
/* -------------------------------------------------------------------------- */

/** "$120.00 a month" with the yearly cost, how many charges that is, and any saving from cancelling. */
@Composable
private fun HeroCard(watch: SubscriptionWatch) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val totals = watch.totals

    Card {
        Text(text = "Regular charges", style = type.secondary, color = colors.muted)
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AmountText(text = formatMoney(totals.monthly), style = type.heroNumber, modifier = Modifier.alignByBaseline())
            Text(text = "a month", style = type.body, color = colors.faint, modifier = Modifier.alignByBaseline())
        }
        Text(
            text = "About ${formatMoney(totals.yearly)} a year",
            style = type.secondary,
            color = colors.muted,
            modifier = Modifier
                .padding(top = 8.dp)
                .hiddenWhenPrivate(),
        )
        Text(
            text = "across ${countOf(totals.count, "regular charge")}",
            style = type.secondary,
            color = colors.faint,
        )
        if (watch.savedPerYear > 0) {
            Text(
                text = "Cancelling saved you about ${formatMoney(watch.savedPerYear)} a year",
                style = type.secondary,
                color = colors.positive,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .hiddenWhenPrivate(),
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Worth a look                                                               */
/* -------------------------------------------------------------------------- */

/** Price rises, trials that ended, new subscriptions and charges you meant to stop. */
@Composable
private fun AlertsCard(page: PageContext, alerts: List<SubscriptionAlert>, marks: Map<String, SubscriptionMark>) {
    Card(title = "Worth a look", subtitle = "Price rises, trials that ended, new subscriptions and charges you meant to stop") {
        if (alerts.isEmpty()) {
            Text(
                text = "Nothing new. We’ll point out price rises, new subscriptions and trials that turn into charges.",
                style = FinTrackTheme.type.secondary,
                color = FinTrackTheme.colors.faint,
            )
            return@Card
        }
        for ((index, alert) in alerts.withIndex()) {
            if (index > 0) RowDivider(modifier = Modifier.padding(vertical = 12.dp))
            AlertRow(page, alert, marks)
        }
    }
}

/** One alert: the headline, the sentence, and its buttons. A still-charging alert can only be answered by a decision. */
@Composable
private fun AlertRow(page: PageContext, alert: SubscriptionAlert, marks: Map<String, SubscriptionMark>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // The yearly cost and price saved with the original decision, kept when the decision is renewed.
    val yearlyCost = marks[alert.key]?.yearlyCost ?: 0.0
    val price = marks[alert.key]?.price ?: 0.0

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NameWithDetail(name = alert.merchant, detail = formatShortDate(alert.date), modifier = Modifier.weight(1f))
            AmountText(text = formatMoney(alert.amount), style = type.rowNumber)
        }
        Text(
            text = alert.message,
            style = type.secondary,
            color = colors.muted,
            modifier = Modifier
                .padding(top = 6.dp)
                .hiddenWhenPrivate(),
        )
        ButtonRow {
            MerchantButton(label = "Details", merchant = alert.merchant, onClick = { page.actions.open(Route.Merchant(alert.merchant)) })
            if (alert.type == SubscriptionAlertType.STILL_CHARGING) {
                MerchantButton(
                    label = "Plan to cancel still stands",
                    merchant = alert.merchant,
                    onClick = { saveDecision(page, SubscriptionStatus.CANCELLING, alert.key, alert.merchant, yearlyCost, price) },
                )
                MerchantButton(
                    label = "Keep it after all",
                    merchant = alert.merchant,
                    onClick = { saveDecision(page, SubscriptionStatus.KEEP, alert.key, alert.merchant, yearlyCost, price) },
                )
            } else {
                MerchantButton(label = "Got it", merchant = alert.merchant, onClick = { page.actions.changeSettings(dismissChange(listOf(alert.id))) })
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Still using it?                                                            */
/* -------------------------------------------------------------------------- */

/** Asks about the biggest subscriptions you haven't answered for yet, a few at a time. */
@Composable
private fun StillUsingItCard(page: PageContext, toReview: List<SubscriptionItem>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val shown = toReview.take(MOST_TO_REVIEW_AT_ONCE)
    val moreCount = toReview.size - shown.size

    Card(title = "Still using it?", subtitle = "Keep what you use, and plan to cancel what you don’t") {
        Text(
            text = "Your bank can’t show whether you still use something, so FinTrack asks.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        for ((index, item) in shown.withIndex()) {
            if (index > 0) RowDivider(modifier = Modifier.padding(vertical = 12.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                NameWithDetail(name = item.merchant, detail = costText(item), isDetailAnAmount = true)
                Text(
                    text = "You’ve paid ${formatMoney(item.paidSoFar)} since ${formatShortDate(item.charge.firstDate)}.",
                    style = type.secondary,
                    color = colors.muted,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .hiddenWhenPrivate(),
                )
                ButtonRow {
                    MerchantButton(
                        label = "Keep",
                        merchant = item.merchant,
                        onClick = { saveDecision(page, SubscriptionStatus.KEEP, item.key, item.merchant, item.charge.yearlyCost, item.charge.latestAmount) },
                    )
                    MerchantButton(
                        label = "Plan to cancel",
                        merchant = item.merchant,
                        onClick = { saveDecision(page, SubscriptionStatus.CANCELLING, item.key, item.merchant, item.charge.yearlyCost, item.charge.latestAmount) },
                    )
                }
            }
        }

        if (moreCount > 0) {
            Text(
                text = "${countOf(moreCount, "more subscription")} to ask about once you’ve answered these.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Planning to cancel, cancelled, probably cancelled                          */
/* -------------------------------------------------------------------------- */

/** Subscriptions you decided to stop, with what to expect and a way to change your mind. */
@Composable
private fun CancellingCard(page: PageContext, cancelling: List<CancellingSubscription>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Planning to cancel", subtitle = "Subscriptions you decided to stop") {
        for ((index, entry) in cancelling.withIndex()) {
            if (index > 0) RowDivider(modifier = Modifier.padding(vertical = 12.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(text = entry.merchant, style = type.rowTitle, color = colors.text)
                Text(
                    text = cancellingSentence(entry, page),
                    style = type.secondary,
                    color = colors.muted,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .hiddenWhenPrivate(),
                )
                ButtonRow {
                    MerchantButton(label = "Details", merchant = entry.merchant, onClick = { page.actions.open(Route.Merchant(entry.merchant)) })
                    MerchantButton(label = "Changed my mind", merchant = entry.merchant, onClick = { forgetDecision(page, entry.key) })
                }
            }
        }
    }
}

/** What to expect from a subscription you plan to cancel: the next charge, or that it has gone quiet. */
private fun cancellingSentence(entry: CancellingSubscription, page: PageContext): String {
    val yearly = formatMoney(entry.yearlyCost)
    val nextDate = entry.nextDate
    val dataThrough = entry.dataThrough

    // The data may simply stop before the charge was due, so a quiet month can't be called a cancellation yet.
    val dataNote = if (dataThrough != null) " Your data runs through ${formatShortDate(dataThrough)}, so this can’t be confirmed yet." else ""

    return when {
        nextDate != null && nextDate >= page.today ->
            "Next charge expected ${formatShortDate(nextDate)}. Cancel before then to save about $yearly a year."
        nextDate != null ->
            "A charge was expected ${formatShortDate(nextDate)} and hasn’t come.$dataNote If it stays quiet you’ll save about $yearly a year."
        else ->
            "No charge since you decided on ${shortDateOfText(entry.mark.at)}.$dataNote If it stays quiet you’ll save about $yearly a year."
    }
}

/** Planned cancellations that have stopped charging. */
@Composable
private fun CancelledCard(cancelled: List<CancelledSubscription>) {
    Card(title = "Cancelled", subtitle = "Planned cancellations that have stopped charging") {
        for ((index, entry) in cancelled.withIndex()) {
            if (index > 0) RowDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NameWithDetail(
                    name = entry.merchant,
                    detail = "Planned ${shortDateOfText(entry.mark.at)}, no charge since",
                    modifier = Modifier.weight(1f),
                )
                AmountText(text = "${formatMoney(entry.yearlyCost)} a year", style = FinTrackTheme.type.rowNumber)
            }
        }
    }
}

/** Subscriptions that stopped charging although you never said you cancelled them. */
@Composable
private fun LapsedCard(page: PageContext, lapsed: List<SubscriptionItem>) {
    val colors = FinTrackTheme.colors

    Card(title = "Probably cancelled", subtitle = "These stopped charging, but you didn’t tell us you cancelled them") {
        for ((index, item) in lapsed.withIndex()) {
            if (index > 0) RowDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Shapes.inner)
                    .pressable(onClick = { page.actions.open(Route.Merchant(item.merchant)) })
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NameWithDetail(
                    name = item.merchant,
                    detail = "Last charged ${formatShortDate(item.charge.lastDate)}",
                    modifier = Modifier.weight(1f),
                )
                AmountText(text = costText(item), style = FinTrackTheme.type.rowNumber)
            }
        }
        Text(
            text = "They aren’t counted in the totals or as savings.",
            style = FinTrackTheme.type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/* -------------------------------------------------------------------------- */
/* Everything that renews                                                     */
/* -------------------------------------------------------------------------- */

/** Every renewing charge, biggest monthly cost first. */
@Composable
private fun EverythingCard(page: PageContext, renewing: List<SubscriptionItem>) {
    Card(title = "Everything that renews", subtitle = "Biggest monthly cost first · tap one to see every payment") {
        for ((index, item) in renewing.withIndex()) {
            if (index > 0) RowDivider()
            RenewalRow(item, onClick = { page.actions.open(Route.Merchant(item.merchant)) })
        }
        Text(
            text = "This list comes from charges that repeat on a steady schedule, so a subscription that has only charged once won’t be here yet.",
            style = FinTrackTheme.type.secondary,
            color = FinTrackTheme.colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** One renewing charge: name and pills, details underneath, and the cost on the right in both units. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenewalRow(item: SubscriptionItem, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val charge = item.charge

    // A date that has passed is never called "next": a late charge is "due".
    val whenText = if (charge.isOverdue) "due ${formatShortDate(charge.nextDate)}, not charged yet" else "next ${formatShortDate(charge.nextDate)}"

    val isYearly = charge.cadence == "yearly"
    val ownCost = if (isYearly) charge.yearlyCost else charge.monthlyCost
    val ownUnit = if (isYearly) "a year" else "a month"
    val otherCost = if (isYearly) charge.monthlyCost else charge.yearlyCost
    val otherUnit = if (isYearly) "a month" else "a year"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = item.merchant, style = type.rowTitle, color = colors.text)
                if (item.mark?.status == SubscriptionStatus.KEEP) Pill("Keep", colors.positive)
                if (item.mark?.status == SubscriptionStatus.CANCELLING) Pill("Plan to cancel", colors.warning)
                val priceChange = charge.priceChange
                if (priceChange != null) {
                    if (priceChange.percent < 0) {
                        Pill("Price down ${-priceChange.percent}%", colors.positive)
                    } else {
                        Pill("Price up ${priceChange.percent}%", colors.warning)
                    }
                }
                if (charge.isNew) Pill("New", colors.accent)
            }
            Text(
                text = "${sentenceCase(charge.cadence)} · ${formatMoney(charge.latestAmount)} a charge · $whenText",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .hiddenWhenPrivate(),
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            AmountText(text = "${formatMoney(ownCost)} $ownUnit", style = type.rowNumber)
            AmountText(text = "${formatMoney(otherCost)} $otherUnit", style = type.caption, color = colors.faint)
        }
    }
}
