// The question box of "Ask your money": a pill-shaped text field with a send button. The Ask page puts it
// at the top, and Overview shows it as a small card. The same as askBoxHtml in public/js/views/ask.js.

package me.parjanya.fintrack.ui.screens.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import me.parjanya.fintrack.ui.components.rememberSyncedTextFieldState
import me.parjanya.fintrack.ui.components.cutToLength
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** The longest question the box takes (the website's box allows the same). */
internal const val MAX_QUESTION_LENGTH = 200

/** What the box says while it is empty. */
private const val PLACEHOLDER = "Ask anything, like: how much on coffee this month?"

/**
 * The small "Ask about your money" card, for Overview. Typing a question and sending it opens the Ask page,
 * which answers it. Nothing is answered here, so this card stays small.
 */
@Composable
fun AskBox(page: PageContext, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }

    Card(
        modifier = modifier,
        title = "Ask your money",
        subtitle = "Plain questions, answered on this device",
    ) {
        AskField(
            text = text,
            onTextChange = { newText -> text = newText },
            onSubmit = { question ->
                // Clear the box, so coming back to Overview shows it empty rather than holding the old question.
                text = ""
                page.actions.open(Route.Ask(question))
            },
        )
    }
}

/**
 * The text field and its send button.
 *
 * @param onSubmit called with the question, trimmed, when the person taps send or the keyboard's "go" key.
 *   A blank question is ignored, like on the website.
 */
@Composable
internal fun AskField(
    text: String,
    onTextChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val focusManager = LocalFocusManager.current
    // Follows the text when it is emptied from outside (after sending), and the question is cut to the longest allowed.
    val fieldState = rememberSyncedTextFieldState(text, onTextChange)

    /** Sends the question, unless there is nothing to send. */
    fun submit() {
        val question = text.trim()
        if (question.isEmpty()) return
        focusManager.clearFocus()
        onSubmit(question)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(Shapes.pill)
            .background(colors.surfaceRaised)
            .padding(start = 18.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                Text(text = PLACEHOLDER, style = type.body, color = colors.faint, maxLines = 1)
            }
            BasicTextField(
                state = fieldState,
                inputTransformation = cutToLength(MAX_QUESTION_LENGTH),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                onKeyboardAction = { submit() },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Ask a question about your money" },
            )
        }

        // The round send button.
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(colors.accent)
                .pressable(onClickLabel = "Ask", onClick = { submit() })
                .semantics { contentDescription = "Ask" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = FinTrackIcons.ArrowRight, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(20.dp))
        }
    }
}
