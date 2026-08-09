package com.joystick.sender.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.joystick.sender.layout.GridSpec
import com.joystick.sender.layout.UIManager

/**
 * The whole screen: a fixed [GridSpec.ROWS] x [GridSpec.COLS] grid of control tiles.
 *
 * The grid is NOT a LazyGrid or a Row/Column nest — it is absolute positioning. Every cell
 * is exactly 1/8 of the available width by 1/4 of the available height, and each control is
 * placed by offsetting it `col` cells right and `row` cells down, then sized by its span.
 * That choice is deliberate: controls overlap multiple cells (a 2x2 thumbstick, a 3-cell
 * slider), and absolute placement handles that with no nesting or measurement passes.
 *
 * Because [UIManager.controls] is a Compose snapshot list, adding or moving a control here
 * would recompose automatically.
 */
@Composable
fun DashboardScreen(uiManager: UIManager) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        // Cell size is derived from the actual screen, so the layout adapts to any device.
        val cellWidth = maxWidth / GridSpec.COLS
        val cellHeight = maxHeight / GridSpec.ROWS

        uiManager.controls.forEach { control ->
            Box(
                modifier = Modifier
                    // Top-left corner of the control's first cell.
                    .offset(x = cellWidth * control.col, y = cellHeight * control.row)
                    // Extent, in whole cells.
                    .width(cellWidth * control.colSpan)
                    .height(cellHeight * control.rowSpan)
                    // Gutter between neighbouring tiles.
                    .padding(4.dp)
            ) {
                RenderControlItem(control)
            }
        }
    }
}
