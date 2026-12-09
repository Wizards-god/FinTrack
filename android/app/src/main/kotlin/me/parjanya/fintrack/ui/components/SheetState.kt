// The state of a bottom sheet that opens straight to full height, the way every FinTrack sheet but the
// transaction one does. Material3 1.5 deprecated rememberModalBottomSheetState(skipPartiallyExpanded = true)
// in favour of rememberBottomSheetState, where "never half open" is spelled as the values the sheet may rest at.

package me.parjanya.fintrack.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable

/**
 * A sheet state that rests only hidden or fully open, never half open. It starts hidden, so the sheet
 * slides up when shown, as before. [confirmValueChange] can veto a change (to keep a busy sheet open).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullHeightSheetState(confirmValueChange: (SheetValue) -> Boolean = { true }): SheetState =
    rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = confirmValueChange,
    )
