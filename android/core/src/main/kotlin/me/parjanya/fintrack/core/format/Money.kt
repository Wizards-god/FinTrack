// How money turns into the text you see on screen. The same as the money half of public/js/core/format.js.

package me.parjanya.fintrack.core.format

import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** A real minus sign. It lines up with the digits; a hyphen looks a little lost next to them. */
const val MINUS_SIGN = "−"

/** Below half a cent an amount is floating-point dust, and is shown as zero. */
private const val HALF_A_CENT = 0.005

private val US_SYMBOLS = DecimalFormatSymbols(Locale.US)

// DecimalFormat isn't safe to share between threads, so each formatting call makes its own.
private fun dollarsAndCents() = DecimalFormat("#,##0.00", US_SYMBOLS).apply { roundingMode = RoundingMode.HALF_UP }
private fun wholeDollars() = DecimalFormat("#,##0", US_SYMBOLS).apply { roundingMode = RoundingMode.HALF_UP }

/** "$1,234.56" for a size with no sign. */
private fun dollars(size: Double): String = "$" + dollarsAndCents().format(size)

/** "$1,234.56", or "-$12.00" below zero. Floating-point dust like -0.004 shows as "$0.00" rather than "-$0.00". */
fun formatMoney(amount: Double): String {
    if (abs(amount) < HALF_A_CENT) return dollars(0.0)
    return if (amount < 0) "-" + dollars(-amount) else dollars(amount)
}

/** "+$12.00" or "−$12.00", for amounts where the direction matters. Zero gets no sign. */
fun formatSignedMoney(amount: Double): String {
    val sign = when {
        amount > 0 -> "+"
        amount < 0 -> MINUS_SIGN
        else -> ""
    }
    return sign + dollars(abs(amount))
}

/** A balance: like [formatSignedMoney], but positive numbers don't need a "+". */
fun formatBalance(amount: Double): String = formatSignedMoney(amount).replace("+", "")

/** Short labels for charts: "$0", "$250", "$1.2K", "$27K". Small odd amounts keep their cents ("$0.12"). */
fun formatCompactMoney(amount: Double): String {
    val sign = if (amount < 0) MINUS_SIGN else ""
    val size = abs(amount)

    if (size >= 1000) {
        val needsOneDecimal = size < 10000 && size % 1000 != 0.0
        val thousands = String.format(Locale.US, if (needsOneDecimal) "%.1f" else "%.0f", size / 1000)
        return "$sign$${thousands}K"
    }

    val hasCents = size > 0 && size < 10 && size.roundToLong().toDouble() != size
    if (hasCents) return sign + dollars(size)

    return sign + "$" + wholeDollars().format(size)
}

/** 1166.34 → "$1,166". For forecasts and other estimates, where cents would claim a precision the number doesn't have. */
fun formatWholeDollars(amount: Double): String {
    val text = "$" + wholeDollars().format(abs(amount))
    return if (amount < 0 && text != "$0") "-$text" else text
}

/** The two halves of an amount, so the big hero number can show its cents smaller. */
data class SplitMoney(
    /** "$1,234" (with a minus sign in front when the amount is below zero). */
    val whole: String,
    /** ".56" */
    val cents: String,
)

/** Splits "$1,234.56" into "$1,234" and ".56". */
fun splitMoney(amount: Double): SplitMoney {
    val text = dollars(abs(amount))
    val decimalPointIndex = text.lastIndexOf('.')
    return SplitMoney(
        whole = (if (amount < 0) MINUS_SIGN else "") + text.substring(0, decimalPointIndex),
        cents = text.substring(decimalPointIndex),
    )
}
