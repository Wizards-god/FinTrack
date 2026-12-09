// Subjects: what a question narrows the spending to (a category, a group of categories, some merchants, or a word
// in a note), how a few typed words are matched to one, and the "did you mean" suggestions for words that match nothing.
// The same as the "Finding the subject" part of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Part
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.isHousing
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.merchantKey

/**
 * A subject narrows the sums to some of the spending. Each has:
 *   kind      "category", "group", "merchant" or "text"
 *   chip      for the "understood" list:  "in Dining Out", "at Uber and Uber Eats", "mentioning ‘whey’"
 *   onPhrase  for a sentence:  "on Dining Out", "at Uber", "on purchases mentioning ‘whey’"
 *   short     on its own:  "Dining Out"
 *   categoryNames  (category, group) the categories it covers
 *   test(transaction, part) → true when this part of the transaction belongs to it
 */
sealed class AskSubject(
    val kind: String,
    val short: String,
    val chip: String,
    val onPhrase: String,
) {
    /** The categories this subject covers (none for a merchant or a word in a note). */
    open val categoryNames: Set<String> get() = emptySet()

    /** True when this part of the transaction belongs to the subject. */
    abstract fun test(transaction: Transaction, part: Part): Boolean
}

/** One category: "dining out". */
class CategorySubject(val name: String) : AskSubject(
    kind = "category", short = name, chip = "in $name", onPhrase = "on $name",
) {
    private val names = setOf(name)
    override val categoryNames: Set<String> get() = names
    override fun test(transaction: Transaction, part: Part): Boolean = part.category in names
}

/** A group of categories: "food". */
class GroupSubject(val group: CatalogGroup) : AskSubject(
    kind = "group", short = group.name, chip = "in the ${group.name} group", onPhrase = "on ${group.name}",
) {
    val name: String get() = group.name
    private val names = group.categoryNames.toSet()
    override val categoryNames: Set<String> get() = names
    override fun test(transaction: Transaction, part: Part): Boolean = part.category in names
}

/** One or more merchants: "uber". `typedWords` is what the person typed for them. */
class MerchantSubject(matchedMerchants: List<CatalogMerchant>, val typedWords: List<String>) : AskSubject(
    kind = "merchant",
    short = merchantNamesInWords(matchedMerchants.map { merchant -> merchant.name }),
    chip = "at ${merchantNamesInWords(matchedMerchants.map { merchant -> merchant.name })}",
    onPhrase = "at ${merchantNamesInWords(matchedMerchants.map { merchant -> merchant.name })}",
) {
    /** The merchant keys it covers (see merchantKey), in the order found. */
    val keys: Set<String> = matchedMerchants.map { merchant -> merchant.key }.toCollection(LinkedHashSet())
    val names: List<String> = matchedMerchants.map { merchant -> merchant.name }
    override fun test(transaction: Transaction, part: Part): Boolean = merchantKey(transaction.merchant) in keys
}

/** "Uber, Lyft and Via", or "Uber, Lyft, Via and 2 more" when there are many. */
private fun merchantNamesInWords(names: List<String>): String {
    if (names.size <= MOST_MERCHANT_NAMES_IN_A_CHIP) return joinWithAnd(names)
    return "${names.take(MOST_MERCHANT_NAMES_IN_A_CHIP).joinToString(", ")} and ${names.size - MOST_MERCHANT_NAMES_IN_A_CHIP} more"
}

/** Words in a note, in the bank's text, in the merchant's name or in a receipt: "whey". */
class TextSubject(words: List<String>) : AskSubject(
    kind = "text",
    short = quoted(words.joinToString(" ")),
    chip = "mentioning ${quoted(words.joinToString(" "))}",
    onPhrase = "on purchases mentioning ${quoted(words.joinToString(" "))}",
) {
    val phrase: String = words.joinToString(" ")
    private val wordsToFind = comparableWords(words)
    override fun test(transaction: Transaction, part: Part): Boolean {
        return containsWordRun(comparableWords(wordsOf(noteText(transaction))), wordsToFind)
    }
}

/** The words a person (or the bank) wrote on a transaction: merchant, bank text, note and receipt summary. */
internal fun noteText(transaction: Transaction): String {
    return listOf(transaction.merchant, transaction.bankText, transaction.note, transaction.receipt?.summary.orEmpty())
        .filter { text -> text.isNotEmpty() }
        .joinToString(" ")
}

/**
 * Finds what a few words refer to, in this order (the first that fits wins):
 *   1. a category name or a group name              "dining out", "food"
 *   2. a merchant with exactly that name            beats an everyday word: a café really called "Coffee"; it means that merchant alone
 *   3. an everyday word for a category              "eating out", "coffee", "rent"
 *   4. one half of a name like "Health & Fitness"   "fitness"
 *   5. merchants with those words in their name     "uber" finds Uber Eats when no merchant is called just Uber
 *   6. words in notes and bank text                 "whey"
 * `moneyIn = true` looks among the categories money comes in through instead (Family Support, Interest...).
 * Returns a subject, or null when nothing in the history matches.
 */
internal fun findSubject(words: List<String>, catalog: AskCatalog, database: Database, moneyIn: Boolean = false): AskSubject? {
    val wanted = comparableWords(words)
    if (wanted.isEmpty()) return null
    val wantedText = wanted.joinToString(" ")
    fun kindIsAllowed(kind: Kind): Boolean = if (moneyIn) kind == Kind.FAMILY || kind == Kind.INCOME else kind == Kind.SPEND

    // 1a. A group (Food, Shopping...). Checked before categories, so "shopping" means the whole group, which also holds the Shopping category.
    if (!moneyIn) {
        for (group in catalog.groups.values) {
            if (sameWords(comparableWords(group.words), wanted)) return GroupSubject(group)
        }
    }
    // 1b. A category.
    for (category in catalog.categories) {
        if (kindIsAllowed(category.kind) && sameWords(comparableWords(category.words), wanted)) return CategorySubject(category.name)
    }

    // 2. A merchant with exactly this name beats an everyday word (step 3), and means that merchant alone: "uber"
    //    is Uber, not also Uber Eats, so "uber vs uber eats" compares two separate sets of spending.
    val containing = if (moneyIn) emptyList() else catalog.merchants.filter { merchant -> containsWordRun(comparableWords(merchant.words), wanted) }
    val exactMerchants = containing.filter { merchant -> sameWords(comparableWords(merchant.words), wanted) }
    if (exactMerchants.isNotEmpty()) return MerchantSubject(exactMerchants, words)

    // 3. An everyday word.
    val aliasTarget = catalog.aliases[wantedText]
    if (aliasTarget != null) {
        val category = catalog.categories.firstOrNull { candidate -> candidate.name == aliasTarget }
        if (category != null && kindIsAllowed(category.kind)) return CategorySubject(aliasTarget)
    }

    // 4. Half of a name.
    val partTarget = catalog.partNames[wantedText]
    if (partTarget != null) {
        val category = catalog.categories.firstOrNull { candidate -> candidate.name == partTarget }
        if (category != null && kindIsAllowed(category.kind)) return CategorySubject(partTarget)
    }

    if (moneyIn) return null

    // 5. Merchants with these words in their names.
    if (containing.isNotEmpty()) return MerchantSubject(containing, words)

    // 6. Words in a note or bank text, on something that was spending.
    if (wantedText.length >= SHORTEST_WORD_TO_CORRECT) {
        val subject = TextSubject(words)
        val anySpendingMentions = database.transactions.any { transaction ->
            transaction.parts.any { part -> part.kind.isSpending || part.kind.isHousing } && subject.test(transaction, transaction.parts[0])
        }
        if (anySpendingMentions) return subject
    }

    return null
}

/** One name a person may have meant, and the words to put in the question in its place. */
internal data class Suggestion(
    /** What is shown: "Uber". */
    val display: String,
    /** What goes into the question instead of the typed words: the whole name, or just the word that was close. */
    val replacement: String,
)

/** A name that the typed words might be a misspelling of: what to show, how it reads as one text, and as pieces. */
private class Candidate(val display: String, val text: String, val pieces: List<String>)

/** How close a candidate is, and what replaces the typed words if it is chosen. */
private class CloseName(val distance: Int, val replacement: String)

/**
 * What the person may have meant by words that matched nothing: merchants, categories, groups and everyday
 * words that are a letter or two away. A suggestion only, never applied on its own.
 * didYouMean(["ubr"], catalog) → [Suggestion("Uber", "Uber")]
 */
internal fun didYouMean(words: List<String>, catalog: AskCatalog): List<Suggestion> {
    val typed = words.joinToString(" ")
    if (typed.length < SHORTEST_WORD_TO_CORRECT) return emptyList()
    val allowedDistance = if (typed.length <= 4) 1 else if (typed.length <= 8) 2 else 3

    val candidates = mutableListOf<Candidate>()
    for (merchant in catalog.merchants) candidates.add(Candidate(merchant.name, merchant.words.joinToString(" "), merchant.words))
    for (category in catalog.categories) {
        if (category.kind == Kind.SPEND) candidates.add(Candidate(category.name, category.words.joinToString(" "), category.words))
    }
    for (group in catalog.groups.values) candidates.add(Candidate(group.name, group.words.joinToString(" "), group.words))
    for (phrase in CATEGORY_ALIASES.keys) {
        if (comparableWords(wordsOf(phrase)).joinToString(" ") in catalog.aliases) candidates.add(Candidate(phrase, phrase, phrase.split(' ')))
    }

    // Two tiers. A name that is close as a whole beats one that only has a close word in it, so "ubr"
    // offers "Uber" and not also "Uber Eats". `replacement` is what goes into the question in place of the
    // typed words: the whole name, or just the word that was close ("shpo" → "shop" inside "top shpo").
    val closeAsAWhole = LinkedHashMap<String, CloseName>() // display name → how close
    val closeInAWord = LinkedHashMap<String, CloseName>()
    for (candidate in candidates) {
        val wholeDistance = editDistance(typed, candidate.text)
        if (wholeDistance <= allowedDistance && wholeDistance < typed.length) {
            closeAsAWhole[candidate.display] = CloseName(wholeDistance, candidate.display)
        }
        if (words.size != 1) continue
        // A name with no words in it (a merchant called "***") has no piece to compare with.
        if (candidate.pieces.isEmpty()) continue
        var bestPiece = candidate.pieces[0]
        var bestDistance = editDistance(typed, bestPiece)
        for (piece in candidate.pieces) {
            val distance = editDistance(typed, piece)
            if (distance < bestDistance) {
                bestPiece = piece
                bestDistance = distance
            }
        }
        if (bestDistance <= allowedDistance && bestDistance < typed.length) closeInAWord[candidate.display] = CloseName(bestDistance, bestPiece)
    }

    val chosen = if (closeAsAWhole.isNotEmpty()) closeAsAWhole else closeInAWord
    return chosen.entries
        .sortedWith { first, second ->
            if (first.value.distance != second.value.distance) first.value.distance.compareTo(second.value.distance)
            else compareLikeLocaleCompare(first.key, second.key)
        }
        .take(MOST_SUGGESTIONS)
        .map { entry -> Suggestion(entry.key, entry.value.replacement) }
}
