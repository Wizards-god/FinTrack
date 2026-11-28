// The footer at the very bottom of every page, under the verse: links to the website's About, Privacy
// and Terms pages and the source code, and who made FinTrack. The same footer as the website's
// (public/js/ui/site-footer.js), small and quiet. Each link opens in the browser.

package me.parjanya.fintrack.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme

private const val WEBSITE = "https://fintrack.parjanya.me"
private const val SOURCE = "https://github.com/Wizards-god/FinTrack"
private const val MAKER = "https://parjanya.me"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SiteFooter(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    fun open(address: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
        } catch (_: ActivityNotFoundException) {
            // No browser on the phone: nothing sensible to do.
        }
    }

    @Composable
    fun FooterLink(text: String, address: String) {
        Text(
            text = text,
            style = type.caption,
            color = colors.muted,
            modifier = Modifier
                .pressable(role = Role.Button, onClickLabel = "Open $text") { open(address) }
                .padding(vertical = 6.dp),
        )
    }

    Column(
        modifier = modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
            FooterLink("About", "$WEBSITE/about")
            FooterLink("Privacy", "$WEBSITE/privacy")
            FooterLink("Terms", "$WEBSITE/terms")
            FooterLink("Source ↗", SOURCE)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "Designed & built by ", style = type.caption, color = colors.faint)
            FooterLink("Parjanya Shankar", MAKER)
        }
    }
}
