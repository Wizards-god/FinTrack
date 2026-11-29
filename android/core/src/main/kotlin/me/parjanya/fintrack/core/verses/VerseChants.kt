// The chanted verses: what the website's index of chants (public/audio/verses/index.json) says about
// each recording, and which line of the verse is being chanted at a given moment.
//
// The recordings themselves are WAV files the app fetches on first play. This file is only the plain
// logic around them, so it can be tested without a phone.

package me.parjanya.fintrack.core.verses

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One recording, as index.json describes it. */
@Serializable
data class VerseChant(
    /** How long the whole chant lasts, in seconds. */
    val seconds: Double,
    /** When each line of the verse starts, in seconds from the start; one entry per line, the first is 0. */
    val lineStarts: List<Double>,
)

private val chantsJson = Json { ignoreUnknownKeys = true }

/**
 * Reads index.json: a map from verse id to its recording. Text that isn't that (cut off, an error page)
 * gives no chants rather than a crash, so the app says "No chant for this verse yet" instead of failing.
 *
 *   chantsFromJson("""{"a": {"seconds": 9.9, "lineStarts": [0.0, 5.2]}}""") → {"a": VerseChant(9.9, [0.0, 5.2])}
 */
fun chantsFromJson(text: String): Map<String, VerseChant> {
    return runCatching { chantsJson.decodeFromString<Map<String, VerseChant>>(text) }.getOrDefault(emptyMap())
}

/**
 * Which line (counting from 0) is being chanted [positionSeconds] into the recording: the last line that
 * has started by then. Before the first start, or with no line starts at all, it is the first line.
 *
 *   lineBeingChanted(VerseChant(9.9, [0.0, 5.2]), 3.0) → 0
 *   lineBeingChanted(VerseChant(9.9, [0.0, 5.2]), 5.2) → 1
 */
fun lineBeingChanted(chant: VerseChant, positionSeconds: Double): Int {
    val startedCount = chant.lineStarts.count { start -> start <= positionSeconds }
    return (startedCount - 1).coerceAtLeast(0)
}
