package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A three-position latching lever occupying a single grid cell — e.g. flaps up / neutral /
 * down. It **latches**: the position is kept when the finger lifts.
 *
 * North emits `+1`, neutral emits `0`, south emits `-1`. Default is neutral.
 *
 * Unlike [SwitchButton] this cannot be represented by a boolean, so it stores a
 * [SwitchPosition] and reads the emitted number straight off the enum.
 */
class ThreewaySwitch(id: String, row: Int, col: Int) :
    ControlButton(id, ControlType.THREEWAY_SWITCH, row, col) {

    /** Where the lever currently sits. Compose state, so moving it redraws the tile. */
    var position by mutableStateOf(SwitchPosition.NEUTRAL)

    /** The number this control puts on the wire: +1 north, 0 neutral, -1 south. */
    val value: Int
        get() = position.value
}
