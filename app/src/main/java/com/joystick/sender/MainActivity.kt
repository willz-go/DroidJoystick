package com.joystick.sender

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/**
 * The base Data Model for all UI components.
 * Pure data class - contains absolutely no Android View or Compose drawing logic.
 */
abstract class ControlButton(
    val id: String,
    val type: String,
    var row: Int,
    var col: Int,
    var rowSpan: Int = 1,
    var colSpan: Int = 1
) {
    /**
     * Serializes the base properties to a JSONObject.
     * Subclasses will override this, call super.configToJson(), and append their specific data.
     */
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

/**
 * A dummy placeholder representing an empty grid cell.
 */
class PlaceholderButton(id: String, row: Int, col: Int) : 
    ControlButton(id, "placeholder", row, col)

/**
 * Standard toggle switch (ON/OFF).
 */
class SwitchButton(id: String, row: Int, col: Int, var initialState: Boolean = false) : 
    ControlButton(id, "switch", row, col) {
    override fun configToJson(): JSONObject {
        return super.configToJson().apply {
            put("initialState", initialState)
        }
    }
}

/**
 * Three-way toggle switch (e.g., -1, 0, 1 for flaps or landing gear).
 */
class ThreewaySwitch(id: String, row: Int, col: Int, var defaultPosition: Int = 0) : 
    ControlButton(id, "threeway_switch", row, col) {
    override fun configToJson(): JSONObject {
        return super.configToJson().apply {
            put("defaultPosition", defaultPosition)
        }
    }
}

/**
 * Analog slider (e.g., Throttle). Often needs to span multiple rows or columns.
 */
class Slider(id: String, row: Int, col: Int, rowSpan: Int, colSpan: Int) : 
    ControlButton(id, "slider", row, col, rowSpan, colSpan)

/**
 * 2-Axis thumbstick. Needs a larger area to be usable (e.g., 2x2 or 3x3 span).
 */
class Thumbstick(id: String, row: Int, col: Int, rowSpan: Int, colSpan: Int) : 
    ControlButton(id, "thumbstick", row, col, rowSpan, colSpan)


/**
 * UIManager acts as the "Brain" of the UI.
 * It holds the list of controls and handles the logic for exporting profiles.
 */
class UIManager {
    // mutableStateListOf tells Compose to automatically redraw the UI if we add/remove items here!
    val controls = mutableStateListOf<ControlButton>()

    /**
     * Populates the grid with 32 placeholders (4 rows x 8 columns).
     */
    fun initializeEmptyGrid() {
        controls.clear()
        for (r in 0 until 4) {
            for (c in 0 until 8) {
                // Unique ID based on grid coordinates
                controls.add(PlaceholderButton("ph_${r}_${c}", r, c))
            }
        }
    }

    /**
     * Converts the entire current layout state into a formatted JSON string.
     */
    fun exportProfileToJson(): String {
        val root = JSONObject()
        val controlsArray = JSONArray()
        
        controls.forEach { control ->
            controlsArray.put(control.configToJson())
        }
        
        root.put("profileName", "Custom Profile 1")
        root.put("gridRows", 4)
        root.put("gridCols", 8)
        root.put("controls", controlsArray)
        
        // Return beautifully formatted JSON with an indent of 4 spaces
        return root.toString(4) 
    }
}

/**
 * The main entry point. We define the UI completely in Compose here.
 */
class MainActivity : ComponentActivity() {
    private val uiManager = UIManager()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 1. Lock Orientation to Landscape natively
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE

        // 2. Setup initial grid state
        uiManager.initializeEmptyGrid()

        // 3. Render the Declarative UI
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // Surface provides the base background color
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF121212) // Deep dark gray
                ) {
                    DashboardScreen(uiManager)
                }
            }
        }
    }
}

/**
 * The core Grid Renderer.
 * Instead of dealing with complex LazyGrid spans, we use BoxWithConstraints.
 * This allows us to perfectly calculate the width of 1/8th of the screen 
 * and absolute-position the items based on their row, col, rowSpan, and colSpan!
 */
@Composable
fun DashboardScreen(uiManager: UIManager) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(8.dp) // Slight padding from screen edges
    ) {
        // Calculate exact dimensions for a single 1x1 cell
        val cellWidth = maxWidth / 8
        val cellHeight = maxHeight / 4

        // Loop through the data models and draw a box for each
        uiManager.controls.forEach { control ->
            Box(
                modifier = Modifier
                    // Absolute positioning mathematically mapped to the grid
                    .offset(
                        x = cellWidth * control.col, 
                        y = cellHeight * control.row
                    )
                    // Sizing based on span attributes
                    .width(cellWidth * control.colSpan)
                    .height(cellHeight * control.rowSpan)
                    .padding(4.dp) // Gap between cells
            ) {
                // Route to the specific UI drawer based on the model type
                RenderControlItem(control)
            }
        }
    }
}

/**
 * A routing function that looks at the Data Model and draws the corresponding UI.
 */
@Composable
fun RenderControlItem(control: ControlButton) {
    when (control) {
        is PlaceholderButton -> {
            // Draws a dashed outline with "--" text for empty cells
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.dp, 
                        color = Color.DarkGray, 
                        shape = RoundedCornerShape(8.dp)
                    )
                    .background(Color(0xFF1E1E1E), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "--",
                    color = Color.Gray,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        
        is SwitchButton -> {
            // Future implementation: Draw a real Switch UI reading the SwitchButton model
        }
        
        // ... (Other control renderers will be added here later)
    }
}