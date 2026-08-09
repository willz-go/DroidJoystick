package com.joystick.sender.model

/**
 * A physical lever detent, using compass vocabulary: flipping the lever up is NORTH,
 * down is SOUTH, and the centre rest position is NEUTRAL.
 *
 * [value] is exactly what gets emitted for that position, so the UI never has to translate
 * between "where the lever sits" and "what number goes on the wire".
 */
enum class SwitchPosition(val value: Int) {
    SOUTH(-1),
    NEUTRAL(0),
    NORTH(1)
}
