// Tiny number helpers used all over the app. The same as public/js/core/math.js.

package me.parjanya.fintrack.core

/** Money math in floating point leaves crumbs (0.1 + 0.2 = 0.30000000000000004). Round them off. */
fun roundToCents(amount: Double): Double {
    // Math.round rounds halves up, exactly like JavaScript's, so both apps agree to the cent.
    return Math.round(amount * 100.0) / 100.0
}

/** The middle value: the median of 4, 9, 3 is 4. With an even count it's the average of the middle two; with none, 0. */
fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}
