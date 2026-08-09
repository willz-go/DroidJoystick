package com.joystick.sender.model

/**
 * Axis along which a one-dimensional control (currently only [Slider]) travels.
 *
 * This is our own enum on purpose — do not confuse it with
 * `androidx.compose.foundation.gestures.Orientation`, which is a Compose internal type.
 */
enum class Orientation { HORIZONTAL, VERTICAL }
