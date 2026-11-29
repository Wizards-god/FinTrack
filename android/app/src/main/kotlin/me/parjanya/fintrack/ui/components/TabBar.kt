// The tab bar: a pill that floats above the bottom of the screen, the shape One UI's newer apps use.
// The page scrolls underneath it. A soft glow slides from tab to tab as you switch.

package me.parjanya.fintrack.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes

/** One tab: what it's called and its icon. */
data class TabItem(
    val label: String,
    val icon: ImageVector,
)

/** The bar never grows wider than this, so on a tablet it stays a compact pill in the middle. */
private val TAB_BAR_MAX_WIDTH = 520.dp

/** The smallest a tab's label may shrink to so it fits beside the others. */
private val SMALLEST_LABEL_SIZE = 8.sp

/** Space between the edge of the pill and the highlight behind the selected tab. */
private val HIGHLIGHT_INSET = 6.dp

/** How strong the accent is at the middle of the highlight's glow; it fades out from there. */
private const val HIGHLIGHT_CENTER_ALPHA = 0.28f

/**
 * Six labels share the bar, so each has about 60dp. They may grow with the phone's font size, but
 * only this far; beyond it the longest one ("Spendable") would no longer fit.
 */
private const val LARGEST_LABEL_FONT_SCALE = 1.1f

@Composable
fun FloatingTabBar(
    tabs: List<TabItem>,
    selectedIndex: Int,
    onSelect: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FinTrackTheme.colors
    val haptics = LocalHapticFeedback.current

    // In dark mode a card is nearly the same color as the bar would be, so the bar is a shade lighter
    // and outlined. In light mode it's white, lifted off the page by a shadow.
    val barColor = if (colors.isDark) colors.surfaceRaised else colors.surface
    val shadowColor = if (colors.isDark) Color.Black else Color(0x66000000)

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = TAB_BAR_MAX_WIDTH)
            .fillMaxWidth()
            .height(Metrics.tabBarHeight)
            .shadow(elevation = 14.dp, shape = Shapes.pill, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(Shapes.pill)
            .background(barColor)
            .border(width = 1.dp, color = colors.border, shape = Shapes.pill)
            .selectableGroup(),
    ) {
        val tabWidth = maxWidth / tabs.size

        // While a page that isn't a tab is open (selectedIndex is -1), the highlight stays where it
        // was and fades out, then fades back in when you return to a tab.
        var lastSelectedIndex by remember { mutableIntStateOf(selectedIndex.coerceAtLeast(0)) }
        SideEffect { if (selectedIndex >= 0) lastSelectedIndex = selectedIndex }
        val highlightIndex = if (selectedIndex >= 0) selectedIndex else lastSelectedIndex
        val highlightAlpha by animateFloatAsState(if (selectedIndex >= 0) 1f else 0f, Motion.short(), label = "tab highlight alpha")

        // The highlight glides to the selected tab on a spring. It's a soft glow rather than a solid
        // disc: strongest behind the icon, fading to nothing before its edge.
        val highlightOffset by animateDpAsState(tabWidth * highlightIndex, Motion.glide(), label = "tab highlight")
        val glow = colors.accent
        Box(
            modifier = Modifier
                .offset { IntOffset(highlightOffset.roundToPx(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .padding(HIGHLIGHT_INSET)
                .graphicsLayer { alpha = highlightAlpha }
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to glow.copy(alpha = HIGHLIGHT_CENTER_ALPHA),
                            0.5f to glow.copy(alpha = HIGHLIGHT_CENTER_ALPHA / 2),
                            1f to Color.Transparent,
                            center = center,
                            radius = size.maxDimension / 2,
                        ),
                    )
                },
        )

        Row(modifier = Modifier.fillMaxSize()) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    tab = tab,
                    isSelected = index == selectedIndex,
                    onClick = {
                        if (index != selectedIndex) haptics.step()
                        onSelect(index)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Tab(tab: TabItem, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val color by animateColorAsState(if (isSelected) colors.accent else colors.muted, Motion.short(), label = "tab color")

    Column(
        modifier = modifier
            .fillMaxHeight()
            // Inset from the top and bottom only: the label may use the tab's full width, which the
            // longest one ("Spendable") needs.
            .padding(vertical = HIGHLIGHT_INSET)
            .clip(Shapes.pill)
            .selectable(
                selected = isSelected,
                // No ripple: the sliding highlight is the feedback.
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(imageVector = tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))

        val density = LocalDensity.current
        val labelDensity = Density(density.density, fontScale = density.fontScale.coerceAtMost(LARGEST_LABEL_FONT_SCALE))
        CompositionLocalProvider(LocalDensity provides labelDensity) {
            // A wider font (Poppins, say) would push "Spendable" past its tab, so the label shrinks to fit.
            BasicText(
                text = tab.label,
                style = FinTrackTheme.type.tab,
                color = { color },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                autoSize = TextAutoSize.StepBased(minFontSize = SMALLEST_LABEL_SIZE, maxFontSize = FinTrackTheme.type.tab.fontSize, stepSize = 0.5.sp),
            )
        }
    }
}
