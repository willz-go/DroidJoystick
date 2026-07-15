package com.joystick.sender

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    
    private lateinit var statusTextView: TextView

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // --- ROTATION VARIABLES ---
    private var rawYaw = 0f
    private var rawPitch = 0f
    private var rawRoll = 0f

    private var yawOffset = 0f
    private var pitchOffset = 0f
    private var rollOffset = 0f

    private var lastRegisteredYaw = 0f
    private var lastRegisteredPitch = 0f
    private var lastRegisteredRoll = 0f

    private var noiseThreshold = 0f

    // --- TRANSLATION VARIABLES ---
    private var posX = 0f
    private var posY = 0f
    private var posZ = 0f

    // Thumbstick variables
    private var currentZSpeedMultiplier = 0f // Ranges from -1.0 (backward) to 1.0 (forward)
    private val maxZSpeedCmPerSec = 50f      // At full deflection, move 50cm per second

    // Game loop for position integration
    private val handler = Handler(Looper.getMainLooper())
    private var lastTime = 0L

    // Strings to store separate UI updates
    private var rotationText = "Pitch: 0.00°\nYaw: 0.00°\nRoll: 0.00°"
    private var positionText = "X: 0.00cm\nY: 0.00cm\nZ: 0.00cm"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        
        statusTextView = TextView(this).apply {
            text = "Joystick App Initialized.\nWaiting for Sensor Setup..."
            textSize = 28f 
            gravity = Gravity.CENTER
            setPadding(32, 64, 32, 64) 
        }

        val resetRotationButton = Button(this).apply {
            text = "Reset Rotation"
            textSize = 20f
            setPadding(64, 32, 64, 32)
            
            setOnClickListener {
                yawOffset = rawYaw
                pitchOffset = rawPitch
                rollOffset = rawRoll
                
                lastRegisteredYaw = 0f
                lastRegisteredPitch = 0f
                lastRegisteredRoll = 0f
                
                updateUI()
            }
        }

        val resetPositionButton = Button(this).apply {
            text = "Reset Position"
            textSize = 20f
            setPadding(64, 32, 64, 32)
            
            setOnClickListener {
                posX = 0f
                posY = 0f
                posZ = 0f
                
                positionText = "X: 0.00cm\nY: 0.00cm\nZ: 0.00cm"
                updateUI()
            }
        }

        val noiseFilterLabel = TextView(this).apply {
            text = "Rotation Noise Filter: 0.00°"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 8)
        }

        val noiseFilterSlider = SeekBar(this).apply {
            max = 50 
            progress = 0
            setPadding(64, 8, 64, 32)
            
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    noiseThreshold = progress / 50f
                    noiseFilterLabel.text = "Rotation Noise Filter: ${"%.2f".format(noiseThreshold)}°"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        val thumbstickLabel = TextView(this).apply {
            text = "Z-Axis Control"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 8)
        }

        // Calculate a reasonable size for the thumbstick (roughly 200dp x 200dp)
        val density = resources.displayMetrics.density
        val joystickSizePx = (200 * density).toInt()

        val thumbstick = ThumbstickView(this).apply {
            layoutParams = LinearLayout.LayoutParams(joystickSizePx, joystickSizePx).apply {
                topMargin = 16
                bottomMargin = 64
            }
            onStickMoved = { x, y ->
                // y comes back as -1.0 (down) to 1.0 (up). 
                currentZSpeedMultiplier = y
            }
        }

        // Assemble Layout
        mainLayout.addView(statusTextView)
        mainLayout.addView(resetRotationButton)
        mainLayout.addView(resetPositionButton)
        mainLayout.addView(noiseFilterLabel)
        mainLayout.addView(noiseFilterSlider)
        mainLayout.addView(thumbstickLabel)
        mainLayout.addView(thumbstick) // Add our custom view to the bottom
        
        val scrollView = ScrollView(this).apply {
            addView(mainLayout)
        }
        
        setContentView(scrollView)

        // Initialize Sensors (Only Rotation now!)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        
        if (rotationSensor == null) {
            statusTextView.text = "Error: This device lacks the required hardware sensors!"
        }
    }

    private val positionUpdater = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val dt = (now - lastTime) / 1000f
            lastTime = now

            // If the stick is currently being pushed
            if (currentZSpeedMultiplier != 0f) {
                // Calculate distance moved this frame: speed * time
                posZ += (currentZSpeedMultiplier * maxZSpeedCmPerSec) * dt
                
                positionText = """
                    X : ${"%.2f".format(posX)} cm
                    Y : ${"%.2f".format(posY)} cm
                    Z : ${"%.2f".format(posZ)} cm
                """.trimIndent()
                
                updateUI()
            }
            // Re-run this loop every 16ms (~60 FPS)
            handler.postDelayed(this, 16)
        }
    }

    override fun onResume() {
        super.onResume()
        rotationSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        
        // Start the physics game loop
        lastTime = System.currentTimeMillis()
        handler.post(positionUpdater)
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        
        // Stop the physics loop to save battery when app is minimized
        handler.removeCallbacks(positionUpdater)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR) return

        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        rawYaw = (orientationAngles[0] * 180 / PI).toFloat()
        rawPitch = (orientationAngles[1] * 180 / PI).toFloat()
        rawRoll = (orientationAngles[2] * 180 / PI).toFloat()

        val currentYaw = normalizeAngle(rawYaw - yawOffset)
        val currentPitch = normalizeAngle(rawPitch - pitchOffset)
        val currentRoll = normalizeAngle(rawRoll - rollOffset)

        if (abs(angleDifference(currentYaw, lastRegisteredYaw)) >= noiseThreshold) {
            lastRegisteredYaw = currentYaw
        }
        if (abs(angleDifference(currentPitch, lastRegisteredPitch)) >= noiseThreshold) {
            lastRegisteredPitch = currentPitch
        }
        if (abs(angleDifference(currentRoll, lastRegisteredRoll)) >= noiseThreshold) {
            lastRegisteredRoll = currentRoll
        }

        rotationText = """
            Pitch : ${"%.2f".format(lastRegisteredPitch)}°
            Yaw   : ${"%.2f".format(lastRegisteredYaw)}°
            Roll  : ${"%.2f".format(lastRegisteredRoll)}°
        """.trimIndent()
        
        updateUI()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun updateUI() {
        statusTextView.text = """
            Sensors Active!
            ------------------
            $rotationText
            ------------------
            $positionText
        """.trimIndent()
    }

    private fun angleDifference(a: Float, b: Float): Float {
        return normalizeAngle(a - b)
    }

    private fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > 180f) a -= 360f
        while (a < -180f) a += 360f
        return a
    }

    /**
     * A lightweight custom View that draws a thumbstick.
     * It handles touch events, restrains the stick to a circle, 
     * snaps back to center on release, and outputs X/Y multipliers (-1.0 to 1.0).
     */
    inner class ThumbstickView(context: Context) : View(context) {
        private val basePaint = Paint().apply { 
            color = Color.parseColor("#333333") // Dark gray base
            style = Paint.Style.FILL 
        }
        private val hatPaint = Paint().apply { 
            color = Color.parseColor("#AAAAAA") // Light gray hat
            style = Paint.Style.FILL 
        }
        
        private var centerX = 0f
        private var centerY = 0f
        private var baseRadius = 0f
        private var hatRadius = 0f
        
        // Current coordinates of the stick
        private var hatX = 0f
        private var hatY = 0f
        
        // Callback to send data back to MainActivity
        var onStickMoved: ((Float, Float) -> Unit)? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            centerX = w / 2f
            centerY = h / 2f
            baseRadius = Math.min(w, h) / 2.5f // Base circle slightly smaller than bounds
            hatRadius = baseRadius / 2.5f      // Thumbpad size
            
            // Start at center
            hatX = centerX
            hatY = centerY
        }

        override fun onDraw(canvas: Canvas) {
            // Draw outer bounds
            canvas.drawCircle(centerX, centerY, baseRadius, basePaint)
            // Draw thumb stick
            canvas.drawCircle(hatX, hatY, hatRadius, hatPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // CRITICAL: Stop the ScrollView from hijacking our vertical swipes!
            parent.requestDisallowInterceptTouchEvent(true)
            
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    // Calculate distance from center
                    val dx = event.x - centerX
                    val dy = event.y - centerY
                    val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    
                    if (distance <= baseRadius) {
                        // Finger is inside the circle, stick follows exactly
                        hatX = event.x
                        hatY = event.y
                    } else {
                        // Finger is outside the circle, constrain stick to the edge
                        val ratio = baseRadius / distance
                        hatX = centerX + dx * ratio
                        hatY = centerY + dy * ratio
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Snap back to center on release
                    hatX = centerX
                    hatY = centerY
                    
                    // Allow the ScrollView to scroll normally again
                    parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            
            // Calculate normalized output (-1.0 to 1.0)
            // Note: Standard screen coordinates have Y increasing downward.
            // We flip the Y calculation so pushing UP equals positive (+1.0).
            val normalizedX = (hatX - centerX) / baseRadius
            val normalizedY = -(hatY - centerY) / baseRadius 
            
            // Send the data out
            onStickMoved?.invoke(normalizedX, normalizedY)
            
            // Request a redraw of the canvas to update graphics
            invalidate()
            return true
        }
    }
}