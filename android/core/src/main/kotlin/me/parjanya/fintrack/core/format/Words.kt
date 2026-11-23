// Small helpers for words. The same as the last part of public/js/core/format.js.

package me.parjanya.fintrack.core.format

private val NOT_A_LETTER_OR_DIGIT = Regex("[^A-Za-z0-9 ]")
private val SPACES = Regex("\\s+")

/** "Mama Z's" → "MZ". The little round badge at the start of every transaction row. */
fun merchantInitials(merchantName: String): String {
    val words = merchantName.replace(NOT_A_LETTER_OR_DIGIT, " ").trim().split(SPACES).filter { word -> word.isNotEmpty() }
    val letters = words.take(2).joinToString("") { word -> word.take(1) }
    return letters.ifEmpty { "•" }.uppercase()
}

/** pluralWord(1, "day") → "day", pluralWord(3, "day") → "days" */
fun pluralWord(count: Int, singular: String): String = if (count == 1) singular else "${singular}s"

/** countOf(3, "purchase") → "3 purchases" */
fun countOf(count: Int, singular: String): String = "$count ${pluralWord(count, singular)}"
