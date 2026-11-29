// Reads the answers the website's own code gave for the demo database (written by
// android/tools/export-web-answers.mjs), and offers small helpers for comparing against them.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals

/** Amounts are rounded to cents on both sides, so anything further apart than this is a real difference. */
const val CENT_TOLERANCE = 1e-6

object WebAnswers {
    /** Loads one file of answers, e.g. "core.json". */
    fun load(fileName: String): JsonObject {
        val stream = WebAnswers::class.java.getResourceAsStream("/web-answers/$fileName")
            ?: error("web-answers/$fileName is missing. The exportWebAnswers task makes it; run ./gradlew :core:test")
        val text = stream.bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }
        return Json.parseToJsonElement(text).jsonObject
    }
}

/* Short ways to read a value out of the answers. */

fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
fun JsonObject.objOrNull(key: String): JsonObject? = this[key]?.takeIf { it !is JsonNull }?.jsonObject
fun JsonObject.list(key: String): JsonArray = getValue(key).jsonArray
fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
fun JsonObject.textOrNull(key: String): String? = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double
fun JsonObject.numberOrNull(key: String): Double? = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.double
fun JsonObject.whole(key: String): Int = getValue(key).jsonPrimitive.double.toInt()
fun JsonObject.flag(key: String): Boolean = getValue(key).jsonPrimitive.content == "true"
fun JsonArray.objects(): List<JsonObject> = map { element -> element.jsonObject }
fun JsonArray.texts(): List<String> = map { element -> element.jsonPrimitive.content }

/** Reads a list of [key, value] pairs (how the export script writes a Map) as key → number, in order. */
fun JsonElement.asNumberPairs(): List<Pair<String, Double>> {
    return jsonArray.map { pair -> pair.jsonArray[0].jsonPrimitive.content to pair.jsonArray[1].jsonPrimitive.double }
}

/** Checks an amount against the website's, to the cent. */
fun assertAmount(what: String, expected: Double, actual: Double) {
    assertEquals(what, expected, actual, CENT_TOLERANCE)
}

/** Checks a map of amounts against the website's: the same keys in the same order, the same amounts. */
fun assertAmountsByKey(what: String, expected: List<Pair<String, Double>>, actual: Map<String, Double>) {
    assertEquals("$what: keys in order", expected.map { it.first }, actual.keys.toList())
    for ((key, expectedAmount) in expected) {
        assertAmount("$what[$key]", expectedAmount, actual.getValue(key))
    }
}
