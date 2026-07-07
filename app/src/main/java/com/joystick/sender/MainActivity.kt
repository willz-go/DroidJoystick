package com.joystick.sender

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // A simple text view to verify the app is running on the phone
        val textView = TextView(this).apply {
            text = "Joystick App Initialized.\nWaiting for Sensor Setup..."
            textSize = 24f
            setPadding(32, 32, 32, 32)
        }
        setContentView(textView)

        // Initialize the Sensor Manager (We will hook into this later for Pitch/Roll)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        
        if (rotationSensor == null) {
            textView.text = "Error: This device lacks the required hardware sensors!"
        }
    }
}