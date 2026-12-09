// Subscription watch: the money logic behind the Subscription watch page. Pure, no screens.
// The same as public/js/finance/subscriptions.js.
//
// It builds on finance/Recurring.kt (which finds the charges that come back on a schedule) and adds
// what a person actually wants to know about them:
//   - trials: "$0.99 then $11.99" is recognised by finance/Recurring.kt (introChargeIn), which leaves
//     the trial charge out of the pattern search itself; here it only becomes an alert;
//   - alerts: a price rise, a trial that turned into a subscription, a brand-new subscription, and a
//     charge from something you planned to cancel;
//   - "Still using it?": bank data cannot show whether you still use something, so the app asks, and
//     remembers the answer (the "marks" kept in the app settings);
//   - cancelling: what you planned to cancel, what has stopped for good, and the yearly money saved.
//
// Everything is worked out for the `today` you pass in, never the real clock.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.SubscriptionMark
import me.parjanya.fintrack.core.data.SubscriptionStatus
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.roundToCents
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/* -------------------------------------------------------------------------- */
/* Numbers                                                                    */
/* -------------------------------------------------------------------------- */

// How recent news has to be to be worth an alert.
private const val PRICE_NEWS_DAYS = 90
private const val TRIAL_NEWS_DAYS = 60

// A "keep" answer is trusted for about six months, then the app asks again.
private const val KEEP_ASK_AGAIN_DAYS = 180

// A mark on a subscription that no longer appears in the data: after this many days without a charge
// it counts as stopped. A bit more than one monthly cycle, to allow for late posting.
private const val MISSING_COUNTS_AS_STOPPED_AFTER_DAYS = 35

// A later charge only counts as "it charged again" when it costs about what the subscription did
// (within 25% of the price saved with the mark). An $899 purchase at Apple is not the $10.99 plan.
private const val STILL_CHARGING_PRICE_TOLERANCE = 0.25

// Categories that are not a choice you make each month: rent and taxes are not "still using it?" questions.
private val CATEGORIES_NOT_A_CHOICE = listOf("Housing", "Fees & Taxes")

// How many charges a year each cadenceDays value in finance/Recurring.kt stands for.
private val CHARGES_PER_YEAR = mapOf(7 to 52, 14 to 26, 30 to 12, 365 to 1)

// When a cadence isn't in the table above, a month's worth is assumed.
private const val CHARGES_PER_YEAR_WHEN_UNKNOWN = 12

/* -------------------------------------------------------------------------- */
/* What the page shows                                                        */
/* -------------------------------------------------------------------------- */

/** The kinds of alert. `wireName` is the word the website uses for it. */
enum class SubscriptionAlertType(val wireName: String) {
    PRICE_UP("price-up"),
    TRIAL_ENDED("trial-ended"),
    NEW("new"),
    STILL_CHARGING("still-charging"),
}

/**
 * One recurring charge, as the Subscription watch shows it.
 * (The website copies the recurring charge's fields into this; here they stay in `charge`.)
 *
 * paidSoFar   all it has charged in its current run, in dollars
 * mark        what you decided about it, or null when you haven't
 */
data class SubscriptionItem(
    val charge: RecurringCharge,
    val paidSoFar: Double,
    val mark: SubscriptionMark?,
) {
    val key: String get() = charge.key
    val merchant: String get() = charge.merchant
}

/** What the not-lapsed subscriptions add up to. */
data class SubscriptionTotals(
    val monthly: Double,
    val yearly: Double,
    val count: Int,
)

/**
 * Something worth telling you about. `message` is the sentence to show, word for word as the website says it.
 * `id` is what "Got it" remembers; `amount` is the charge the alert is about.
 */
data class SubscriptionAlert(
    val id: String,
    val type: SubscriptionAlertType,
    val merchant: String,
    val key: String,
    val date: LocalDate,
    val message: String,
    val amount: Double,
)

/**
 * A planned cancellation that has not stopped yet.
 * dataThrough is the last day the data is complete when it is quiet today but that can't be confirmed yet
 * (data may be missing), else null.
 */
data class CancellingSubscription(
    val key: String,
    val merchant: String,
    val nextDate: LocalDate?,
    val yearlyCost: Double,
    val mark: SubscriptionMark,
    val dataThrough: LocalDate?,
)

/** A planned cancellation that did stop charging, with the data known past the expected charge. */
data class CancelledSubscription(
    val key: String,
    val merchant: String,
    val yearlyCost: Double,
    val mark: SubscriptionMark,
)

/**
 * Everything Subscription watch shows.
 *
 * items         every recurring charge (findRecurring's, lapsed ones included), each with its paidSoFar and mark
 * totals        monthly and yearly cost and the count, over the items that have not lapsed
 * alerts        newest news first
 * toReview      items worth asking "still using it?" about, biggest yearly cost first
 * cancelling    planned cancellations that have not stopped yet
 * cancelled     planned cancellations that did stop charging
 * savedPerYear  what the cancelled ones used to cost in a year
 * lapsed        lapsed items you made no decision about ("Probably cancelled": never counted as savings)
 */
data class SubscriptionWatch(
    val items: List<SubscriptionItem>,
    val totals: SubscriptionTotals,
    val alerts: List<SubscriptionAlert>,
    val toReview: List<SubscriptionItem>,
    val cancelling: List<CancellingSubscription>,
    val cancelled: List<CancelledSubscription>,
    val savedPerYear: Double,
    val lapsed: List<SubscriptionItem>,
)

/* -------------------------------------------------------------------------- */
/* The main function                                                          */
/* -------------------------------------------------------------------------- */

/**
 * Everything Subscription watch shows.
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 * @param marks what you decided about each subscription, by merchant key (AppSettings.subscriptionMarks)
 * @param dismissed ids of alerts you have answered with "Got it" (AppSettings.dismissed)
 */
fun subscriptionWatch(
    database: Database,
    today: LocalDate,
    marks: Map<String, SubscriptionMark> = emptyMap(),
    dismissed: List<String> = emptyList(),
): SubscriptionWatch {
    // Housing set apart from spending is still a charge that comes back each month, so it stays in (as findRecurring does).
    val purchasesByMerchant = purchasesUpTo(database, today, includeHousing = true).groupBy { purchase -> merchantKey(purchase.transaction.merchant) }
    val trials = findTrials(database, purchasesByMerchant)

    // findRecurring leaves each trial charge out by itself, so a trial doesn't hide a subscription.
    val items = mutableListOf<SubscriptionItem>()
    for (charge in findRecurring(database, today)) {
        items.add(SubscriptionItem(charge, paidSoFar = paidSoFar(database, charge), mark = marks[charge.key]))
    }

    // sortedByDescending is stable, like the website's sort: alerts of the same day keep the order found.
    val alerts = findAlerts(items, trials, purchasesByMerchant, marks, today)
        .filter { alert -> alert.type == SubscriptionAlertType.STILL_CHARGING || alert.id !in dismissed }
        .sortedByDescending { alert -> alert.date }

    val stopped = splitCancelling(items, purchasesByMerchant, marks, today, knownThrough = lastCompleteDay(database, today))

    val notLapsed = items.filter { item -> !item.charge.isLapsed }
    var monthly = 0.0
    var yearly = 0.0
    for (item in notLapsed) {
        monthly += item.charge.monthlyCost
        yearly += item.charge.yearlyCost
    }

    var savedPerYear = 0.0
    for (entry in stopped.cancelled) savedPerYear += entry.yearlyCost

    return SubscriptionWatch(
        items = items,
        totals = SubscriptionTotals(monthly = roundToCents(monthly), yearly = roundToCents(yearly), count = notLapsed.size),
        alerts = alerts,
        toReview = itemsToReview(items, today),
        cancelling = stopped.cancelling,
        cancelled = stopped.cancelled,
        savedPerYear = roundToCents(savedPerYear),
        lapsed = items.filter { item -> item.charge.isLapsed && item.mark == null },
    )
}

/** How many alerts there are, for a badge or a summary: subscriptionAlertCount(watch) → 2. */
fun subscriptionAlertCount(watch: SubscriptionWatch): Int {
    return watch.alerts.size
}

/* -------------------------------------------------------------------------- */
/* Trials                                                                     */
/* -------------------------------------------------------------------------- */

/** A merchant whose first purchase looks like a trial. */
private data class Trial(
    val key: String,
    val merchant: String,
    val trialDate: LocalDate,
    val trialAmount: Double,
    val fullDate: LocalDate,
    val fullAmount: Double,
)

/**
 * Merchants whose first purchase looks like a trial (finance/Recurring.kt decides, see introChargeIn).
 * "FitTrack Plus": $0.99 on Sep 28, then $11.99 on Oct 12 → one trial.
 * The merchant's purchases come in oldest first (as purchasesUpTo gives them).
 */
private fun findTrials(database: Database, purchasesByMerchant: Map<String, List<Purchase>>): List<Trial> {
    val trials = mutableListOf<Trial>()

    for ((key, charges) in purchasesByMerchant) {
        val intro = introChargeIn(charges, database) ?: continue

        // introChargeIn only finds a trial when there is a second charge.
        val second = charges[1]
        trials.add(
            Trial(
                key = key,
                merchant = second.transaction.merchant,
                trialDate = intro.transaction.date,
                trialAmount = intro.amount,
                fullDate = second.transaction.date,
                fullAmount = second.amount,
            ),
        )
    }

    return trials
}

/* -------------------------------------------------------------------------- */
/* Alerts                                                                     */
/* -------------------------------------------------------------------------- */

/** All four kinds of alert, before dismissed ones are taken out and before they are sorted. */
private fun findAlerts(
    items: List<SubscriptionItem>,
    trials: List<Trial>,
    purchasesByMerchant: Map<String, List<Purchase>>,
    marks: Map<String, SubscriptionMark>,
    today: LocalDate,
): List<SubscriptionAlert> {
    val alerts = mutableListOf<SubscriptionAlert>()
    val trialKeys = trials.map { trial -> trial.key }.toSet()

    for (item in items) {
        val charge = item.charge
        if (charge.isLapsed) continue

        val priceChange = charge.priceChange
        if (priceChange != null && priceChange.percent > 0 && priceChange.date >= today.minusDays(PRICE_NEWS_DAYS.toLong())) {
            alerts.add(priceUpAlert(charge, priceChange))
        } else if (charge.isNew && priceChange == null && charge.key !in trialKeys) {
            alerts.add(newAlert(charge))
        }
    }

    for (trial in trials) {
        if (trial.fullDate >= today.minusDays(TRIAL_NEWS_DAYS.toLong())) alerts.add(trialEndedAlert(trial))
    }

    for ((key, mark) in marks) {
        if (mark.status != SubscriptionStatus.CANCELLING) continue
        val chargeAfterwards = chargesAfterMark(purchasesByMerchant[key], mark).firstOrNull()
        if (chargeAfterwards != null) alerts.add(stillChargingAlert(key, mark, chargeAfterwards))
    }

    return alerts
}

/** "StreamBox went from $12.99 to $14.99 on Oct 5. That’s about $24.00 more a year." */
private fun priceUpAlert(item: RecurringCharge, priceChange: PriceChange): SubscriptionAlert {
    val chargesPerYear = CHARGES_PER_YEAR[item.cadenceDays] ?: CHARGES_PER_YEAR_WHEN_UNKNOWN
    // The yearly cost at the new price minus the old.
    val moreEachYear = roundToCents(item.yearlyCost - priceChange.from * chargesPerYear)
    return SubscriptionAlert(
        id = "sub:price:${safeKey(item.key)}:${numberText(priceChange.to)}",
        type = SubscriptionAlertType.PRICE_UP,
        merchant = item.merchant,
        key = item.key,
        date = priceChange.date,
        message = "${item.merchant} went from ${formatMoney(priceChange.from)} to ${formatMoney(priceChange.to)} on ${formatShortDate(priceChange.date)}. " +
            "That’s about ${formatMoney(moreEachYear)} more a year.",
        amount = priceChange.to,
    )
}

/** "FitTrack Plus charged $0.99 on Sep 28, then $11.99 on Oct 12. That looks like a trial turning into a subscription." */
private fun trialEndedAlert(trial: Trial): SubscriptionAlert {
    return SubscriptionAlert(
        id = "sub:trial:${safeKey(trial.key)}:${trial.fullDate}",
        type = SubscriptionAlertType.TRIAL_ENDED,
        merchant = trial.merchant,
        key = trial.key,
        date = trial.fullDate,
        message = "${trial.merchant} charged ${formatMoney(trial.trialAmount)} on ${formatShortDate(trial.trialDate)}, " +
            "then ${formatMoney(trial.fullAmount)} on ${formatShortDate(trial.fullDate)}. " +
            "That looks like a trial turning into a subscription.",
        amount = trial.fullAmount,
    )
}

/** "Cloud Storage started on Sep 8. It costs $2.99 a month, about $35.88 a year. Did you mean to sign up?" */
private fun newAlert(item: RecurringCharge): SubscriptionAlert {
    val perCharge = "${formatMoney(item.latestAmount)} ${cadencePhrase(item.cadence)}"
    val aboutPerYear = if (item.cadence == "yearly") "" else ", about ${formatMoney(item.yearlyCost)} a year"
    return SubscriptionAlert(
        id = "sub:new:${safeKey(item.key)}:${item.firstDate}",
        type = SubscriptionAlertType.NEW,
        merchant = item.merchant,
        key = item.key,
        date = item.firstDate,
        message = "${item.merchant} started on ${formatShortDate(item.firstDate)}. It costs $perCharge$aboutPerYear. Did you mean to sign up?",
        amount = item.latestAmount,
    )
}

/** "You planned to cancel StreamBox on Oct 1, but it charged $14.99 on Oct 5." */
private fun stillChargingAlert(key: String, mark: SubscriptionMark, charge: Purchase): SubscriptionAlert {
    val merchant = firstNotEmpty(charge.transaction.merchant, mark.merchant, key)
    return SubscriptionAlert(
        id = "sub:still:${safeKey(key)}:${charge.transaction.date}",
        type = SubscriptionAlertType.STILL_CHARGING,
        merchant = merchant,
        key = key,
        date = charge.transaction.date,
        message = "You planned to cancel $merchant on ${dayText(mark.at)}, " +
            "but it charged ${formatMoney(charge.amount)} on ${formatShortDate(charge.transaction.date)}.",
        amount = charge.amount,
    )
}

/** "monthly" → "a month", "every 2 weeks" → "every 2 weeks". */
private fun cadencePhrase(cadence: String): String {
    val phrases = mapOf("weekly" to "a week", "monthly" to "a month", "yearly" to "a year")
    return phrases[cadence] ?: cadence
}

/** A merchant key is part of an alert id, and ids use "|" to join an id to what it covers, so none may appear in one. */
private fun safeKey(key: String): String {
    return key.replace('|', '/')
}

/**
 * A price as the website writes a number into text: 14.99 → "14.99" and 15.0 → "15" (Kotlin would say "15.0").
 * Alert ids contain it, and the app remembers a dismissed alert by its id, so it must be the same text.
 */
private fun numberText(value: Double): String {
    return BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
}

/** The first of the pieces that isn't empty (the website's `a || b || c`). */
private fun firstNotEmpty(first: String, second: String, third: String): String {
    if (first.isNotEmpty()) return first
    if (second.isNotEmpty()) return second
    return third
}

/** A day kept as text in a mark ("2026-10-01") as "Oct 1"; text that isn't a day is shown as it is. */
private fun dayText(day: String): String {
    val date = parseDateOrNull(day) ?: return day
    return formatShortDate(date)
}

/* -------------------------------------------------------------------------- */
/* Still using it?                                                            */
/* -------------------------------------------------------------------------- */

/**
 * The subscriptions to ask about: still charging, and either never answered or answered "keep" more than
 * KEEP_ASK_AGAIN_DAYS ago. Rent and taxes are not a choice, so they are left out. Biggest yearly cost first.
 */
private fun itemsToReview(items: List<SubscriptionItem>, today: LocalDate): List<SubscriptionItem> {
    val toAsk = mutableListOf<SubscriptionItem>()
    for (item in items) {
        if (item.charge.isLapsed) continue
        if (item.charge.category in CATEGORIES_NOT_A_CHOICE) continue

        val mark = item.mark
        if (mark != null) {
            val daysSinceAnswer = daysBetweenTexts(mark.at, today)
            val isOldKeep = mark.status == SubscriptionStatus.KEEP && daysSinceAnswer != null && daysSinceAnswer > KEEP_ASK_AGAIN_DAYS
            if (!isOldKeep) continue
        }
        toAsk.add(item)
    }
    // sortedByDescending is stable, like the website's sort.
    return toAsk.sortedByDescending { item -> item.charge.yearlyCost }
}

/* -------------------------------------------------------------------------- */
/* Planning to cancel                                                         */
/* -------------------------------------------------------------------------- */

/** The two lists splitCancelling makes. */
private class SplitCancelling(
    val cancelling: List<CancellingSubscription>,
    val cancelled: List<CancelledSubscription>,
)

/**
 * Splits the "cancelling" marks that have no charge since the day you decided into:
 *   cancelling  not stopped yet: still on the schedule, or too soon to tell
 *   cancelled   stopped: the expected charge is overdue, or the item is gone from the data and the mark is
 *               old enough, and the data is known to be complete past that point
 * Card purchases only arrive through uploaded screenshots, so "no charge" can mean "no data yet". Savings
 * are only claimed once the data is known (`knownThrough`, finance/Streaks.kt lastCompleteDay) past the
 * expected charge plus the lapse grace. A mark whose merchant has vanished from the data is handled by the
 * second rule, never an error.
 */
private fun splitCancelling(
    items: List<SubscriptionItem>,
    purchasesByMerchant: Map<String, List<Purchase>>,
    marks: Map<String, SubscriptionMark>,
    today: LocalDate,
    knownThrough: LocalDate,
): SplitCancelling {
    val cancelling = mutableListOf<CancellingSubscription>()
    val cancelled = mutableListOf<CancelledSubscription>()
    val itemsByKey = LinkedHashMap<String, SubscriptionItem>()
    for (item in items) itemsByKey[item.key] = item

    for ((key, mark) in marks) {
        if (mark.status != SubscriptionStatus.CANCELLING) continue
        if (chargesAfterMark(purchasesByMerchant[key], mark).isNotEmpty()) continue // it charged again: see the alert

        val item = itemsByKey[key]?.charge
        val merchant = firstNotEmpty(item?.merchant.orEmpty(), mark.merchant, key)
        val markedYearlyCost = if (mark.yearlyCost.isFinite()) mark.yearlyCost else 0.0

        val daysSinceMarkAtKnownDay = daysBetweenTexts(mark.at, knownThrough)
        val hasStopped = if (item != null) {
            isLapsedAsOf(item, knownThrough)
        } else {
            daysSinceMarkAtKnownDay != null && daysSinceMarkAtKnownDay > MISSING_COUNTS_AS_STOPPED_AFTER_DAYS
        }

        if (hasStopped) {
            // A marked cost of 0 means "unknown", so then the item's own cost is used.
            val yearlyCost = if (markedYearlyCost != 0.0) markedYearlyCost else (item?.yearlyCost ?: 0.0)
            cancelled.add(CancelledSubscription(key = key, merchant = merchant, yearlyCost = yearlyCost, mark = mark))
        } else {
            // Quiet by today's date but not provable yet: remember how far the data goes, so the page can say so.
            val daysSinceMarkAtToday = daysBetweenTexts(mark.at, today)
            val looksStoppedToday = if (item != null) {
                item.isLapsed
            } else {
                daysSinceMarkAtToday != null && daysSinceMarkAtToday > MISSING_COUNTS_AS_STOPPED_AFTER_DAYS
            }
            cancelling.add(
                CancellingSubscription(
                    key = key,
                    merchant = merchant,
                    nextDate = item?.nextDate,
                    yearlyCost = item?.yearlyCost ?: markedYearlyCost,
                    mark = mark,
                    dataThrough = if (looksStoppedToday) knownThrough else null,
                ),
            )
        }
    }

    return SplitCancelling(cancelling, cancelled)
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The purchases (oldest first) that count as "it charged again" after a plan to cancel: dated after the
 * mark, and within STILL_CHARGING_PRICE_TOLERANCE of the price saved with it. A mark with no price (an
 * older one) counts any later purchase. No purchases at all gives none.
 *
 * The mark's day is kept as text, so the purchase's day is compared with it as "YYYY-MM-DD" text,
 * exactly as the website does.
 */
private fun chargesAfterMark(charges: List<Purchase>?, mark: SubscriptionMark): List<Purchase> {
    val price = if (mark.price.isFinite()) mark.price else 0.0
    val after = mutableListOf<Purchase>()
    for (charge in charges.orEmpty()) {
        if (charge.transaction.date.toString() <= mark.at) continue
        if (price <= 0 || abs(charge.amount - price) <= price * STILL_CHARGING_PRICE_TOLERANCE) after.add(charge)
    }
    return after
}

/** Everything an item has charged in its current run, in dollars (housing set apart from spending included). */
private fun paidSoFar(database: Database, item: RecurringCharge): Double {
    var total = 0.0
    for (id in item.transactionIds) {
        val transaction = database.transactionsById[id] ?: continue
        total += spendingIn(transaction) + housingIn(transaction)
    }
    return roundToCents(total)
}

/**
 * Whole days from a day kept as text in a mark to a calendar day, or null when the text isn't a day
 * (the website's arithmetic gives "not a number" then, and every comparison with it is false).
 */
private fun daysBetweenTexts(fromDay: String, toDay: LocalDate): Int? {
    val from = parseDateOrNull(fromDay) ?: return null
    return ChronoUnit.DAYS.between(from, toDay).toInt()
}
