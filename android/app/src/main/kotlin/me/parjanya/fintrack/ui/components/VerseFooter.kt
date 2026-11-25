// The quiet verse at the foot of every page: the Sanskrit, an English translation, one line on what
// it can mean for how you live or handle money, and where it comes from, with a button for another.
// The same block as the website's (public/js/ui/verse.js): a closing thought, not a card, so it has
// no box, sits centred and small, under a short thin rule.
//
// A page gets a new verse when it's opened; coming back to it, rotating, or new data keeps the verse
// you were reading. Which verses have been seen is kept on this phone, so the bag survives a restart.

package me.parjanya.fintrack.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.parjanya.fintrack.core.verses.Verse
import me.parjanya.fintrack.core.verses.drawFromBag
import me.parjanya.fintrack.core.verses.versesFromJson
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes
import me.parjanya.fintrack.ui.theme.sanskritFontFamily
import kotlin.random.Random

/** Where the drawn ids are kept, oldest first, one per line. */
private const val SEEN_PREFERENCES = "verses"
private const val SEEN_KEY = "seen_ids"

/** The list the build exported from the website (see exportVerses in app/build.gradle.kts). */
private object VerseLibrary {
    @Volatile
    private var verses: List<Verse>? = null

    fun all(context: Context): List<Verse> {
        verses?.let { return it }
        val read = runCatching {
            context.assets.open("verses.json").bufferedReader(Charsets.UTF_8).use { reader -> versesFromJson(reader.readText()) }
        }.getOrDefault(emptyList())
        verses = read
        return read
    }

    /** Draws the next verse, remembers that it has been seen, and returns it (null when there are none). */
    fun next(context: Context): Verse? {
        val stored = context.getSharedPreferences(SEEN_PREFERENCES, Context.MODE_PRIVATE)
        val seenIds = stored.getString(SEEN_KEY, "").orEmpty().lines().filter { id -> id.isNotEmpty() }
        val draw = drawFromBag(all(context), seenIds) { Random.nextDouble() } ?: return null
        stored.edit().putString(SEEN_KEY, draw.seenIds.joinToString("\n")).apply()
        return draw.verse
    }

    fun byId(context: Context, id: String): Verse? = all(context).firstOrNull { verse -> verse.id == id }
}

@Composable
fun VerseFooter(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // The id survives rotation and coming back to the page; the verse is looked up from it.
    var verseId by rememberSaveable { mutableStateOf(VerseLibrary.next(context)?.id.orEmpty()) }
    val verse = VerseLibrary.byId(context, verseId) ?: return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A short thin rule in the middle, in place of a full-width line.
        Box(Modifier.width(36.dp).height(1.dp).background(colors.border))

        AnimatedContent(
            targetState = verse,
            transitionSpec = { fadeIn(Motion.short()) togetherWith fadeOut(Motion.quick()) },
            label = "verse",
            modifier = Modifier
                .padding(top = 24.dp)
                .widthIn(max = 520.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) { shown ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The tall line height leaves room for the marks above and below Devanagari letters.
                Text(
                    text = shown.sanskrit,
                    style = type.body.copy(fontFamily = sanskritFontFamily, fontSize = 17.sp, lineHeight = 32.sp),
                    color = colors.text,
                    textAlign = TextAlign.Center,
                )
                Text(text = shown.translation, style = type.secondary, color = colors.muted, textAlign = TextAlign.Center)
                Text(text = shown.lesson, style = type.caption, color = colors.faint, textAlign = TextAlign.Center)
            }
        }

        Row(modifier = Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = verse.source, style = type.caption, color = colors.faint)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(Shapes.pill)
                    .pressable(onClickLabel = "Another verse") { VerseLibrary.next(context)?.let { next -> verseId = next.id } },
                contentAlignment = Alignment.Center,
            ) {
                Icon(FinTrackIcons.Renew, contentDescription = "Another verse", tint = colors.faint, modifier = Modifier.size(16.dp))
            }
        }
    }
}
