// Sign out's question. With nothing waiting on the phone it is a plain "Sign out of Google?". With edits or
// notes that haven't reached Drive it says how many, because signing out deletes them: "Send first" runs a
// sync and signs out if they all went, "Sign out anyway" deletes them, "Cancel" does nothing.

package me.parjanya.fintrack.ui.screens.accounts

import androidx.compose.runtime.Composable
import me.parjanya.fintrack.core.data.WaitingOnPhone
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.ConfirmAction
import me.parjanya.fintrack.ui.components.ConfirmSheet
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageActions

@Composable
fun SignOutSheet(waiting: WaitingOnPhone, actions: PageActions, onDismiss: () -> Unit) {
    if (waiting.isNothing) {
        ConfirmSheet(
            title = "Sign out of Google?",
            message = "This deletes the copy of your data on this phone. Your data in Drive isn't touched.",
            actions = listOf(
                ConfirmAction("Sign out", ButtonStyle.DANGER, actions.signOut, FinTrackIcons.Logout),
                ConfirmAction("Cancel", ButtonStyle.TEXT, onClick = {}),
            ),
            onDismiss = onDismiss,
        )
        return
    }

    ConfirmSheet(
        title = "Sign out of Google?",
        message = waiting.signOutWarning(),
        actions = listOf(
            ConfirmAction("Send first", ButtonStyle.PRIMARY, actions.sendThenSignOut, FinTrackIcons.Sync),
            ConfirmAction("Sign out anyway", ButtonStyle.DANGER, actions.signOut, FinTrackIcons.Logout),
            ConfirmAction("Cancel", ButtonStyle.TEXT, onClick = {}),
        ),
        onDismiss = onDismiss,
    )
}