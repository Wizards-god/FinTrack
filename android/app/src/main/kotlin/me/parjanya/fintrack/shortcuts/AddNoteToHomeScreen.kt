// The app's side of "Note for tonight" on the home screen: the shortcut's own label and icon handed to
// NoteShortcut.kt, what to say after a tap, and whether it's there already, checked again each time FinTrack
// comes back (you may have just tapped Add in One UI's sheet, or removed the icon).

package me.parjanya.fintrack.shortcuts

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.parjanya.fintrack.R

/**
 * Asks the launcher to add "Note for tonight" to the home screen. One UI shows its own sheet; [showMessage] is
 * only used when there is something to say now (already there, or how to do it by hand). "Added to your home
 * screen" comes from NoteShortcutAddedReceiver once the launcher confirms.
 */
fun addNoteToHomeScreen(context: Context, showMessage: (String) -> Unit) {
    val request = requestNoteShortcut(
        context = context,
        shortLabel = context.getString(R.string.shortcut_note_short),
        longLabel = context.getString(R.string.shortcut_note_long),
        iconResource = R.drawable.ic_shortcut_note,
    )
    when (request) {
        NoteShortcutRequest.ASKED -> Unit
        NoteShortcutRequest.ALREADY_THERE -> showMessage(ALREADY_ON_HOME_SCREEN)
        NoteShortcutRequest.NOT_SUPPORTED -> showMessage(HOW_TO_ADD_BY_HAND)
    }
}

/** Whether "Note for tonight" is on the home screen, checked again whenever FinTrack comes back to the front. */
@Composable
fun rememberNoteOnHomeScreen(): Boolean {
    val context = LocalContext.current
    var isThere by remember { mutableStateOf(isNoteShortcutOnHomeScreen(context)) }
    LifecycleResumeEffect(Unit) {
        isThere = isNoteShortcutOnHomeScreen(context)
        onPauseOrDispose {}
    }
    return isThere
}
