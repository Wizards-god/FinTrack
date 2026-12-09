// Rent and other housing payments that are coming, worked out from history alone (nothing to set up).
//
// They only matter while housing is set apart from regular spending (see Kinds.kt). Then the daily pace
// leaves rent out, so "how long it lasts" and the 30-day forecast add rent back as a dip on each due day.
// When housing counts as regular spending, rent is already inside the pace and there is nothing to add.
// The same as public/js/finance/rent.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.format.formatOrdinal
import java.time.LocalDate

// With no recurring Housing charge found, the newest Housing payment in this many days is taken as the rent
// (a bit over two months, so a payment that is a little late is still seen).
private const val LATEST_PAYMENT_WITHIN_DAYS = 62L

/**
 * One housing payment to expect (amount in positive dollars; cadence as in Recurring.kt; [dueDay] is the day of the
 * month a monthly or yearly one is due; [isGuess] is true for the fallback below, which findRecurring knows nothing about).
 */
data class HousingPayment(
    val merchant: String,
    val amount: Double,
    val cadence: String,
    val nextDate: LocalDate,
    val dueDay: Int,
    val isGuess: Boolean,
)

/**
 * The housing payments to expect.
 *
 * First choice is what findRecurring found in the Housing category: its next date, rhythm and latest amount.
 * One that has lapsed (stopped coming) is not expected. When the newest Housing payment of the last two months
 * belongs to none of those (say a first rent next to a weekly laundry card), it is assumed to repeat monthly on
 * the same day of the month, at the same amount, and is added. No Housing history gives none. Always none when
 * housing counts as regular spending. Pass [recurring] (findRecurring's list) when the caller has it already.
 */
fun housingPayments(
    database: Database,
    today: LocalDate,
    recurring: List<RecurringCharge> = findRecurring(database, today),
): List<HousingPayment> {
    if (database.housingIsRegular) return emptyList()

    val found = recurring.filter { item -> item.category == HOUSING_CATEGORY }
    val expected = found.filter { item -> !item.isLapsed }.map { item ->
        HousingPayment(
            merchant = item.merchant,
            amount = item.latestAmount,
            cadence = item.cadence,
            nextDate = item.nextDate,
            // A due day past a short month's end lands on its last day (Jan 31 → Feb 28), so the larger of the two days is the real one.
            dueDay = maxOf(item.lastDate.dayOfMonth, item.nextDate.dayOfMonth),
            isGuess = false,
        )
    }

    // A lapsed item still covers its payments: a rent that stopped must not be brought back as a guess.
    fun isCovered(transaction: Transaction): Boolean {
        return found.any { item -> transaction.id in item.transactionIds || item.key == merchantKey(transaction.merchant) }
    }
    val latest = latestHousingPayment(database, today, ::isCovered) ?: return expected

    val dueDay = latest.date.dayOfMonth
    var nextDate = latest.date
    var step = 1
    while (nextDate <= today) {
        nextDate = addCalendarMonths(latest.date, step, dueDay)
        step++
    }
    return expected + HousingPayment(latest.merchant, latest.amount, "monthly", nextDate, dueDay, isGuess = true)
}

private class LatestHousingPayment(val date: LocalDate, val merchant: String, val amount: Double)

/**
 * The newest Housing payment (a charge, not a refund) within [LATEST_PAYMENT_WITHIN_DAYS] before `today`, or null.
 * Payments that `isCovered` says findRecurring already accounts for are passed over, and so are splits: a part of a
 * purchase that went partly to something else (a mover's bill) is not a rent.
 */
private fun latestHousingPayment(database: Database, today: LocalDate, isCovered: (Transaction) -> Boolean): LatestHousingPayment? {
    val oldestDay = today.minusDays(LATEST_PAYMENT_WITHIN_DAYS)
    // database.transactions is newest first, so the first match is the newest.
    for (transaction in database.transactions) {
        if (transaction.date > today || transaction.date < oldestDay || transaction.status == TransactionStatus.REVERSED || isCovered(transaction)) continue
        if (!transaction.parts.all { part -> part.kind.isHousing }) continue
        val amount = housingIn(transaction)
        if (amount > 0) return LatestHousingPayment(transaction.date, transaction.merchant, amount)
    }
    return null
}

/**
 * The days one payment lands on from tomorrow through `lastDay`, soonest first. A first date that has already passed
 * (a payment that is late but not lapsed) is placed tomorrow, the cautious guess for money going out.
 */
fun housingPaymentDates(payment: HousingPayment, today: LocalDate, lastDay: LocalDate): List<LocalDate> {
    val tomorrow = today.plusDays(1)
    val dates = mutableListOf<LocalDate>()
    for (step in 0 until 400) { // the cap only guards against a cadence we don't know
        val date = paymentDate(payment, step)
        if (date > lastDay) break
        if (date >= tomorrow) {
            if (date != dates.lastOrNull()) dates.add(date) // a late weekly payment moved to tomorrow must not land twice
        } else if (step == 0) {
            dates.add(tomorrow)
        }
        if (payment.cadence == "yearly" && dates.isNotEmpty()) break
    }
    return dates
}

/** The `step`-th date of a payment after its next one (step 0 is its next date). */
private fun paymentDate(payment: HousingPayment, step: Int): LocalDate = when (payment.cadence) {
    "weekly" -> payment.nextDate.plusDays(7L * step)
    "every 2 weeks" -> payment.nextDate.plusDays(14L * step)
    "monthly" -> addCalendarMonths(payment.nextDate, step, payment.dueDay)
    else -> addCalendarMonths(payment.nextDate, 12 * step, payment.dueDay) // yearly
}

/**
 * Says what was counted, in plain words: "rent of $1,200.00 on the 1st of each month". Several payments, or ones
 * that aren't monthly, read "housing payments of $6.00 every week and …". [formatAmount] turns dollars into text,
 * so a screen can mark each amount for "Hide amounts".
 */
fun describeHousingPayments(payments: List<HousingPayment>, formatAmount: (Double) -> String): String {
    val isOneMonthlyRent = payments.size == 1 && payments[0].cadence == "monthly"
    val parts = payments.joinToString(" and ") { payment -> "${formatAmount(payment.amount)} ${whenText(payment)}" }
    return "${if (isOneMonthlyRent) "rent" else "housing payments"} of $parts"
}

private fun whenText(payment: HousingPayment): String = when (payment.cadence) {
    "monthly" -> "on the ${formatOrdinal(payment.dueDay)} of each month"
    "weekly" -> "every week"
    "every 2 weeks" -> "every 2 weeks"
    else -> "once a year"
}
