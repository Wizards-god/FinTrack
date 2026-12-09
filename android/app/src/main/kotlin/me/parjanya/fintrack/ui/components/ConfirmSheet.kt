// A small sheet that asks a question and offers a few buttons: "Mark 4 as right?", "Sign out of Google?".
// It looks like the "Let FinTrack save your changes" sheet (AllowSavingSheet.kt). Any button closes it
// after doing its job, so a caller only says what each one does; "Cancel" is a button that does nothing.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/** One button on a [ConfirmSheet]. */
data class ConfirmAction(
    val text: String,
    val style: ButtonStyle,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
)

/**
 * @param content something to show between the message and the buttons (a row of thumbnails), or nothing
 * @param actions the buttons, top to bottom; each runs, then the sheet closes
 * @param onDismiss the sheet should close (swiped away, tapped outside, or after a button)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmSheet(
    title: String,
    message: String,
    actions: List<ConfirmAction>,
    onDismiss: () -> Unit,
    content: (@Composable () -> Unit)? = null,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberFullHeightSheetState(),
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
            Text(text = title, style = type.cardTitle, color = colors.text)
            Text(text = message, style = type.body, color = colors.text)
            content?.invoke()

            Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (action in actions) {
                    FinTrackButton(
                        text = action.text,
                        style = action.style,
                        icon = action.icon,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            action.onClick()
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}