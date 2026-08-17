package com.joystick.sender.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.PI
import kotlin.math.abs

/** An immutable rotation reading, in degrees. */
private const val LOG_TAG = "SensorAPP"

data class RotationSnapshot(
    val yaw: Float,
    val pitch: Float,
    val roll: Float
)

/**
 * Reads device orientation from the motion sensors and publishes it as a [RotationSnapshot].
 *
 * Ported from `PoC.bkp`, and the maths is **deliberately verbatim** — same sensor, same
 * conversion, same filter — so that any axis weirdness on the device can be compared against
 * a known-good reference before anything is "corrected".
 *
 * ## Known caveat: landscape
 *
 * `SensorManager.getOrientation` reports angles relative to the device's **natural**
 * orientation. The PoC ran unlocked; this app is locked to `USER_LANDSCAPE`, so pitch and
 * roll are effectively swapped compared to the PoC's output, and the two permitted landscape
 * directions invert their signs relative to each other. Fixing that means
 * `remapCoordinateSystem` driven by the display rotation — deliberately NOT done yet, because
 * guessing at it is indistinguishable from a sensor bug. Tune on-device against this baseline.
 *
 * ## Threading
 *
 * Sensor callbacks are delivered to a dedicated [HandlerThread], not the main looper as in
 * the PoC. The UI thread now drives a whole dashboard of touch controls at 60fps and should
 * not also be doing matrix maths at sensor rate.
 *
 * [orientation] is published as a single immutable object rather than three separate
 * `@Volatile` floats: three fields could be read across an update and mix yaw from one
 * sample with pitch from the next.
 */
class RotationSource(context: Context) : SensorEventListener {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    /**
     * Game rotation vector: drift-corrected and, unlike the plain rotation vector, free of
     * magnetometer input — so it is not thrown off by nearby metal or magnets.
     */
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    /**
     * False when the device has no suitable sensor.
     *
     * `TYPE_GAME_ROTATION_VECTOR` is a composite sensor that needs a gyroscope, so it is
     * genuinely absent on plenty of hardware. **Every consumer must check this**: without
     * it there are no readings at all, and a consumer that does not check will quietly
     * publish a frozen (0, 0, 0) instead of failing.
     */
    val isAvailable: Boolean get() = rotationSensor != null

    /** The most recent reading. Written on the sensor thread, read by the streaming loop. */
    @Volatile
    var orientation: RotationSnapshot = RotationSnapshot(0f, 0f, 0f)
        private set

    // Scratch buffers reused every event to avoid allocating at sensor rate.
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Last values that passed the noise filter. These are what actually get published.
    private var lastRegisteredYaw = 0f
    private var lastRegisteredPitch = 0f
    private var lastRegisteredRoll = 0f

    private var sensorThread: HandlerThread? = null
    private var loggedFirstReading = false

    /**
     * How many things currently need readings.
     *
     * There are two independent consumers — the OpenTrack stream and a
     * [com.joystick.sender.model.SensorControl] on the dashboard — with unrelated
     * lifetimes. Counting holders rather than exposing a bare start/stop means neither has
     * to know the other exists, and whichever finishes first cannot switch the sensor off
     * underneath the other.
     *
     * Guarded because holders acquire from different threads: the dashboard from the main
     * thread, the OpenTrack loop from a coroutine on Dispatchers.IO.
     */
    private var holders = 0

    /** Registers for readings if this is the first holder. Pair with [release]. */
    @Synchronized
    fun acquire() {
        holders++
        if (holders > 1) return

        val sensor = rotationSensor ?: run {
            Log.w(LOG_TAG, "acquire(): no TYPE_GAME_ROTATION_VECTOR on this device; " +
                "there will be no readings and every axis will stay at 0")
            return
        }
        if (sensorThread != null) return

        Log.i(LOG_TAG, "registering for rotation readings (holders=$holders)")
        val thread = HandlerThread("rotation-sensor").apply { start() }
        sensorThread = thread
        sensorManager.registerListener(
            this,
            sensor,
            SensorManager.SENSOR_DELAY_GAME,
            Handler(thread.looper)
        )
    }

    /**
     * Drops one hold, unregistering once the last one goes.
     *
     * Releasing the sensor is a meaningful battery saving, so it is done as soon as nothing
     * needs it — but not one moment earlier.
     */
    @Synchronized
    fun release() {
        if (holders == 0) return
        holders--
        if (holders > 0) return

        Log.i(LOG_TAG, "last holder released; unregistering rotation sensor")
        sensorManager.unregisterListener(this)
        sensorThread?.quitSafely()
        sensorThread = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR) return

        // Quaternion -> rotation matrix -> Euler angles, then radians to degrees.
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        val currentYaw = normalizeAngle((orientationAngles[0] * 180 / PI).toFloat())
        val currentPitch = normalizeAngle((orientationAngles[1] * 180 / PI).toFloat())
        val currentRoll = normalizeAngle((orientationAngles[2] * 180 / PI).toFloat())

        // Noise filter: commit an axis only once it has moved further than the threshold.
        // Read once per event so a mid-event change of the setting cannot split a sample.
        // At the default threshold of 0 every sample passes, matching the PoC's default.
        val threshold = rotationNoiseThreshold
        if (abs(angleDifference(currentYaw, lastRegisteredYaw)) >= threshold) {
            lastRegisteredYaw = currentYaw
        }
        if (abs(angleDifference(currentPitch, lastRegisteredPitch)) >= threshold) {
            lastRegisteredPitch = currentPitch
        }
        if (abs(angleDifference(currentRoll, lastRegisteredRoll)) >= threshold) {
            lastRegisteredRoll = currentRoll
        }

        orientation = RotationSnapshot(
            yaw = lastRegisteredYaw,
            pitch = lastRegisteredPitch,
            roll = lastRegisteredRoll
        )

        // One line, once, so `adb logcat -s SensorAPP` confirms readings are actually
        // flowing rather than leaving a frozen zero indistinguishable from a dead sensor.
        if (!loggedFirstReading) {
            loggedFirstReading = true
            Log.i(LOG_TAG, "first rotation reading: yaw=$lastRegisteredYaw " +
                "pitch=$lastRegisteredPitch roll=$lastRegisteredRoll")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** Shortest signed arc between two angles, so 179° and -179° are 2° apart, not 358°. */
private fun angleDifference(a: Float, b: Float): Float = normalizeAngle(a - b)

/**
 * Wraps an angle into -180..180.
 *
 * `internal` rather than private because [com.joystick.sender.model.SensorControl] needs the
 * same wrap when expressing an angle relative to a re-centred datum, and two copies of this
 * would be two things to keep in step.
 */
internal fun normalizeAngle(angle: Float): Float {
    var a = angle
    while (a > 180f) a -= 360f
    while (a < -180f) a += 360f
    return a
}
