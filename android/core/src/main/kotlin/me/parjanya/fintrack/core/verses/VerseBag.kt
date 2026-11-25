// The verse at the foot of every page: what a verse holds, and which one shows next.
//
// The verses themselves are the website's list (public/js/data/verses.js), exported to the app as JSON
// when it's built, so there is only ever one copy of the text. The pick works like the website's
// (drawFromBag in public/js/ui/verse.js): a shuffled bag, so every verse comes round once before any
// verse comes round a second time, and the one just shown never shows twice in a row.

package me.parjanya.fintrack.core.verses

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One short passage from Indian scripture, as data/verses.js describes it. */
@Serializable
data class Verse(
    /** A stable name, used to remember which verses have been seen. */
    val id: String,
    /** Where it comes from, in words a person would say ("Bhagavad Gita 2.47"). */
    val source: String,
    /** The Devanagari text, one line of the verse per "\n". */
    val sanskrit: String,
    /** What it means, in English. */
    val translation: String,
    /** One plain sentence on what it can mean for how you live or handle money. */
    val lesson: String,
)

/** A verse drawn from the bag, and the ids to remember as seen from now on. */
data class VerseDraw(
    val verse: Verse,
    val seenIds: List<String>,
)

private val versesJson = Json { ignoreUnknownKeys = true }

/** Reads the exported list (assets/verses.json). An unreadable file gives no verses rather than a crash. */
fun versesFromJson(text: String): List<Verse> {
    return runCatching { versesJson.decodeFromString<List<Verse>>(text) }.getOrDefault(emptyList())
}

/**
 * Draws the next verse from the bag.
 *
 * [seenIds] are the ids already drawn since the bag was last refilled, oldest first. Ids that aren't in
 * [verses] any more are ignored. The last of them counts as the verse shown most recently, so when the
 * bag has to be refilled that one sits out the first draw. [random] gives a number from 0 up to (not
 * including) 1; tests pass their own so the draw is predictable. Null when there are no verses.
 *
 *   drawFromBag(verses, emptyList(), random) → VerseDraw(<any one verse>, [<its id>])
 *   drawFromBag(verses, <every id>, random)  → a refilled bag: VerseDraw(<not the last seen>, [<its id>])
 */
fun drawFromBag(verses: List<Verse>, seenIds: List<String>, random: () -> Double): VerseDraw? {
    if (verses.isEmpty()) return null

    val knownIds = verses.map { verse -> verse.id }.toSet()
    // Keep only ids that still exist, and each one once, in the order they were drawn.
    var stillSeenIds = seenIds.distinct().filter { id -> id in knownIds }
    val mostRecentId = stillSeenIds.lastOrNull()

    var unseenVerses = verses.filter { verse -> verse.id !in stillSeenIds }
    if (unseenVerses.isEmpty()) {
        // Every verse has had its turn: refill the bag. With more than one verse, the one just shown
        // sits out the first draw so the same verse never shows twice in a row.
        stillSeenIds = emptyList()
        unseenVerses = if (verses.size > 1) verses.filter { verse -> verse.id != mostRecentId } else verses
    }

    val index = (random() * unseenVerses.size).toInt().coerceIn(0, unseenVerses.size - 1)
    val verse = unseenVerses[index]
    return VerseDraw(verse, stillSeenIds + verse.id)
}
