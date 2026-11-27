// Checking a download from Drive before it replaces the copy saved on the phone. The same three checks as
// public/js/data/download-check.js, with the same words.
//
// The nightly sync writes the database in several files, and a run that dies halfway can leave them out of
// step: a month file cut short, a month missing, the same transaction in two files. Showing that would
// quietly make your numbers wrong, so a download that fails these checks is not used: the saved copy stays
// on screen instead, with a notice (DatabaseRepository.kt, Banners.kt).

package me.parjanya.fintrack.core.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What's wrong with a downloaded database, as a list of plain sentences (empty when it's fine).
 *
 * @param metaText the downloaded meta.json
 * @param monthFiles each month file's name ("txns-2026-10.json") and its text
 */
fun problemsWithDownload(metaText: String, monthFiles: Map<String, String>): List<String> {
    val problems = mutableListOf<String>()
    val seenIds = mutableSetOf<String>()
    val repeatedIds = mutableSetOf<String>()

    // 1. Each month file says in its header how many transactions it holds, and which month it is.
    for ((name, text) in monthFiles) {
        val file = parseObject(text)
        if (file == null) {
            problems.add("$name can't be read")
            continue
        }
        val transactions = file["txns"] as? JsonArray
        if (transactions == null) {
            problems.add("$name has no list of transactions")
            continue
        }

        val declaredCount = textOf(file["n"])
        if (declaredCount != transactions.size.toString()) {
            problems.add("$name says ${declaredCount ?: "undefined"} transactions but holds ${transactions.size}")
        }

        val monthInName = name.removePrefix("txns-").removeSuffix(".json")
        val monthInFile = textOf(file["month"])
        if (monthInFile != monthInName) problems.add("$name is for month ${monthInFile ?: "undefined"}")

        for (transaction in transactions) {
            val id = textOf((transaction as? JsonObject)?.get("id")) ?: continue
            if (!seenIds.add(id)) repeatedIds.add(id)
        }
    }

    // 2. Every month that meta.json lists has its file.
    val months = (parseObject(metaText)?.get("months") as? JsonArray).orEmpty()
    for (month in months) {
        val fileName = "txns-${textOf(month)}.json"
        if (fileName !in monthFiles) problems.add("$fileName is missing")
    }

    // 3. No transaction id appears twice.
    if (repeatedIds.isNotEmpty()) problems.add("${repeatedIds.size} transaction id(s) appear twice")

    return problems
}

private fun parseObject(text: String): JsonObject? {
    return try {
        DatabaseJson.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }
}

/** A JSON string or number as text ("2026-10", "12"), or null when it is missing or something else. */
private fun textOf(element: JsonElement?): String? {
    val primitive = element as? JsonPrimitive ?: return null
    return if (primitive.isString || primitive.content != "null") primitive.content else null
}
