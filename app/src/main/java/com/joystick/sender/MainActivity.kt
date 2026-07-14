package com.joystick.sender

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    
    private lateinit var statusTextView: TextView

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Variables to store the latest raw angles
    private var rawYaw = 0f
    private var rawPitch = 0f
    private var rawRoll = 0f

    // Variables to store the offsets for recentering
    private var yawOffset = 0f
    private var pitchOffset = 0f
    private var rollOffset = 0f

    // Variables to store the last registered angles (for the noise filter)
    private var lastRegisteredYaw = 0f
    private var lastRegisteredPitch = 0f
    private var lastRegisteredRoll = 0f

    // Variable for the noise filter threshold (0.0 to 1.0)
    private var noiseThreshold = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 1. Create a vertical layout to hold our UI elements and center them
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        
        // 2. Create the text view
        statusTextView = TextView(this).apply {
            text = "Joystick App Initialized.\nWaiting for Sensor Setup..."
            textSize = 32f 
            gravity = Gravity.CENTER // Center the text within itself
            setPadding(32, 32, 32, 64) // Added extra padding at the bottom to separate from button
        }

        // 3. Create the Recenter Button
        val recenterButton = Button(this).apply {
            text = "Recenter"
            textSize = 24f
            setPadding(64, 32, 64, 32)
            
            // What happens when the button is clicked:
            setOnClickListener {
                yawOffset = rawYaw
                pitchOffset = rawPitch
                rollOffset = rawRoll
                
                // Reset our registered angles to 0 instantly
                lastRegisteredYaw = 0f
                lastRegisteredPitch = 0f
                lastRegisteredRoll = 0f
            }
        }

        // 3.5. Create Noise Filter UI (Label and Slider)
        val noiseFilterLabel = TextView(this).apply {
            text = "Noise Filter: 0.00°"
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 8)
        }

        val noiseFilterSlider = SeekBar(this).apply {
            max = 50 // Represents 0.0 to 1.0 degrees (divided by 50)
            progress = 0
            setPadding(64, 8, 64, 32)
            
            // Listen for changes on the slider
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    noiseThreshold = progress / 50f
                    noiseFilterLabel.text = "Noise Filter: ${"%.2f".format(noiseThreshold)}°"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        // 4. Add the UI elements to the layout, and set the layout as the screen
        mainLayout.addView(statusTextView)
        mainLayout.addView(recenterButton)
        mainLayout.addView(noiseFilterLabel)
        mainLayout.addView(noiseFilterSlider)
        setContentView(mainLayout)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        
        if (rotationSensor == null) {
            statusTextView.text = "Error: This device lacks the required hardware sensors!"
        }
    }

    override fun onResume() {
        super.onResume()
        rotationSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR) return

        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        // 1. Get raw angles as Floats
        rawYaw = (orientationAngles[0] * 180 / PI).toFloat()
        rawPitch = (orientationAngles[1] * 180 / PI).toFloat()
        rawRoll = (orientationAngles[2] * 180 / PI).toFloat()

        // 2. Apply the offsets to get current relative angle
        val currentYaw = normalizeAngle(rawYaw - yawOffset)
        val currentPitch = normalizeAngle(rawPitch - pitchOffset)
        val currentRoll = normalizeAngle(rawRoll - rollOffset)

        // 2.5 Apply Relative Noise Filter (Hysteresis)
        if (abs(angleDifference(currentYaw, lastRegisteredYaw)) >= noiseThreshold) {
            lastRegisteredYaw = currentYaw
        }
        if (abs(angleDifference(currentPitch, lastRegisteredPitch)) >= noiseThreshold) {
            lastRegisteredPitch = currentPitch
        }
        if (abs(angleDifference(currentRoll, lastRegisteredRoll)) >= noiseThreshold) {
            lastRegisteredRoll = currentRoll
        }

        // 3. Format the floats to 2 decimal places for a clean UI
        val pitchStr = "%.2f".format(lastRegisteredPitch)
        val yawStr = "%.2f".format(lastRegisteredYaw)
        val rollStr = "%.2f".format(lastRegisteredRoll)

        // 4. Print it to the screen
        statusTextView.text = """
            Sensors Active!
            ------------------
            Pitch : $pitchStr°
            Yaw   : $yawStr°
            Roll  : $rollStr°
        """.trimIndent()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    /**
     * Calculates the shortest angular distance between two angles, 
     * handling the -180/180 wraparound.
     */
    private fun angleDifference(a: Float, b: Float): Float {
        return normalizeAngle(a - b)
    }

    /**
     * Ensures that subtracting the offset doesn't cause the angle to go beyond -180 or +180 degrees.
     * Example: If you are at 170 degrees and offset by -20, it wraps around properly instead of breaking.
     */
    private fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > 180f) a -= 360f
        while (a < -180f) a += 360f
        return a
    }
}