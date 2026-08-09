package com.joystick.sender.layout

import androidx.compose.runtime.mutableStateListOf
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.Orientation
import com.joystick.sender.model.PlaceholderButton
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.Slider
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.model.Thumbstick

/**
 * Owns the dashboard layout: which controls exist and where they sit on the grid.
 *
 * This is the app's state holder. It survives recomposition because it is created once by
 * MainActivity and merely *read* by the composables. [controls] is a `mutableStateListOf`,
 * so adding or removing a control automatically redraws the dashboard.
 *
 * The layout is currently hard-coded in [initializeEmptyGrid]; this class is the seam where
 * loading a saved profile (JSON) or an in-app layout editor would plug in later.
 */
class UIManager {

    /** Every control on screen, real ones and auto-generated placeholders alike. */
    val controls = mutableStateListOf<ControlButton>()

    /**
     * Builds the default dashboard.
     *
     * Two phases, and the order matters:
     *  1. Place the real controls at their fixed coordinates.
     *  2. Sweep every cell of the grid and drop a [PlaceholderButton] into any cell that is
     *     not already covered by a real control. The overlap test has to account for spans —
     *     a 2x2 thumbstick at (0,0) occupies four cells, not one — hence the range check on
     *     both axes rather than a plain equality on row/col.
     */
    fun initializeEmptyGrid() {
        controls.clear()

        // --- Phase 1: the hand-authored layout -------------------------------------
        val manualControls = listOf(
            Thumbstick("thumb_1", row = 0, col = 0),
            Slider("throttle_v", row = 0, col = 4, size = 3, orientation = Orientation.VERTICAL),
            Slider("pitch_h", row = 3, col = 4, size = 3, orientation = Orientation.HORIZONTAL),
            // Column 2 holds the discrete controls, stacked: push button, on/off lever,
            // three-position lever.
            RegularButton("fire_btn", row = 0, col = 2),
            SwitchButton("gear_switch", row = 1, col = 2),
            ThreewaySwitch("flap_switch", row = 2, col = 2)
        )
        controls.addAll(manualControls)

        // --- Phase 2: fill every remaining cell with a placeholder ------------------
        for (r in 0 until GridSpec.ROWS) {
            for (c in 0 until GridSpec.COLS) {
                val isCellFree = controls.none { ctrl ->
                    r >= ctrl.row && r < ctrl.row + ctrl.rowSpan &&
                        c >= ctrl.col && c < ctrl.col + ctrl.colSpan
                }
                if (isCellFree) {
                    controls.add(PlaceholderButton("ph_${r}_${c}", r, c))
                }
            }
        }
    }
}
