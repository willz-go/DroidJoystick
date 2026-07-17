package com.joystick.sender

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// ==========================================
// 1. DATA MODELS
// ==========================================

abstract class ControlButton(
    val id: String,
    val type: String,
    var row: Int,
    var col: Int,
    var rowSpan: Int = 1,
    var colSpan: Int = 1
) {
    open fun configToJson(): JSONObject {
        val json = JSONObject()
        json.put("id", id)
        json.put("type", type)
        json.put("row", row)
        json.put("col", col)
        json.put("rowSpan", rowSpan)
        json.put("colSpan", colSpan)
        return json
    }
}

class PlaceholderButton(id: String, row: Int, col: Int) : ControlButton(id, "placeholder", row, col)
class SwitchButton(id: String, row: Int, col: Int) : ControlButton(id, "switch", row, col)
class ThreewaySwitch(id: String, row: Int, col: Int) : ControlButton(id, "threeway_switch", row, col)
class Thumbstick(id: String, row: Int, col: Int) : ControlButton(id, "thumbstick", row, col, rowSpan = 2, colSpan = 2)

enum class Orientation { HORIZONTAL, VERTICAL }

class Slider(
    id: String, 
    row: Int, 
    col: Int, 
    val size: Int, 
    val orientation: Orientation = Orientation.HORIZONTAL,
    val min: Float = -100f,
    val max: Float = 100f
) : ControlButton(
    id, "slider", row, col,
    rowSpan = if (orientation == Orientation.VERTICAL) size else 1,
    colSpan = if (orientation == Orientation.VERTICAL) 1 else size
) {
    var currentValue by mutableFloatStateOf(0f)

    override fun configToJson(): JSONObject = super.configToJson().apply {
        put("orientation", orientation.name)
        put("size", size)
    }
}

// ==========================================
// 2. UI MANAGER
// ==========================================

class UIManager {
    val controls = mutableStateListOf<ControlButton>()

    fun initializeEmptyGrid() {
        controls.clear()
        
        val manualControls = listOf(
            Thumbstick("thumb_1", row = 0, col = 0),
            Slider("throttle_v", row = 0, col = 4, size = 3, orientation = Orientation.VERTICAL),
            Slider("pitch_h", row = 3, col = 4, size = 3, orientation = Orientation.HORIZONTAL),
            SwitchButton("fire_btn", row = 1, col = 2),
            ThreewaySwitch("flap_switch", row = 2, col = 2)
        )
        
        controls.addAll(manualControls)

        fun isOccupied(r: Int, c: Int): Boolean {
            return controls.any { ctrl ->
                r >= ctrl.row && r < ctrl.row + ctrl.rowSpan &&
                c >= ctrl.col && c < ctrl.col + ctrl.colSpan
            }
        }

        for (r in 0 until 4) {
            for (c in 0 until 8) {
                if (!isOccupied(r, c)) {
                    controls.add(PlaceholderButton("ph_${r}_${c}", r, c))
                }
            }
        }
    }
}

// ==========================================
// 3. UI
// ==========================================

class MainActivity : ComponentActivity() {
    private val uiManager = UIManager()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        uiManager.initializeEmptyGrid()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF121212)) {
                    DashboardScreen(uiManager)
                }
            }
        }
    }
}

@Composable
fun DashboardScreen(uiManager: UIManager) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        val cellWidth = maxWidth / 8
        val cellHeight = maxHeight / 4

        uiManager.controls.forEach { control ->
            Box(
                modifier = Modifier
                    .offset(x = cellWidth * control.col, y = cellHeight * control.row)
                    .width(cellWidth * control.colSpan)
                    .height(cellHeight * control.rowSpan)
                    .padding(4.dp)
            ) {
                RenderControlItem(control)
            }
        }
    }
}

@Composable
fun RenderControlItem(control: ControlButton) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1E1E1E), RoundedCornerShape(8.dp))
            .border(1.dp, Color.DarkGray, RoundedCornerShape(8.dp))
            .padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        when (control) {
            is Slider -> {
                if (control.orientation == Orientation.VERTICAL) {
                    VerticalSlider(
                        value = control.currentValue,
                        onValueChange = { control.currentValue = it },
                        min = control.min,
                        max = control.max
                    )
                } else {
                    Slider(
                        value = control.currentValue,
                        onValueChange = { control.currentValue = it },
                        valueRange = control.min..control.max,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            is Thumbstick -> Text("STICK", color = Color.White)
            is SwitchButton -> Text("SWITCH", color = Color.White)
            is ThreewaySwitch -> Text("3-WAY", color = Color.White)
            else -> Text("--", color = Color.Gray)
        }
    }
}

@Composable
fun VerticalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    min: Float,
    max: Float
) {
    val range = max - min
    val fraction = (value - min) / range

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    // Map drag Y position to value range
                    val newFraction = (1f - (change.position.y / size.height.toFloat())).coerceIn(0f, 1f)
                    onValueChange(min + (newFraction * range))
                }
            }
    ) {
        // Track: Centered in the middle
        Box(
            modifier = Modifier
                .width(8.dp)
                .fillMaxHeight()
                .align(Alignment.Center)
                .background(Color.DarkGray, RoundedCornerShape(4.dp))
        )
        
        // Thumb: Aligned TopCenter so our Y-offset moves it down from the top
        Box(
            modifier = Modifier
                .size(24.dp)
                .align(Alignment.TopCenter) // <--- THIS WAS MISSING
                .offset(y = (maxHeight - 24.dp) * (1f - fraction))
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
        )
    }
}