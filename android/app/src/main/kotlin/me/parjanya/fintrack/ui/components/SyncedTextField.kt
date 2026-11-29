// Helpers for text boxes built on the state-based BasicTextField (the value-based one is deprecated).
//
// A screen often owns the text as a plain String that can also change from outside the box: a clear
// button, a submit that empties it, a saved search being chosen, a row being removed. The new field
// keeps its own TextFieldState, so [rememberSyncedTextFieldState] keeps the two in step.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

/**
 * What the box and its owner have agreed on. Plain (not state): changing it must not redraw anything.
 * [reported] holds what we told the owner that hasn't come back to us yet, oldest first.
 */
private class AgreedText(var text: String) {
    val reported = ArrayDeque<String>()
}

/** Cap on [AgreedText.reported], in case an owner never echoes some of what it is told. */
private const val MAX_REPORTED = 20

/**
 * A [TextFieldState] that follows [text] and reports what the person types through [onTextChange].
 *
 * - Typing calls [onTextChange] with the new text.
 * - When [text] changes from outside (not as an echo of typing), the box takes the new text and puts the
 *   cursor at the end.
 *
 * The text we reported is remembered until it comes back, so the two directions never answer each other:
 * without it, a quick second keystroke could be overwritten by the late echo of the first one.
 *
 * The box state is kept with plain remember, not saved across rotation, like the String it replaces:
 * the owner's own data may not be saved, and the two would then disagree.
 */
@Composable
fun rememberSyncedTextFieldState(text: String, onTextChange: (String) -> Unit): TextFieldState {
    val state = remember { TextFieldState(text) }
    val agreed = remember { AgreedText(text) }
    // The owner's callback can change between redraws (a row's box gets a different row), so always call the newest.
    val latestOnTextChange = rememberUpdatedState(onTextChange)

    // Outside -> box. Skipped when [text] is just something the person typed coming back to us,
    // even a late echo of an older keystroke (the box has already moved on from it).
    LaunchedEffect(text) {
        val echoAt = agreed.reported.indexOf(text)
        if (echoAt >= 0) {
            repeat(echoAt + 1) { agreed.reported.removeFirst() }
        } else if (text != agreed.text) {
            // A real change from outside: anything still waiting to echo is now out of date.
            agreed.reported.clear()
            agreed.text = text
            state.setTextAndPlaceCursorAtEnd(text)
        }
    }

    // Box -> outside. Anything we put in the box ourselves is already agreed, so it isn't reported.
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { typed ->
            if (typed != agreed.text) {
                agreed.text = typed
                agreed.reported.addLast(typed)
                if (agreed.reported.size > MAX_REPORTED) agreed.reported.removeFirst()
                latestOnTextChange.value(typed)
            }
        }
    }
    return state
}

/**
 * Keeps the text to at most [maxLength] characters by cutting off the end, so a long paste isn't lost
 * (the ready-made maxLength refuses the whole paste). It works on the typed change itself, so the cursor stays put.
 */
fun cutToLength(maxLength: Int): InputTransformation = object : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (length > maxLength) replace(maxLength, length, "")
    }
}
