// "What could that have been?" on Insights: your choices so far this year, put in everyday things.
// "Dining Out since Jan 1: $412.33. That's about 27 movie tickets." The same card as the website's
// comparisonsCardHtml (public/js/ui/comparisons.js); the picking is core/finance/Comparisons.kt.

package me.parjanya.fintrack.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.setComparisonsChange
import me.parjanya.fintrack.core.finance.ComparisonSubject
import me.parjanya.fintrack.core.finance.DEFAULT_COMPARISONS
import me.parjanya.fintrack.core.finance.SubjectKind
import me.parjanya.fintrack.core.finance.comparisonFor
import me.parjanya.fintrack.core.finance.comparisonSubjects
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.routeForWebsiteLink
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** How many sentences the card shows at most. */
private const val MOST_SENTENCES = 3

/** The space between two words of a sentence. */
private val WORD_GAP = 4.dp

/** How many subjects to look at to find that many that have a comparison that fits. */
private const val SUBJECTS_TO_TRY = 6

/** One sentence of the card: what was spent on, and what that could have been ("27" and "movie tickets"). */
private data class ComparisonSentence(
    val subject: ComparisonSubject,
    val count: Int,
    val thingName: String,
)

/** One word of a sentence. [isHidden] marks the words that reveal an amount, so only they blur with Hide amounts. */
private data class SentenceWord(
    val text: String,
    val isHidden: Boolean,
)

/**
 * The card, or nothing when there is nothing to show (no history yet, or no choice spending big
 * enough to compare). "Another one" steps every sentence on to its next comparison.
 */
@Composable
fun ComparisonsCard(page: PageContext) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val database = page.database

    // How many times "Another one" was pressed. Each press steps every sentence on to the next candidate.
    var anotherOneCount by rememberSaveable { mutableIntStateOf(0) }
    // The "Your comparisons" sheet, open or not.
    var isEditingList by rememberSaveable { mutableStateOf(false) }

    val subjects = remember(database, page.today) { comparisonSubjects(database, page.today, limit = SUBJECTS_TO_TRY) }
    val comparisons = page.settings.comparisons ?: DEFAULT_COMPARISONS

    val sentences = remember(subjects, comparisons, anotherOneCount) {
        val found = mutableListOf<ComparisonSentence>()
        for (subject in subjects.subjects) {
            val pick = comparisonFor(subject.amount, comparisons, seed = "${subject.kind.wireName()}:${subject.name}", offset = anotherOneCount)
                ?: continue // nothing fits this amount
            found.add(ComparisonSentence(subject, pick.count, pick.name))
            if (found.size >= MOST_SENTENCES) break
        }
        found
    }
    if (sentences.isEmpty()) return

    Card(
        title = "What could that have been?",
        subtitle = "Your choices ${subjects.windowLabel}, in everyday things",
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (sentence in sentences) {
                val subject = sentence.subject
                SentenceRow(
                    words = wordsOf(sentence, subjects.windowLabel),
                    onClick = { page.actions.open(routeFor(subject)) },
                    clickLabel = "Open ${subject.label}",
                )
            }
        }
        Text(text = "Prices are rough.", style = type.secondary, color = colors.faint, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        AnotherOneButton(onAnotherOne = { anotherOneCount += 1 }, onEditList = { isEditingList = true })
    }

    if (isEditingList) {
        ComparisonsSheet(
            comparisons = comparisons,
            onSave = { list ->
                page.actions.changeSettings(setComparisonsChange(list))
                isEditingList = false
            },
            onDismiss = { isEditingList = false },
        )
    }
}

/**
 * The sentence's words, each marked as hidden or not. Only the amount and the count are hidden: the
 * category or place name and the thing it compares to stay readable, as on the website.
 *
 *   "Dining Out since Jan 1: $412.33. That's about 27 movie tickets."
 */
private fun wordsOf(sentence: ComparisonSentence, windowLabel: String): List<SentenceWord> {
    val words = mutableListOf<SentenceWord>()
    for (word in "${sentence.subject.label} $windowLabel:".split(" ")) words.add(SentenceWord(word, isHidden = false))
    words.add(SentenceWord("${formatMoney(sentence.subject.amount)}.", isHidden = true))
    for (word in "That's about".split(" ")) words.add(SentenceWord(word, isHidden = false))
    words.add(SentenceWord(sentence.count.toString(), isHidden = true))
    val thingWords = "${sentence.thingName}.".split(" ")
    for (word in thingWords) words.add(SentenceWord(word, isHidden = false))
    return words
}

/** A tappable sentence laid out word by word, so the words that reveal an amount can blur on their own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenceRow(words: List<SentenceWord>, onClick: () -> Unit, clickLabel: String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = clickLabel, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(WORD_GAP),
    ) {
        for (word in words) {
            Text(
                text = word.text,
                style = type.body,
                color = colors.text,
                modifier = if (word.isHidden) Modifier.hiddenWhenPrivate() else Modifier,
            )
        }
    }
}

/** "Another one", which steps every sentence on to its next comparison, and "Your comparisons", which edits the list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnotherOneButton(onAnotherOne: () -> Unit, onEditList: () -> Unit) {
    FlowRow(modifier = Modifier.padding(start = 8.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FinTrackButton(text = "Another one", icon = FinTrackIcons.Renew, style = ButtonStyle.TONAL, onClick = onAnotherOne)
        FinTrackButton(text = "Your comparisons", icon = FinTrackIcons.Edit, style = ButtonStyle.TONAL, onClick = onEditList)
    }
}

/**
 * Where a sentence leads: the website's own link for it (finance/Comparisons.kt builds it the same way),
 * which is Activity filtered to the category or the place over the days the sentence covers.
 */
private fun routeFor(subject: ComparisonSubject): Route = routeForWebsiteLink(subject.href) ?: Route.Activity(category = subject.name)

/** The word the website uses for a kind of subject. It seeds which comparison is picked, so it must match. */
private fun SubjectKind.wireName(): String = when (this) {
    SubjectKind.CATEGORY -> "category"
    SubjectKind.MERCHANT -> "merchant"
}
