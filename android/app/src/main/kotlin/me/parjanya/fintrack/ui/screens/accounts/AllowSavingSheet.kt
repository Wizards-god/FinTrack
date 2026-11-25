// The sheet that explains what "saving changes" lets FinTrack do, and asks for it.
// The same words as the website's allowSavingSheetHtml() (public/js/data/settings.js); "Allow saving"
// opens Google's consent screen.

package me.parjanya.fintrack.ui.screens.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/**
 * @param onAllow the owner pressed "Allow saving"; the caller starts Google's consent
 * @param onDismiss the sheet should close (also called after [onAllow])
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllowSavingSheet(onAllow: () -> Unit, onDismiss: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.text,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 14.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(Shapes.pill)
                    .background(colors.axisLine),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = "Let FinTrack save your changes", style = type.cardTitle, color = colors.text)
            Text(
                text = "To save a change you make here, such as a new category or a budget, FinTrack needs your OK to write to your Google Drive. Google will ask you to confirm.",
                style = type.body,
                color = colors.text,
            )

            Text(text = "It can", style = type.rowTitle, color = colors.text, modifier = Modifier.padding(top = 4.dp))
            BulletLine("Create files in your FinTrack folder, one for each change you make")
            BulletLine("Change or delete only those files, to undo a change or update your budgets")

            Text(text = "It can’t", style = type.rowTitle, color = colors.text, modifier = Modifier.padding(top = 4.dp))
            BulletLine("See anything in your Drive that it didn’t already see")
            BulletLine("Change your database. Your changes are applied by the nightly sync")

            Text(
                text = "You can take this back any time at myaccount.google.com/permissions.",
                style = type.secondary,
                color = colors.faint,
            )

            Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinTrackButton(
                    text = "Allow saving",
                    style = ButtonStyle.PRIMARY,
                    onClick = {
                        onAllow()
                        onDismiss()
                    },
                )
                FinTrackButton(text = "Not now", style = ButtonStyle.TEXT, onClick = onDismiss)
            }
        }
    }
}

/** One line of a list, with a dot in front. */
@Composable
private fun BulletLine(text: String) {
    Text(text = "•  $text", style = FinTrackTheme.type.secondary, color = FinTrackTheme.colors.muted)
}
