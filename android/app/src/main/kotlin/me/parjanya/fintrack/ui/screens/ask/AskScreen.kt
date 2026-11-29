// Ask your money: type a question in plain words and get an answer worked out on this device from your own
// numbers. The same page as the website's (public/js/views/ask.js); the reading and the sums are in
// core/finance/ask (the port of public/js/finance/ask.js).
//
// The page is the question box, then either the answer (a headline, exactly what was understood, a few rows
// and the transactions behind it) or, when nothing has been asked yet, example questions built from your
// own spending.

package me.parjanya.fintrack.ui.screens.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.ask.AskAnswer
import me.parjanya.fintrack.core.finance.ask.AskAnswered
import me.parjanya.fintrack.core.finance.ask.AskIssue
import me.parjanya.fintrack.core.finance.ask.AskNoData
import me.parjanya.fintrack.core.finance.ask.AskNoMatch
import me.parjanya.fintrack.core.finance.ask.AskRow
import me.parjanya.fintrack.core.finance.ask.AskSuggestion
import me.parjanya.fintrack.core.finance.ask.answerQuestion
import me.parjanya.fintrack.core.finance.ask.buildAskCatalog
import me.parjanya.fintrack.core.finance.ask.exampleQuestions
import me.parjanya.fintrack.ui.components.ActionRow
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.navigation.routeForWebsiteLink
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** Under an answer, this many transactions are listed; the rest are one tap away in Activity. */
private const val TRANSACTIONS_SHOWN = 8

/** What can be asked, for the "What you can ask" list: what it does, and an example. */
private data class WhatYouCanAsk(val what: String, val example: String)

private val WHAT_YOU_CAN_ASK = listOf(
    WhatYouCanAsk("Add up spending", "How much did I spend on Uber in March?"),
    WhatYouCanAsk("Compare two things", "March vs April, or coffee vs dining out this year"),
    WhatYouCanAsk("Count and average", "How many times did I go to Campus Burrito? Average spend per week on groceries"),
    WhatYouCanAsk("Find the biggest and the latest", "Biggest purchase this year. When did I last go to Uber?"),
    WhatYouCanAsk("See where it went", "Top merchants last month. Where did my money go?"),
    WhatYouCanAsk("Money in, saved and invested", "Family support this year. Did I spend more than I made?"),
    WhatYouCanAsk("Balance, budgets and subscriptions", "How much can I spend? How much is left on dining out? What subscriptions do I have?"),
)

/**
 * The Ask page.
 *
 * @param question the question to answer straight away (from the box on Overview, or a link); null or blank
 *   shows the example questions instead
 */
@Composable
fun AskScreen(page: PageContext, question: String?) {
    val database = page.database
    val askedQuestion = question.orEmpty().trim().take(MAX_QUESTION_LENGTH)

    // What the database holds that a question could name. It is the same for every question, so it is built once.
    val catalog = remember(database) { buildAskCatalog(database) }

    // The answer, worked out again only when the question, the data or the budgets change.
    val answer = remember(askedQuestion, database, page.settings.budgets, page.today) {
        if (askedQuestion.isEmpty()) null else answerQuestion(askedQuestion, database, page.today, page.settings.budgets, catalog)
    }
    val examples = remember(database, page.today) { exampleQuestions(database, page.today, catalog) }

    // The box starts with the question being answered; asking a new one opens a new copy of this page.
    var boxText by rememberSaveable(askedQuestion) { mutableStateOf(askedQuestion) }

    FinTrackScreen(
        title = "Ask",
        subtitle = "Questions in plain English, answered from your own numbers",
        onBack = page.actions.goBack,
        // Hide amounts and Review stay in reach, as on every tab.
        actions = { StandardBarActions(page) },
    ) {
        item(key = "box") {
            Card {
                AskField(
                    text = boxText,
                    onTextChange = { newText -> boxText = newText },
                    onSubmit = { newQuestion -> page.actions.open(Route.Ask(newQuestion)) },
                )
            }
        }

        if (answer == null) {
            item(key = "examples") { ExamplesCard(examples = examples, onAsk = { example -> page.actions.open(Route.Ask(example)) }) }
        } else {
            item(key = "answer") { AnswerCard(page, database, answer) }
        }

        item(key = "privacy") {
            Text(
                text = "Answered on this device. Your question isn’t sent anywhere.",
                style = FinTrackTheme.type.caption,
                color = FinTrackTheme.colors.faint,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/* When there is no question yet                                              */
/* -------------------------------------------------------------------------- */

/** "Try asking": six questions built from this person's own spending, and a list of what can be asked. */
@Composable
private fun ExamplesCard(examples: List<String>, onAsk: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    var helpIsOpen by rememberSaveable { mutableStateOf(false) }

    Card(title = "Try asking", subtitle = "Built from your own spending") {
        QuestionChips(questions = examples.map { example -> AskSuggestion(label = example, question = example) }, onAsk = onAsk)

        Spacer(Modifier.height(10.dp))
        RowDivider()
        ActionRow(
            title = "What you can ask",
            value = if (helpIsOpen) "Hide" else "Show",
            showChevron = false,
            onClick = { helpIsOpen = !helpIsOpen },
        )

        if (helpIsOpen) {
            Column(modifier = Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (entry in WHAT_YOU_CAN_ASK) {
                    Column {
                        Text(text = entry.what, style = type.bodyStrong, color = colors.text)
                        Text(text = entry.example, style = type.secondary, color = colors.muted)
                    }
                }
            }
        }
    }
}

/**
 * Questions to try, as chips. Tapping one asks it. Unlike a filter chip, a question's words wrap onto a second
 * line rather than being cut off, because a cut-off question can't be told from another.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionChips(questions: List<AskSuggestion>, onAsk: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (suggestion in questions) {
            QuestionChip(text = suggestion.label, onClick = { onAsk(suggestion.question) })
        }
    }
}

/** One question chip: the same look as the app's [me.parjanya.fintrack.ui.components.Chip], but its text may wrap. */
@Composable
private fun QuestionChip(text: String, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    Text(
        text = text,
        style = FinTrackTheme.type.secondary.copy(fontWeight = FontWeight.Medium),
        color = colors.muted,
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(Shapes.pill)
            .background(colors.surface)
            .border(1.dp, colors.border, Shapes.pill)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/* -------------------------------------------------------------------------- */
/* The answer                                                                 */
/* -------------------------------------------------------------------------- */

/** Draws whatever answerQuestion gave back: an answer, or a message about why there isn't one. */
@Composable
private fun AnswerCard(page: PageContext, database: Database, answer: AskAnswer) {
    when (answer) {
        is AskAnswered -> AnsweredCard(page, database, answer)
        is AskIssue -> MessageCard(
            message = answer.message,
            suggestions = answer.suggestions,
            suggestionsLabel = if (answer is AskNoMatch) "Questions you could ask instead" else "Try one of these",
            onAsk = { question -> page.actions.open(Route.Ask(question)) },
        )
        is AskNoData -> MessageCard(message = answer.message, suggestions = emptyList(), suggestionsLabel = "", onAsk = {})
    }
}

/**
 * "Nothing matches ‘ubr’. Did you mean Uber?", "I’m not sure what you’re asking", "Your history starts…".
 * Suggestions are other questions; none of them is applied for you.
 */
@Composable
private fun MessageCard(message: String, suggestions: List<AskSuggestion>, suggestionsLabel: String, onAsk: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card {
        // The message can quote a figure or a merchant from the history, so it follows Hide amounts.
        Text(text = message, style = type.cardTitle, color = colors.text, modifier = Modifier.hiddenWhenPrivate())
        if (suggestions.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(text = suggestionsLabel, style = type.caption, color = colors.faint)
            Spacer(Modifier.height(8.dp))
            QuestionChips(questions = suggestions, onAsk = onAsk)
        }
    }
}

/** A question that was answered: the headline, what was understood, the rows, a note and the transactions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnsweredCard(page: PageContext, database: Database, answer: AskAnswered) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // The transactions behind the answer, newest first, as in Activity.
    val shown = remember(answer, database) {
        answer.transactionIds.take(TRANSACTIONS_SHOWN).mapNotNull { id -> database.transactionsById[id] }
    }

    Card {
        // The headline has the figures in it, so it follows Hide amounts.
        Text(text = answer.headline, style = type.cardTitle, color = colors.text, modifier = Modifier.hiddenWhenPrivate())

        // Exactly what was understood, so a wrong reading is easy to spot.
        Spacer(Modifier.height(14.dp))
        Text(text = "I understood", style = type.caption, color = colors.faint)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (phrase in answer.understood) UnderstoodPill(phrase)
        }

        if (answer.rows.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            for ((index, row) in answer.rows.withIndex()) {
                if (index > 0) RowDivider()
                AnswerRow(row = row, onClick = routeForWebsiteLink(row.href)?.let { route -> { page.actions.open(route) } })
            }
        }

        if (answer.note.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(text = answer.note, style = type.caption, color = colors.faint, modifier = Modifier.hiddenWhenPrivate())
        }

        if (shown.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            for (transaction in shown) {
                TransactionRow(
                    database = database,
                    transaction = transaction,
                    showDate = true,
                    onClick = { page.actions.openTransaction(transaction) },
                )
            }
        }

        // Activity filtered to these transactions, with the website's own search.
        if (answer.activityHref != null && answer.matchCount > 0) {
            Spacer(Modifier.height(4.dp))
            CardLink(
                text = "See all ${answer.matchCount} in Activity",
                onClick = { page.actions.open(routeForWebsiteLink(answer.activityHref) ?: Route.Activity()) },
            )
        }
    }
}

/** One thing the question was read as: "Spending", "at Uber", "in March 2026". */
@Composable
private fun UnderstoodPill(text: String) {
    val colors = FinTrackTheme.colors
    Text(
        text = text,
        style = FinTrackTheme.type.secondary,
        color = colors.text,
        modifier = Modifier
            .clip(Shapes.pill)
            .background(colors.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** One line of the answer: a label at the left and its value at the right, with a chevron when it leads somewhere. */
@Composable
private fun AnswerRow(row: AskRow, onClick: (() -> Unit)?) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val tappable = if (onClick != null) Modifier.clip(Shapes.inner).pressable(onClick = onClick) else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(tappable)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = row.label, style = type.body, color = colors.muted, modifier = Modifier.weight(1f))
        AmountText(text = row.value, style = type.body.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.End, maxLines = 2)
        if (onClick != null) {
            Icon(imageVector = FinTrackIcons.Next, contentDescription = null, tint = colors.faint, modifier = Modifier.size(18.dp))
        }
    }
}
