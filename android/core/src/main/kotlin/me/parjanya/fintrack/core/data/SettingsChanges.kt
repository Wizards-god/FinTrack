// Changing your settings (budgets, items marked as fine, saved searches, subscription decisions,
// comparisons, whether housing counts as regular spending), and writing them back to app-settings.json. The same as public/js/data/settings.js.
//
// Every change is a small record ({ type: "set-budgets", … }). It's kept on the phone first and shown
// at once; when FinTrack may save, the queue is replayed onto a fresh copy of the file from Drive and
// uploaded. Because changes are records rather than whole copies of the settings, the website and the
// phone changing different things never undo each other.

package me.parjanya.fintrack.core.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The settings file's format version. */
const val SETTINGS_SCHEMA_VERSION = 1

/** The value of a settings file's { fintrack: … } property in Drive. */
const val SETTINGS_FILE_KIND = "settings"

/** Dismissed items pile up as months go by; the newest 2,000 is far more than the unusual-activity window shows. */
private const val MOST_DISMISSED_REMEMBERED = 2000
private const val MOST_SAVED_SEARCHES = 50

/** The fields the settings file's own format uses; any other field in the file is written back untouched. */
private val KNOWN_SETTINGS_FIELDS =
    setOf("schema", "updated", "budgets", "dismissed", "savedSearches", "subscriptionMarks", "comparisons", "housingIsRegular")

/**
 * One change to the settings, as the JSON record the website queues:
 *   { type: "set-budgets", budgets }          replaces all budgets
 *   { type: "dismiss", entries: [...] }       marks items as fine (newest last)
 *   { type: "restore", id }                   shows a dismissed item again
 *   { type: "save-search", name, query }      saves a search, replacing one with the same query or name
 *   { type: "delete-search", name | index }   deletes a saved search
 *   { type: "mark-subscription", key, mark }  remembers a decision about a subscription; mark null forgets it
 *   { type: "set-comparisons", comparisons }  replaces your comparisons; null goes back to the built-in list
 *   { type: "set-housing-regular", value }    true: count housing as regular spending; false: set it apart
 * Kept as JSON so a change from a newer app version survives the queue untouched.
 */
typealias SettingsChange = JsonObject

/* Making the changes the app sends. */

fun setBudgetsChange(budgets: Budgets): SettingsChange = buildJsonObject {
    put("type", "set-budgets")
    put("budgets", budgetsToJson(budgets))
}

fun dismissChange(entries: List<String>): SettingsChange = buildJsonObject {
    put("type", "dismiss")
    put("entries", buildJsonArray { entries.forEach { entry -> add(JsonPrimitive(entry)) } })
}

fun restoreChange(id: String): SettingsChange = buildJsonObject {
    put("type", "restore")
    put("id", id)
}

/** A decision about a subscription; [mark] null forgets it. */
fun markSubscriptionChange(key: String, mark: SubscriptionMark?): SettingsChange = buildJsonObject {
    put("type", "mark-subscription")
    put("key", key)
    put("mark", if (mark == null) JsonNull else subscriptionMarkToJson(mark))
}

fun saveSearchChange(name: String, query: String): SettingsChange = buildJsonObject {
    put("type", "save-search")
    put("name", name)
    put("query", query)
}

fun deleteSearchChange(name: String): SettingsChange = buildJsonObject {
    put("type", "delete-search")
    put("name", name)
}

/** Replaces your list for "What could that have been?"; null goes back to the built-in list. */
fun setComparisonsChange(comparisons: List<Comparison>?): SettingsChange = buildJsonObject {
    put("type", "set-comparisons")
    if (comparisons == null) {
        put("comparisons", JsonNull)
    } else {
        put("comparisons", buildJsonArray {
            comparisons.forEach { comparison ->
                add(buildJsonObject {
                    put("name", comparison.name)
                    put("price", comparison.price)
                })
            }
        })
    }
}

/** The Accounts switch "Count housing as regular spending". */
fun setHousingRegularChange(value: Boolean): SettingsChange = buildJsonObject {
    put("type", "set-housing-regular")
    put("value", value)
}

/* -------------------------------------------------------------------------- */
/* Applying changes                                                           */
/* -------------------------------------------------------------------------- */

// Dismissed entries are an item's id ("surge:2026-10:Entertainment") and, for each purchase it covered,
// that id and the purchase's id joined by "|". Restoring an item removes both kinds.
private const val COVERS = "|"

/**
 * Applies one change to some settings and answers the new settings. Replaying a change twice gives the
 * same result as once, because a change can be replayed onto a newer copy of the settings from Drive.
 * A change of a kind this version doesn't know leaves the settings as they are.
 */
fun applySettingsChange(settings: AppSettings, change: SettingsChange): AppSettings {
    return when (textOf(change["type"])) {
        "set-budgets" -> settings.copy(budgets = cleanSettings(buildJsonObject { put("budgets", change["budgets"] ?: JsonNull) }).budgets)

        "dismiss" -> {
            val entries = (change["entries"] as? JsonArray).orEmpty().mapNotNull(::textOf)
            val kept = settings.dismissed.filter { entry -> entry !in entries }
            settings.copy(dismissed = (kept + entries).takeLast(MOST_DISMISSED_REMEMBERED))
        }

        "restore" -> {
            val id = textOf(change["id"]).orEmpty()
            settings.copy(dismissed = settings.dismissed.filter { entry -> entry != id && !entry.startsWith("$id$COVERS") })
        }

        "save-search" -> {
            val name = textOf(change["name"]).orEmpty()
            val query = textOf(change["query"]).orEmpty()
            if (name.isEmpty() || query.isEmpty()) {
                settings
            } else {
                val others = settings.savedSearches.filter { saved -> saved.query != query && saved.name.lowercase() != name.lowercase() }
                settings.copy(savedSearches = (others + SavedSearch(name, query)).takeLast(MOST_SAVED_SEARCHES))
            }
        }

        "delete-search" -> {
            val name = textOf(change["name"])
            val remaining = if (name != null) {
                settings.savedSearches.filter { saved -> saved.name != name }
            } else {
                val index = (change["index"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                settings.savedSearches.filterIndexed { position, _ -> index == null || position.toDouble() != index }
            }
            settings.copy(savedSearches = remaining)
        }

        "mark-subscription" -> {
            val key = textOf(change["key"]).orEmpty()
            if (key.isEmpty()) {
                settings
            } else {
                val marks = LinkedHashMap(settings.subscriptionMarks.mapValues { (_, mark) -> subscriptionMarkToJson(mark) as JsonElement })
                marks.remove(key)
                val mark = change["mark"]
                if (mark != null && mark !is JsonNull && !(mark is JsonPrimitive && mark.content == "false")) marks[key] = mark
                settings.copy(subscriptionMarks = cleanSettings(buildJsonObject { put("subscriptionMarks", JsonObject(marks)) }).subscriptionMarks)
            }
        }

        "set-comparisons" -> settings.copy(comparisons = cleanSettings(buildJsonObject { put("comparisons", change["comparisons"] ?: JsonNull) }).comparisons)

        // Only a plain true counts housing as regular spending, as on the website.
        "set-housing-regular" -> {
            val value = change["value"] as? JsonPrimitive
            settings.copy(housingIsRegular = value != null && !value.isString && value.content == "true")
        }

        else -> settings
    }
}

/** Replays a list of changes, oldest first, onto some settings. */
fun applySettingsChanges(settings: AppSettings, changes: List<SettingsChange>): AppSettings {
    var result = settings
    for (change in changes) result = applySettingsChange(result, change)
    return result
}

/**
 * Combines two copies of the settings file (when a failed upload left two in Drive). The newer one wins
 * for budgets, comparisons and the housing switch (a copy written before the switch existed doesn't have it, so the
 * older value stays); dismissed items, saved searches and subscription decisions from both are kept.
 */
fun mergeSettings(older: AppSettings, newer: AppSettings): AppSettings {
    val keptFromOlder = older.savedSearches.filter { saved ->
        newer.savedSearches.none { other -> other.name == saved.name || other.query == saved.query }
    }
    return AppSettings(
        budgets = newer.budgets,
        dismissed = older.dismissed.filter { entry -> entry !in newer.dismissed } + newer.dismissed,
        savedSearches = keptFromOlder + newer.savedSearches,
        subscriptionMarks = LinkedHashMap(older.subscriptionMarks).apply { putAll(newer.subscriptionMarks) },
        comparisons = newer.comparisons ?: older.comparisons,
        housingIsRegular = newer.housingIsRegular ?: older.housingIsRegular,
    )
}

/* -------------------------------------------------------------------------- */
/* Writing the file                                                           */
/* -------------------------------------------------------------------------- */

/** The fields of a settings file this version doesn't know, to write back untouched. */
fun extraSettingsFields(found: JsonElement?): Map<String, JsonElement> {
    val fields = found as? JsonObject ?: return emptyMap()
    return fields.filterKeys { key -> key !in KNOWN_SETTINGS_FIELDS }
}

/**
 * The settings as app-settings.json holds them:
 *   { …extra fields, schema, updated, budgets, dismissed, savedSearches, subscriptionMarks, comparisons, housingIsRegular }
 */
fun settingsToJson(settings: AppSettings, updated: String, extraFields: Map<String, JsonElement> = emptyMap()): JsonObject = buildJsonObject {
    for ((key, value) in extraFields) put(key, value)
    put("schema", SETTINGS_SCHEMA_VERSION)
    put("updated", updated)
    put("budgets", budgetsToJson(settings.budgets))
    put("dismissed", buildJsonArray { settings.dismissed.forEach { entry -> add(JsonPrimitive(entry)) } })
    put("savedSearches", buildJsonArray {
        settings.savedSearches.forEach { saved ->
            add(buildJsonObject {
                put("name", saved.name)
                put("query", saved.query)
            })
        }
    })
    put("subscriptionMarks", JsonObject(settings.subscriptionMarks.mapValues { (_, mark) -> subscriptionMarkToJson(mark) }))
    val comparisons = settings.comparisons
    if (comparisons == null) {
        put("comparisons", JsonNull)
    } else {
        put("comparisons", buildJsonArray {
            comparisons.forEach { comparison ->
                add(buildJsonObject {
                    put("name", comparison.name)
                    put("price", comparison.price)
                })
            }
        })
    }
    // Left out when never said, as the website's JSON.stringify leaves out an undefined value.
    settings.housingIsRegular?.let { housingIsRegular -> put("housingIsRegular", housingIsRegular) }
}

private fun budgetsToJson(budgets: Budgets): JsonObject = buildJsonObject {
    val total = budgets.total
    if (total == null) put("total", JsonNull) else put("total", total)
    put("categories", JsonObject(budgets.categories.mapValues { (_, limit) -> JsonPrimitive(limit) }))
}

private fun subscriptionMarkToJson(mark: SubscriptionMark): JsonObject = buildJsonObject {
    put("status", mark.status.wireName)
    put("at", mark.at)
    put("merchant", mark.merchant)
    put("yearlyCost", mark.yearlyCost)
    put("price", mark.price)
}

/** A JSON string's text, or null when it isn't a string. */
private fun textOf(element: JsonElement?): String? {
    val primitive = element as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content else null
}
