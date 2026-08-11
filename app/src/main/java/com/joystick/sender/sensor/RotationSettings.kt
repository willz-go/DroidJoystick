package com.joystick.sender.sensor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/** Largest noise-filter threshold the UI offers, in degrees. Matches the PoC's range. */
const val MAX_NOISE_THRESHOLD_DEGREES = 1f

/** Discrete positions on the noise-filter slider, matching the PoC's 0..50 SeekBar. */
const val NOISE_THRESHOLD_STEPS = 50

/**
 * Deadband applied to the rotation angles, in degrees.
 *
 * An angle is only committed once it has moved further than this from the last committed
 * value, which stops a phone sitting still from jittering the stream. `0` disables it, which
 * is the default and matches the PoC's initial state.
 *
 * Set from the app configuration dialog. This is Compose state so the slider stays in sync,
 * and it is read from the sensor thread — safe, because snapshot state reads are thread-safe
 * and a frame late here is of no consequence.
 */
var rotationNoiseThreshold by mutableFloatStateOf(0f)
