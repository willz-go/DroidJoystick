package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A two-position latching lever occupying a single grid cell.
 *
 * Flipped NORTH (up) it is on, flipped SOUTH (down) it is off. It **latches**: the position
 * is kept when the finger lifts. Default is south / off.
 *
 * Emits `1` when on and `0` when off — see [value].
 */
class SwitchButton(id: String, row: Int, col: Int) : ControlButton(id, ControlType.SWITCH, row, col) {

    /** `true` = lever is north / on. Compose state, so flipping it redraws the tile. */
    var isOn by mutableStateOf(false)

    /** The number this control puts on the wire: 1 when on, 0 when off. */
    val value: Int
        get() = if (isOn) 1 else 0
}
