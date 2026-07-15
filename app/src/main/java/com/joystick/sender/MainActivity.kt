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
import android.widget.EditText
import android.app.AlertDialog
import android.text.InputType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * MainActivity: The heart of the Android client.
 * This class handles sensor data capture, UI updates, the physics game loop for translation,
 * and the custom view for the thumbstick.
 */
class MainActivity : Activity(), SensorEventListener {

    // Manages system sensors
    private lateinit var sensorManager: SensorManager
    // Sensor object for device rotation (Game Rotation Vector is best for smooth motion)
    private var rotationSensor: Sensor? = null
    
    private lateinit var statusTextView: TextView
    private lateinit var rotationTextView: TextView
    private lateinit var positionTextView: TextView

    // Mathematical matrices for converting vector data to Euler angles (Pitch/Yaw/Roll)
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Raw sensor outputs
    private var rawYaw = 0f
    private var rawPitch = 0f
    private var rawRoll = 0f

    // Offsets used to "recenter" the gyroscope so the current orientation becomes 0,0,0
    private var yawOffset = 0f
    private var pitchOffset = 0f
    private var rollOffset = 0f

    // Last recorded values (used to check if movement is significant enough to register)
    private var lastRegisteredYaw = 0f
    private var lastRegisteredPitch = 0f
    private var lastRegisteredRoll = 0f

    // The threshold used for our noise filter (prevents jitter when the phone is still)
    private var noiseThreshold = 0f

    // Translational positions in centimeters
    private var posX = 0f
    private var posY = 0f
    private var posZ = 0f

    // UDP Server configuration
    private var server_ip = ""
    private var server_port = 0

    // Multiplier (-1.0 to 1.0) indicating how far the thumbstick is pushed
    private var currentZSpeedMultiplier = 0f 
    // Speed constant for Z movement: how many cm per second at max deflection
    private val maxZSpeedCmPerSec = 50f      

    // Handler allows us to run a code block every 16ms (60fps)
    private val handler = Handler(Looper.getMainLooper())
    // Tracks the time difference (delta time) between frames to keep physics constant
    private var lastTime = 0L

    // Strings used to cache text displayed in the UI to minimize redundant string formatting
    private var rotationText = "Pitch: 0.00°\nYaw: 0.00°\nRoll: 0.00°"
    private var positionText = "X: 0.00cm\nY: 0.00cm\nZ: 0.00cm"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // dp conversion ensures the UI looks consistent across all phone screen sizes
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#121212")) // Premium dark theme background
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }

        statusTextView = TextView(this).apply {
            text = "STATUS: INITIALIZING"
            textSize = 14f
            setTextColor(Color.parseColor("#4CAF50")) // Success Green
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }

        // Reusable function to create stylish rounded "cards" for our stats
        fun createStatCard(title: String): TextView {
            return TextView(this@MainActivity).apply {
                text = title
                textSize = 15f
                setTextColor(Color.parseColor("#E0E0E0"))
                setPadding(dp(16), dp(16), dp(16), dp(16))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#1E1E1E")) // Slightly lighter gray
                    cornerRadius = dp(12).toFloat()
                }
                // layoutParams match parent width to fill their side of the panel
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(12))
                }
            }
        }

        rotationTextView = createStatCard("Rotation\n\n$rotationText")
        positionTextView = createStatCard("Position\n\n$positionText")

        // Right Panel (Vertical stack for cards)
        val rightPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(rotationTextView)
            addView(positionTextView)
        }

        val thumbstickLabel = TextView(this).apply {
            text = "Z-Axis Thruster"
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }

        // Slightly smaller thumbstick to fit comfortably in a side-by-side layout
        val joystickSizePx = dp(150)
        val thumbstick = ThumbstickView(this).apply {
            layoutParams = LinearLayout.LayoutParams(joystickSizePx, joystickSizePx).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
            onStickMoved = { x, y ->
                // Updating Z speed multiplier based on thumb deflection (-1.0 to 1.0)
                currentZSpeedMultiplier = y
            }
        }

        // Left Panel (Vertical stack for thumbstick)
        val leftPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            addView(thumbstickLabel)
            addView(thumbstick)
        }

        // Main Horizontal Split Layout wrapping left and right panels
        val splitLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(16)
            }
            addView(leftPanel)
            addView(rightPanel)
        }

        val buttonLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Reusable function for standardizing button styles
        fun createStyledButton(label: String, action: () -> Unit): Button {
            return Button(this@MainActivity).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#37474F")) // Slate gray
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(4), 0, dp(4), dp(24))
                }
                setOnClickListener { action() }
            }
        }

        val resetRotationButton = createStyledButton("Reset Rotation") {
            yawOffset = rawYaw
            pitchOffset = rawPitch
            rollOffset = rawRoll
            lastRegisteredYaw = 0f
            lastRegisteredPitch = 0f
            lastRegisteredRoll = 0f
            updateUI()
        }

        val resetPositionButton = createStyledButton("Reset Position") {
            posX = 0f
            posY = 0f
            posZ = 0f
            positionText = "X: 0.00cm\nY: 0.00cm\nZ: 0.00cm"
            updateUI()
        }

        val setServerButton = createStyledButton("Set Server") {
            val dialogLayout = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(8), dp(24), dp(8))
            }

            val ipInput = EditText(this@MainActivity).apply {
                hint = "IP Address (e.g., 192.168.1.100)"
                setText(server_ip)
            }

            val portInput = EditText(this@MainActivity).apply {
                hint = "Port (e.g., 4242)"
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(if (server_port == 0) "" else server_port.toString())
            }

            dialogLayout.addView(ipInput)
            dialogLayout.addView(portInput)

            AlertDialog.Builder(this@MainActivity)
                .setTitle("Target Server Setup")
                .setView(dialogLayout)
                .setPositiveButton("Save") { _, _ ->
                    server_ip = ipInput.text.toString().trim()
                    server_port = portInput.text.toString().toIntOrNull() ?: 0
                    updateStatusText()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        buttonLayout.addView(setServerButton)
        buttonLayout.addView(resetRotationButton)
        buttonLayout.addView(resetPositionButton)

        val noiseFilterLabel = TextView(this).apply {
            text = "Rotation Noise Filter: 0.00°"
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }

        val noiseFilterSlider = SeekBar(this).apply {
            max = 50 
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(16), 0, dp(16), dp(32))
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    noiseThreshold = progress / 50f
                    noiseFilterLabel.text = "Rotation Noise Filter: ${"%.2f".format(noiseThreshold)}°"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        // Assemble the final vertical root layout
        rootLayout.addView(statusTextView)
        rootLayout.addView(splitLayout) // Add the new left/right layout
        rootLayout.addView(buttonLayout)
        rootLayout.addView(noiseFilterLabel)
        rootLayout.addView(noiseFilterSlider)
        
        // Wrap everything in a ScrollView to prevent UI overflow on smaller screens
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            addView(rootLayout)
        }
        setContentView(scrollView)

        // Initialize Sensor hardware
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        
        updateStatusText()
    }

    private fun updateStatusText() {
        val baseText = if (rotationSensor == null) {
            statusTextView.setTextColor(Color.parseColor("#F44336")) // Error Red
            "ERROR: REQUIRED SENSORS MISSING!"
        } else {
            statusTextView.setTextColor(Color.parseColor("#4CAF50")) // Success Green
            "STATUS: SENSORS ACTIVE"
        }
        
        val serverText = if (server_ip.isNotEmpty() && server_port > 0) {
            " | Server: $server_ip:$server_port"
        } else {
            " | Server: Not Set"
        }
        
        statusTextView.text = baseText + serverText
    }

    private val positionUpdater = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val dt = (now - lastTime) / 1000f // Delta time in seconds
            lastTime = now

            // Integration: If stick is pushed, move the virtual position
            if (currentZSpeedMultiplier != 0f) {
                posZ += (currentZSpeedMultiplier * maxZSpeedCmPerSec) * dt
                
                positionText = """
                    X : ${"%.2f".format(posX)} cm
                    Y : ${"%.2f".format(posY)} cm
                    Z : ${"%.2f".format(posZ)} cm
                """.trimIndent()
                
                updateUI()
            }
            // Repeat this loop every 16ms (roughly 60 FPS)
            handler.postDelayed(this, 16)
        }
    }

    override fun onResume() {
        super.onResume()
        // Start listening to the sensor
        rotationSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        // Start the physics loop
        lastTime = System.currentTimeMillis()
        handler.post(positionUpdater)
    }

    override fun onPause() {
        super.onPause()
        // Stop sensor to save power
        sensorManager.unregisterListener(this)
        // Kill the loop to prevent memory/CPU leak
        handler.removeCallbacks(positionUpdater)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR) return

        // Process rotation data
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        rawYaw = (orientationAngles[0] * 180 / PI).toFloat()
        rawPitch = (orientationAngles[1] * 180 / PI).toFloat()
        rawRoll = (orientationAngles[2] * 180 / PI).toFloat()

        // Apply recenter offsets
        val currentYaw = normalizeAngle(rawYaw - yawOffset)
        val currentPitch = normalizeAngle(rawPitch - pitchOffset)
        val currentRoll = normalizeAngle(rawRoll - rollOffset)

        // Noise Filter implementation: only update if movement is greater than threshold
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

    // Helper to refresh the screen text
    private fun updateUI() {
        // Because we split the layout, we update the TextViews independently now
        rotationTextView.text = "Rotation\n\n$rotationText"
        positionTextView.text = "Position\n\n$positionText"
    }

    // Mathematical utility to calculate shortest arc between two angles
    private fun angleDifference(a: Float, b: Float): Float {
        return normalizeAngle(a - b)
    }

    // Normalizes an angle into the range of -180 to 180
    private fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > 180f) a -= 360f
        while (a < -180f) a += 360f
        return a
    }

    /**
     * A visual thumbstick control implemented as a custom view.
     * Captures thumb drag coordinates to calculate directional deflection.
     */
    inner class ThumbstickView(context: Context) : View(context) {
        // Aesthetic styling
        private val basePaint = Paint().apply { 
            color = Color.parseColor("#333333") 
            style = Paint.Style.FILL 
        }
        private val hatPaint = Paint().apply { 
            color = Color.parseColor("#AAAAAA") 
            style = Paint.Style.FILL 
        }
        
        // Geometry for centering and radius
        private var centerX = 0f
        private var centerY = 0f
        private var baseRadius = 0f
        private var hatRadius = 0f
        
        // Current finger position
        private var hatX = 0f
        private var hatY = 0f
        
        // Callback to transmit movement (-1.0 to 1.0)
        var onStickMoved: ((Float, Float) -> Unit)? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            centerX = w / 2f
            centerY = h / 2f
            baseRadius = Math.min(w, h) / 2.5f 
            hatRadius = baseRadius / 2.5f      
            
            hatX = centerX
            hatY = centerY
        }

        override fun onDraw(canvas: Canvas) {
            // Draw background circle
            canvas.drawCircle(centerX, centerY, baseRadius, basePaint)
            // Draw draggable thumb
            canvas.drawCircle(hatX, hatY, hatRadius, hatPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // Stop parent ScrollView from handling touches so we can control the stick
            parent.requestDisallowInterceptTouchEvent(true)
            
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    // Check if finger is within the base radius
                    val dx = event.x - centerX
                    val dy = event.y - centerY
                    val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    
                    if (distance <= baseRadius) {
                        hatX = event.x
                        hatY = event.y
                    } else {
                        // Constrain movement to the edge of the circle
                        val ratio = baseRadius / distance
                        hatX = centerX + dx * ratio
                        hatY = centerY + dy * ratio
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Reset to center
                    hatX = centerX
                    hatY = centerY
                    parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            
            // Calculate multipliers (-1.0 to 1.0)
            val normalizedX = (hatX - centerX) / baseRadius
            val normalizedY = -(hatY - centerY) / baseRadius 
            
            onStickMoved?.invoke(normalizedX, normalizedY)
            
            // Request redraw
            invalidate()
            return true
        }
    }
}