// What shows while FinTrack is locked: the app's mark, one line, and Unlock. Nothing of your data is
// drawn behind it, so it can't peek through while Android's prompt is up.

package me.parjanya.fintrack.security

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/**
 * @param message why the last try didn't work, or null
 */
@Composable
fun LockScreen(message: String?, onUnlock: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier.size(72.dp).clip(CircleShape).background(colors.accentTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(FinTrackIcons.Lock, contentDescription = null, tint = colors.accent, modifier = Modifier.size(32.dp))
            }
            Text(text = "FinTrack is locked", style = type.cardTitle, color = colors.text)
            Text(
                text = message ?: "Unlock with your fingerprint, face or screen lock.",
                style = type.secondary,
                color = if (message != null) colors.negative else colors.muted,
                textAlign = TextAlign.Center,
            )
            FinTrackButton(text = "Unlock", style = ButtonStyle.PRIMARY, onClick = onUnlock, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
