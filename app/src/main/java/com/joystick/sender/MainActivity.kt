package com.joystick.sender

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView
import kotlin.math.PI

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    
    // Make the TextView a class property so we can update it constantly
    private lateinit var statusTextView: TextView

    // Pre-allocate memory for the math arrays to avoid garbage collection stutter
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        statusTextView = TextView(this).apply {
            text = "Joystick App Initialized.\nWaiting for Sensor Setup..."
            textSize = 32f // Made slightly larger to read from a distance
            setPadding(32, 32, 32, 32)
        }
        setContentView(statusTextView)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        
        if (rotationSensor == null) {
            statusTextView.text = "Error: This device lacks the required hardware sensors!"
        }
    }

    override fun onResume() {
        super.onResume()
        // Start listening to the hardware when the app is on screen.
        // SENSOR_DELAY_GAME requests updates roughly every 20ms (50 FPS).
        rotationSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        // Stop listening when minimized to save battery!
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR) return

        // 1. Convert the raw hardware quaternion into a 3x3 rotation matrix
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

        // 2. Extract the Euler angles (Yaw, Pitch, Roll) in radians
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        // 3. Convert radians to degrees for human readability
        val yaw = (orientationAngles[0] * 180 / PI).toFloat()
        val pitch = (orientationAngles[1] * 180 / PI).toFloat()
        val roll = (orientationAngles[2] * 180 / PI).toFloat()

        // 4. Print it to the screen
        statusTextView.text = """
            Sensors Active!
            ------------------
            Pitch : $pitch°
            Yaw   : $yaw°
            Roll  : $roll°
        """.trimIndent()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Required by the interface, but we don't need to do anything here for our use case.
    }
}