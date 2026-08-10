package com.joystick.sender.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.joystick.sender.layout.GridSpec
import com.joystick.sender.layout.UIManager
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.PlaceholderButton
import com.joystick.sender.ui.dialogs.AddControlDialog
import com.joystick.sender.ui.dialogs.EditControlDialog
import com.joystick.sender.ui.gestures.twoFingerHold

/**
 * The whole screen: a fixed [GridSpec.ROWS] x [GridSpec.COLS] grid of control tiles.
 *
 * The grid is NOT a LazyGrid or a Row/Column nest — it is absolute positioning. Every cell
 * is exactly 1/8 of the available width by 1/4 of the available height, and each control is
 * placed by offsetting it `col` cells right and `row` cells down, then sized by its span.
 * That choice is deliberate: controls overlap multiple cells (a 2x2 thumbstick, a 3-cell
 * slider), and absolute placement handles that with no nesting or measurement passes.
 *
 * Because [UIManager.controls] is a Compose snapshot list, adding or deleting a control
 * through the edit dialogs redraws the grid automatically.
 */
@Composable
fun DashboardScreen(uiManager: UIManager) {
    // Which tile the user is editing, or null when no dialog is open. This is transient UI
    // state, not layout, so it lives here rather than in UIManager — a dialog left open
    // across a config change is not worth preserving.
    var editTarget by remember { mutableStateOf<ControlButton?>(null) }
    val haptics = LocalHapticFeedback.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        // Cell size is derived from the actual screen, so the layout adapts to any device.
        val cellWidth = maxWidth / GridSpec.COLS
        val cellHeight = maxHeight / GridSpec.ROWS

        // key() is load-bearing, not decoration. Without it Compose identifies each tile by
        // its position in the loop, so adding or deleting a control — which reorders the
        // list — lets a slot be reused for a *different* control. Anything cached in that
        // slot (a pointerInput handler, an animation) would then still be wired to the
        // control that used to live there: dragging one slider moved another. Keying on the
        // id makes a tile's identity follow its control.
        uiManager.controls.forEach { control ->
            key(control.id) {
                Box(
                    modifier = Modifier
                        // Top-left corner of the control's first cell.
                        .offset(x = cellWidth * control.col, y = cellHeight * control.row)
                        // Extent, in whole cells.
                        .width(cellWidth * control.colSpan)
                        .height(cellHeight * control.rowSpan)
                        // Gutter between neighbouring tiles.
                        .padding(4.dp)
                        // Applied after the padding so the gesture area matches the visible
                        // tile, and outside RenderControlItem so it sees pointer events
                        // before the control's own gestures do. Keyed on the model instance,
                        // so a control deleted and re-added under the same generated id
                        // still rebuilds the handler.
                        .twoFingerHold(key = control) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            editTarget = control
                        }
                ) {
                    RenderControlItem(control)
                }
            }
        }

        // An empty cell offers "add", anything else offers "delete". Dialogs render in their
        // own window, so emitting them inside the grid does not affect its layout.
        when (val target = editTarget) {
            null -> Unit

            is PlaceholderButton -> AddControlDialog(
                uiManager = uiManager,
                anchor = target,
                onDismiss = { editTarget = null }
            )

            else -> EditControlDialog(
                control = target,
                onDelete = {
                    uiManager.deleteControl(target)
                    editTarget = null
                },
                onDismiss = { editTarget = null }
            )
        }
    }
}
