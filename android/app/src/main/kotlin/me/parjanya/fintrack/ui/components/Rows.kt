// Rows that go inside cards: a label with its value, a setting with a switch, a row that leads
// somewhere, and a progress meter.

package me.parjanya.fintrack.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes

/**
 * A label at the left and its value at the right: "Limit … $3,000.00".
 *
 * @param isAmount the value is money, so it uses equal-width digits and hides with Hide amounts
 * @param detail a smaller gray line under the label
 */
@Composable
fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    isAmount: Boolean = false,
    isStrong: Boolean = false,
    valueColor: Color = FinTrackTheme.colors.text,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val weight = if (isStrong) FontWeight.SemiBold else FontWeight.Normal

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = type.body.copy(fontWeight = weight), color = if (isStrong) colors.text else colors.muted)
            if (detail != null) Text(text = detail, style = type.caption, color = colors.faint)
        }
        if (isAmount) {
            AmountText(text = value, style = type.rowNumber.copy(fontWeight = if (isStrong) FontWeight.SemiBold else FontWeight.Medium), color = valueColor)
        } else {
            Text(text = value, style = type.body.copy(fontWeight = weight), color = valueColor, textAlign = TextAlign.End)
        }
    }
}

/** A setting that is on or off, with One UI's switch at the right. The whole row is the switch. */
@Composable
fun SwitchRow(
    title: String,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val haptics = LocalHapticFeedback.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .toggleable(
                value = isOn,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { nowOn ->
                    haptics.toggle(nowOn)
                    onChange(nowOn)
                },
            )
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) Icon(imageVector = icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = type.rowTitle, color = colors.text)
            if (detail != null) Text(text = detail, style = type.secondary, color = colors.faint)
        }
        Switch(
            checked = isOn,
            onCheckedChange = null, // the row handles the tap
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.surface,
                uncheckedTrackColor = colors.axisLine,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** A row that leads somewhere or does something: an icon, a title, a gray line, and a chevron. */
@Composable
fun ActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    titleColor: Color = FinTrackTheme.colors.text,
    showChevron: Boolean = true,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) Icon(imageVector = icon, contentDescription = null, tint = if (titleColor == colors.text) colors.muted else titleColor, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = type.rowTitle, color = titleColor)
            if (detail != null) Text(text = detail, style = type.secondary, color = colors.faint)
        }
        if (value != null) Text(text = value, style = type.body, color = colors.accent)
        if (showChevron) Icon(imageVector = FinTrackIcons.Next, contentDescription = null, tint = colors.faint, modifier = Modifier.size(18.dp))
    }
}

/**
 * A progress meter: how much of something is used. It fills itself in when it first appears.
 *
 * @param fraction 0 to 1
 * @param description read by a screen reader: "Credit used"
 */
@Composable
fun Meter(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = FinTrackTheme.colors.accent,
    height: Dp = 8.dp,
) {
    val colors = FinTrackTheme.colors
    val target = fraction.coerceIn(0f, 1f)

    val filled = remember { Animatable(0f) }
    LaunchedEffect(target) { filled.animateTo(target, Motion.medium()) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(Shapes.pill)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }
            .drawBehind {
                drawRect(colors.track)
                drawRoundRect(color, size = Size(size.width * filled.value, size.height), cornerRadius = CornerRadius(size.height / 2))
            },
    )
}
