// What this person's data contains that a question could name: merchants, categories, groups of categories,
// everyday words for a category, and the names to set aside before a question is read.
// The same as the "What this person's data contains" and "Setting names aside" parts of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.finance.isHousing
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.merchantKey

/** Every place with spending, under the newest spelling of its name. */
data class CatalogMerchant(
    val key: String,
    val name: String,
    val words: List<String>,
)

data class CatalogCategory(
    val name: String,
    val kind: Kind,
    val group: String,
    val words: List<String>,
)

/** A group of spending categories (Food, Shopping...). */
data class CatalogGroup(
    val name: String,
    val categoryNames: List<String>,
    val words: List<String>,
)

/**
 * Everything a question could name, worked out once per database:
 *   merchants          every place with spending, newest spelling of its name
 *   categories         every category
 *   groups             the groups that hold spending categories, by name
 *   aliases            everyday words for a category (coffee → Coffee & Snacks), by the words joined with a space
 *   partNames          one half of a name like "Health & Fitness": "fitness" → that category
 *   protectedPhrases   names to set aside before reading the question (see protectNames), longest first
 *
 * The website keeps one of these per database in a cache; here the caller builds it once with [buildAskCatalog]
 * and passes it to every question about the same database.
 */
class AskCatalog(
    val merchants: List<CatalogMerchant>,
    val categories: List<CatalogCategory>,
    val groups: Map<String, CatalogGroup>,
    val aliases: Map<String, String>,
    val partNames: Map<String, String>,
    val protectedPhrases: List<String>,
)

/** Works out what this database contains that a question could name. This is catalogFor on the website. */
fun buildAskCatalog(database: Database): AskCatalog {
    // Merchants: every place that ever added to spending (a landlord's housing payments count: you can ask about
    // them by name). The newest transaction comes first, so its spelling wins.
    val merchants = LinkedHashMap<String, CatalogMerchant>()
    for (transaction in database.transactions) {
        if (transaction.parts.none { part -> part.kind.isSpending || part.kind.isHousing }) continue
        val key = merchantKey(transaction.merchant)
        if (key.isEmpty() || merchants.containsKey(key)) continue
        merchants[key] = CatalogMerchant(key, transaction.merchant, wordsOf(transaction.merchant))
    }

    val categories = database.categories.values.map { category ->
        CatalogCategory(category.name, category.kind, category.group.ifEmpty { "Other" }, wordsOf(category.name))
    }

    val groupNames = LinkedHashMap<String, MutableList<String>>()
    for (category in categories) {
        if (category.kind != Kind.SPEND) continue
        groupNames.getOrPut(category.group) { mutableListOf() }.add(category.name)
    }
    val groups = LinkedHashMap<String, CatalogGroup>()
    for ((name, categoryNames) in groupNames) groups[name] = CatalogGroup(name, categoryNames, wordsOf(name))

    val categoryNames = categories.map { category -> category.name }.toSet()
    val aliases = LinkedHashMap<String, String>()
    for ((phrase, categoryName) in CATEGORY_ALIASES) {
        if (categoryName in categoryNames) aliases[comparableWords(wordsOf(phrase)).joinToString(" ")] = categoryName
    }

    // "Health & Fitness" can also be asked about as "fitness"; but only when no other category claims that word.
    // A null owner means two categories (or the same one twice) claim it.
    val partOwners = LinkedHashMap<String, String?>()
    for (category in categories) {
        if (!category.name.contains('&')) continue
        for (part in category.name.split("&")) {
            val partKey = comparableWords(wordsOf(part)).joinToString(" ")
            if (partKey.isEmpty()) continue
            partOwners[partKey] = if (partOwners.containsKey(partKey)) null else category.name
        }
    }
    val partNames = LinkedHashMap<String, String>()
    for ((partKey, owner) in partOwners) {
        if (owner != null) partNames[partKey] = owner
    }

    return AskCatalog(
        merchants = merchants.values.toList(),
        categories = categories,
        groups = groups,
        aliases = aliases,
        partNames = partNames,
        protectedPhrases = phrasesToProtect(merchants.values.toList(), categories),
    )
}

/**
 * The names to set aside before reading a question (see protectNames), longest first:
 *   - every merchant's full name, and any run of two or more of its words that contains a question word
 *     ("march madness" inside "March Madness Pizza"), so typing part of the name still works;
 *   - categories whose name has "and" or a question word in it (Bills & Subscriptions).
 * A merchant with a single word that is also a question word ("Total") isn't set aside: it can't be told apart.
 */
private fun phrasesToProtect(merchants: List<CatalogMerchant>, categories: List<CatalogCategory>): List<String> {
    val phrases = LinkedHashSet<String>()

    fun addIfUsable(words: List<String>) {
        if (words.size == 1 && (words[0] in RESERVED_WORDS || words[0].length < 2)) return
        phrases.add(words.joinToString(" "))
    }

    for (merchant in merchants) {
        val words = merchant.words
        if (words.isEmpty()) continue
        addIfUsable(words)
        if (words.size > LONGEST_NAME_PHRASE_TO_PROTECT) continue
        for (start in words.indices) {
            for (end in start + 2..words.size) {
                val piece = words.subList(start, end)
                if (piece.any { word -> word in RESERVED_WORDS }) addIfUsable(piece)
            }
        }
    }

    for (category in categories) {
        // "One-time" is read as a question of its own (see detectIntent), so its name must stay in the text.
        if (category.kind == Kind.ONE_OFF) continue
        val hasAnd = "and" in category.words
        val hasQuestionWord = category.words.any { word -> word in RESERVED_WORDS }
        if (category.words.size > 1 && (hasAnd || hasQuestionWord)) addIfUsable(category.words)
    }

    // A stable sort, longest first: names of equal length keep the order they were added in.
    return phrases.sortedByDescending { phrase -> phrase.length }
}

/* -------------------------------------------------------------------------- */
/* Setting names aside                                                        */
/* -------------------------------------------------------------------------- */

/** The stand-in for a protected name inside the question: "zq0zq". Letters and digits, so no pattern splits it. */
internal fun placeholderFor(index: Int): String = "zq${index}zq"

internal val PLACEHOLDER_PATTERN = Regex("zq([0-9]+)zq")

/** The question with its known names swapped for placeholders, and the names that were swapped out. */
internal class ProtectedQuestion(
    val text: String,
    /** spans[0] is the name that "zq0zq" stands for. */
    val spans: List<String>,
)

/**
 * Swaps every known name in the question for a placeholder, so the later steps can't misread it:
 * "how much at may’s bakery" → "how much at zq0zq" (spans[0] is "mays bakery").
 */
internal fun protectNames(normalizedText: String, catalog: AskCatalog): ProtectedQuestion {
    val spans = mutableListOf<String>()
    var text = " $normalizedText "

    for (phrase in catalog.protectedPhrases) {
        // The name, optionally with a plural "s" ("campus burritos"), standing alone as whole words.
        val pattern = Regex("(?<![a-z0-9$])${escapeForPattern(phrase)}s?(?![a-z0-9$])")
        text = pattern.replace(text) { match ->
            spans.add(match.value)
            " ${placeholderFor(spans.size - 1)} "
        }
    }

    return ProtectedQuestion(text.replace(Regex(" +"), " ").trim(' '), spans)
}

/** A word of the question as the words it stands for: a placeholder turns back into the name it replaced. */
internal fun wordsBehind(word: String, spans: List<String>): List<String> {
    val match = PLACEHOLDER_PATTERN.matchEntire(word) ?: return listOf(word)
    // A made-up placeholder typed by the person ("zq99zq") stands for nothing.
    val index = match.groupValues[1].toLongOrNull() ?: return emptyList()
    if (index >= spans.size) return emptyList()
    return wordsOf(spans[index.toInt()])
}
