// Amounts of money on screen, and Hide amounts.
//
// Every dollar figure in the app is drawn through AmountText (or marked with Modifier.hiddenWhenPrivate),
// so one switch can blur them all: for checking FinTrack on the bus or while sharing the screen.

package me.parjanya.fintrack.ui.components

import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/** True while Hide amounts is on. The app's frame sets it; AmountText reads it. */
val LocalAmountsHidden = compositionLocalOf { false }

/** How strongly a hidden amount is blurred: enough that no digit can be made out. */
private val HIDDEN_BLUR = 9.dp

/** What stands in for a hidden amount on phones too old to blur (before Android 12). */
private const val HIDDEN_PLACEHOLDER = "•••••"

/** Blurring is drawn by the graphics chip, which Android can do from version 12 on. */
private val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * An amount of money. Draws [text] with equal-width digits, or blurred beyond reading while
 * Hide amounts is on (and then a screen reader hears "amount hidden" rather than the number).
 */
@Composable
fun AmountText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = FinTrackTheme.type.rowNumber,
    color: Color = FinTrackTheme.colors.text,
    textAlign: TextAlign? = null,
    maxLines: Int = 1,
) {
    val isHidden = LocalAmountsHidden.current
    Text(
        text = if (isHidden && !canBlur) HIDDEN_PLACEHOLDER else text,
        style = style,
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        softWrap = maxLines > 1,
        modifier = modifier.hiddenWhenPrivate(),
    )
}

/**
 * Blurs whatever it is put on while Hide amounts is on. For things that show money without being a
 * plain AmountText: a sentence with a figure in it, a chart's labels.
 */
@Composable
fun Modifier.hiddenWhenPrivate(): Modifier {
    if (!LocalAmountsHidden.current) return this
    val hiddenForScreenReaders = Modifier.clearAndSetSemantics { contentDescription = "Amount hidden" }
    return if (canBlur) {
        this.blur(HIDDEN_BLUR, BlurredEdgeTreatment.Unbounded).then(hiddenForScreenReaders)
    } else {
        this.then(hiddenForScreenReaders)
    }
}
