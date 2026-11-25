// JavaScript's number.toFixed(digits), for the few places the website writes a number that way.
// It rounds the number's exact binary value, so 0.15 (really 0.1499999…) becomes "0.1", where Kotlin's
// "%.1f" would say "0.2". Using this keeps the app's text the same as the website's.

package me.parjanya.fintrack.core.format

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The same text as JavaScript's value.toFixed(digits) for ordinary numbers.
 *
 *   javascriptToFixed(0.15, 1) → "0.1"
 *   javascriptToFixed(2.35, 1) → "2.4"
 *   javascriptToFixed(3.0, 1)  → "3.0"
 */
fun javascriptToFixed(value: Double, digits: Int): String {
    // BigDecimal(double) takes the exact binary value (not the shortest decimal), as toFixed does.
    return BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).toPlainString()
}
