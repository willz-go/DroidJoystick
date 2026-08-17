package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.joystick.sender.sensor.RotationSnapshot
import com.joystick.sender.sensor.normalizeAngle
import kotlin.math.roundToInt

/** The i16 span a sensor axis is mapped onto. Full range, negative to positive. */
const val SENSOR_AXIS_MIN = -32768
const val SENSOR_AXIS_MAX = 32767

/**
 * A single-cell control driven by the device's own orientation.
 *
 * ## What goes on the wire is an axis, not an angle
 *
 * The three fields carry **axis positions spanning the whole i16 range**, not degrees.
 * 0° sits at axis centre and ±180° reaches the ends, mapped linearly. The angles survive
 * only as the needle display on the tile — nothing downstream ever sees a degree.
 *
 * The mapping is applied to the **float** reading and rounded once, at the end. Quantising
 * to whole degrees first and scaling afterwards would throw away almost all of the
 * resolution the sensor actually provides: 360 distinct positions instead of 65536.
 *
 * ## Noise filtering is inherited, not reimplemented
 *
 * [RotationSource.orientation] is already the filtered snapshot — it only advances when an
 * axis moves further than `rotationNoiseThreshold`. Reading it here means the sensor
 * control and the OpenTrack stream are smoothed identically, and a change to the setting
 * takes effect on both at once.
 *
 * ## Re-centring
 *
 * A quick double-tap calls [recenter], which captures the current pose as the new zero.
 * Values are then the *arc from that pose*, wrapped through ±180, so holding the phone
 * still immediately after a re-centre reads 0 on all three axes. This is the same idea as
 * OpenTrack's "Center" — the operator picks a comfortable neutral instead of being tied to
 * whatever magnetic north happens to be.
 *
 * ## One per layout
 *
 * There is only one device orientation, so a second sensor control would stream identical
 * values under another name. The server rejects a layout containing two (`DUPLICATE_SENSOR`)
 * and so does [com.joystick.sender.net.tcp.parseLayout].
 *
 * ## It disables OpenTrack
 *
 * While one of these is on the dashboard the rotation data is a controller input, and the
 * app refuses to also forward it to OpenTrack — see `OptionsMenuDialog`.
 */
class SensorControl(
    id: String,
    row: Int,
    col: Int,
    /**
     * Reads the current orientation. A lambda rather than a `RotationSource`, so this
     * control carries no Android dependency and its axis mapping can be exercised off a
     * device.
     */
    private val readOrientation: () -> RotationSnapshot
) : ControlButton(id, ControlType.SENSOR, row, col) {

    // Compose state so the needles repaint when a re-centre moves the datum.
    private var yawOffset by mutableFloatStateOf(0f)
    private var pitchOffset by mutableFloatStateOf(0f)
    private var rollOffset by mutableFloatStateOf(0f)

    /** Degrees from the current datum, wrapped to ±180. For display only. */
    val yawAngle: Float get() = normalizeAngle(readOrientation().yaw - yawOffset)
    val pitchAngle: Float get() = normalizeAngle(readOrientation().pitch - pitchOffset)
    val rollAngle: Float get() = normalizeAngle(readOrientation().roll - rollOffset)

    /** What actually goes on the wire: the angle mapped onto the full i16 range. */
    val yawAxis: Int get() = angleToAxis(yawAngle)
    val pitchAxis: Int get() = angleToAxis(pitchAngle)
    val rollAxis: Int get() = angleToAxis(rollAngle)

    /**
     * Makes the current pose the new zero.
     *
     * Reads all three axes from one snapshot rather than three separate property reads, so
     * a sensor event landing mid-call cannot datum the axes against different instants.
     */
    fun recenter() {
        val now = readOrientation()
        yawOffset = now.yaw
        pitchOffset = now.pitch
        rollOffset = now.roll
    }
}

/**
 * Maps a wrapped angle onto the i16 axis range.
 *
 * Rounds exactly once, from the float, so the sensor's precision survives as far as the
 * wire. Clamped because ±180 maps to ±32767 and the negative end of i16 reaches one
 * further; nothing should ever emit a value the receiver cannot hold.
 */
fun angleToAxis(degrees: Float): Int =
    (degrees / 180f * SENSOR_AXIS_MAX)
        .roundToInt()
        .coerceIn(SENSOR_AXIS_MIN, SENSOR_AXIS_MAX)
