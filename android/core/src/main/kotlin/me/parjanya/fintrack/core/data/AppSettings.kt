// Your settings: budgets, the unusual-activity items you marked as fine, your saved searches, what you
// decided about each subscription, your own "what could that have been?" comparisons, and whether housing counts
// as regular spending.
// The same shape as public/js/data/settings.js reads and writes.
//
// Where they live: in Drive, in FinTrack/Database/app-settings.json, a file only the apps write
// (the nightly sync never touches it). That way a budget set on the website shows on the phone.
//
//   { "schema": 1, "updated": "<when>",
//     "budgets": { "total": 900, "categories": { "Dining Out": 150 } },
//     "dismissed": ["surge:2026-10:Entertainment"],
//     "savedSearches": [{ "name": "Rides", "query": "q=uber" }],
//     "subscriptionMarks": { "streambox": { "status": "keep", "at": "2026-10-16", "merchant": "StreamBox", "yearlyCost": 179.88 } },
//     "comparisons": [{ "name": "flights home", "price": 1100 }],
//     "housingIsRegular": false }      (missing or false: housing is set apart from regular spending)

package me.parjanya.fintrack.core.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import me.parjanya.fintrack.core.roundToCents

/** The most comparisons the list keeps. */
private const val MOST_COMPARISONS = 40

data class AppSettings(
    val budgets: Budgets = Budgets(),
    /** Ids of unusual-activity items marked as fine (see the dismissals code for their shape). */
    val dismissed: List<String> = emptyList(),
    val savedSearches: List<SavedSearch> = emptyList(),
    /** What you decided about each subscription, by merchant key (finance/Spending.kt, merchantKey). */
    val subscriptionMarks: Map<String, SubscriptionMark> = emptyMap(),
    /** Your own list of comparisons, or null when you haven't changed the built-in one. */
    val comparisons: List<Comparison>? = null,
    /**
     * True: count housing as regular spending. False or null (a file that never said): housing is set apart from it.
     * Null rather than false so a merge can tell "not said" from "off" (see mergeSettings); read it with [countsHousingAsRegular].
     */
    val housingIsRegular: Boolean? = null,
) {
    /** The setting as the screens use it: only a plain true counts housing as regular spending. */
    val countsHousingAsRegular: Boolean get() = housingIsRegular == true
}

data class Budgets(
    /** A budget for the whole month, or null when there isn't one. */
    val total: Double? = null,
    /** Budgets by category name. */
    val categories: Map<String, Double> = emptyMap(),
) {
    val isEmpty: Boolean get() = total == null && categories.isEmpty()
}

data class SavedSearch(
    val name: String,
    /** The filters, written the way the website's address bar writes them ("q=brew&cat=Food"). */
    val query: String,
)

enum class SubscriptionStatus(val wireName: String) {
    KEEP("keep"),
    CANCELLING("cancelling"),
}

data class SubscriptionMark(
    val status: SubscriptionStatus,
    /** The day you decided, "2026-10-16". */
    val at: String,
    val merchant: String,
    val yearlyCost: Double,
    /** One charge when you decided; 0 means unknown (an older mark). */
    val price: Double,
)

data class Comparison(
    val name: String,
    val price: Double,
)

/**
 * Whatever was found in app-settings.json (or nothing at all) as settings that are safe to use.
 * Anything malformed (an older app, a hand-edited file) is dropped piece by piece, never the whole file.
 */
fun cleanSettings(found: JsonElement?): AppSettings {
    if (found !is JsonObject) return AppSettings(housingIsRegular = false)
    return AppSettings(
        budgets = cleanBudgets(found["budgets"]),
        dismissed = (found["dismissed"] as? JsonArray).orEmpty().mapNotNull(::textOrNull),
        savedSearches = cleanSavedSearches(found["savedSearches"]),
        subscriptionMarks = cleanSubscriptionMarks(found["subscriptionMarks"]),
        comparisons = cleanComparisons(found["comparisons"]),
        // Anything but a plain true or false means "not said", so a merge can tell.
        housingIsRegular = (found["housingIsRegular"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull,
    )
}

/** A JSON string's text, or null when the element isn't a string. */
private fun textOrNull(element: JsonElement?): String? {
    val primitive = element as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content else null
}

/** A JSON number (or a string holding one, as JavaScript would accept), or null. */
private fun numberOrNull(element: JsonElement?): Double? {
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.doubleOrNull?.takeIf { it.isFinite() }
}

/** A budget amount as a positive number of dollars and cents, or null when it isn't one. */
private fun cleanBudgetAmount(element: JsonElement?): Double? {
    val amount = numberOrNull(element) ?: return null
    return if (amount > 0) roundToCents(amount) else null
}

private fun cleanBudgets(element: JsonElement?): Budgets {
    val budgets = element as? JsonObject ?: return Budgets()

    val categories = LinkedHashMap<String, Double>()
    for ((name, limit) in (budgets["categories"] as? JsonObject).orEmpty()) {
        val amount = cleanBudgetAmount(limit)
        if (amount != null) categories[name] = amount
    }
    return Budgets(total = cleanBudgetAmount(budgets["total"]), categories = categories)
}

private fun cleanSavedSearches(element: JsonElement?): List<SavedSearch> {
    val savedSearches = element as? JsonArray ?: return emptyList()
    return savedSearches.mapNotNull { saved ->
        val fields = saved as? JsonObject ?: return@mapNotNull null
        val name = textOrNull(fields["name"]) ?: return@mapNotNull null
        val query = textOrNull(fields["query"]) ?: return@mapNotNull null
        if (query.isEmpty()) null else SavedSearch(name, query)
    }
}

private fun cleanSubscriptionMarks(element: JsonElement?): Map<String, SubscriptionMark> {
    val marks = element as? JsonObject ?: return emptyMap()

    val cleaned = LinkedHashMap<String, SubscriptionMark>()
    for ((key, value) in marks) {
        val mark = value as? JsonObject ?: continue
        val statusName = textOrNull(mark["status"])
        val status = SubscriptionStatus.entries.firstOrNull { it.wireName == statusName } ?: continue
        val at = textOrNull(mark["at"]) ?: continue
        cleaned[key] = SubscriptionMark(
            status = status,
            at = at,
            merchant = textOrNull(mark["merchant"]) ?: key,
            yearlyCost = numberOrNull(mark["yearlyCost"]) ?: 0.0,
            price = numberOrNull(mark["price"]) ?: 0.0,
        )
    }
    return cleaned
}

/** Your list of comparisons, or null for the built-in one. Each needs a name and a price above zero. */
private fun cleanComparisons(element: JsonElement?): List<Comparison>? {
    val comparisons = element as? JsonArray ?: return null
    return comparisons
        .mapNotNull { item ->
            val fields = item as? JsonObject ?: return@mapNotNull null
            val name = textOrNull(fields["name"])?.trim().orEmpty()
            val price = numberOrNull(fields["price"]) ?: 0.0
            if (name.isEmpty() || price <= 0) null else Comparison(name, roundToCents(price))
        }
        .take(MOST_COMPARISONS)
}
