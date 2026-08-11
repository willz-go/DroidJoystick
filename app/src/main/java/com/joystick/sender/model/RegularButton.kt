package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A momentary push button occupying a single grid cell.
 *
 * This is the odd one out among the discrete controls: it does **not** latch. It reads `1`
 * only while a finger is held down and returns to `0` the instant the finger lifts — the
 * same relationship [Thumbstick] has to [Slider] (spring-return vs. latching).
 *
 * Emits `1` while pressed, `0` at rest — see [value].
 */
class RegularButton(id: String, row: Int, col: Int) : ControlButton(id, ControlType.BUTTON, row, col) {

    /** `true` only while a finger is down on the tile. Compose state. */
    var isPressed by mutableStateOf(false)

    /** The number this control puts on the wire: 1 while held, 0 otherwise. */
    val value: Int
        get() = if (isPressed) 1 else 0
}
