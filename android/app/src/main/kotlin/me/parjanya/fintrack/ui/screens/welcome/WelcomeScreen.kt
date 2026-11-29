// The welcome screen: what shows before any data is connected.

package me.parjanya.fintrack.ui.screens.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

@Composable
fun WelcomeScreen(syncStatus: SyncStatus, onConnectDrive: () -> Unit, onTryDemo: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val isConnecting = syncStatus is SyncStatus.Syncing

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = Metrics.maxContentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Metrics.textMargin, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The FinTrack mark on a rounded tile, like the app icon.
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(Shapes.card)
                    .background(colors.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(FinTrackIcons.BrandMark, contentDescription = null, tint = colors.accent, modifier = Modifier.size(44.dp))
            }

            Spacer(Modifier.height(22.dp))

            // "FinTrack", with "Track" in the accent color, as in the website's logo.
            Text(
                text = buildAnnotatedString {
                    append("Fin")
                    withStyle(SpanStyle(color = colors.accent)) { append("Track") }
                },
                style = type.largeTitle,
                color = colors.text,
            )
            Text(
                text = "Your money, sorted every night, on your phone.",
                style = type.body,
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )

            Spacer(Modifier.height(36.dp))

            if (syncStatus is SyncStatus.Failed) {
                Text(
                    text = syncStatus.message,
                    style = type.secondary,
                    color = colors.negative,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }

            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FinTrackButton(
                    text = if (isConnecting) "Connecting…" else "Connect Google Drive",
                    icon = FinTrackIcons.GoogleDrive,
                    onClick = onConnectDrive,
                    enabled = !isConnecting,
                    style = ButtonStyle.PRIMARY,
                    modifier = Modifier.fillMaxWidth(),
                )
                FinTrackButton(
                    text = "Try with demo data",
                    onClick = onTryDemo,
                    enabled = !isConnecting,
                    style = ButtonStyle.TONAL,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                text = "FinTrack only reads your Drive. It looks for the FinTrack/Database folder the nightly sync writes, " +
                    "keeps a copy on this phone so it opens offline, and changes nothing.",
                style = type.secondary,
                color = colors.faint,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp),
            )
        }
    }
}
