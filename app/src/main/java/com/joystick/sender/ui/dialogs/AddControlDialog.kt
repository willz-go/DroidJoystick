package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.layout.SLIDER_MIN_SIZE
import com.joystick.sender.layout.UIManager
import com.joystick.sender.model.ControlType
import com.joystick.sender.model.Orientation
import com.joystick.sender.model.PlaceholderButton

/**
 * Shown when the two-finger hold lands on an **empty cell**.
 *
 * Lets the user pick a control type and, for the types whose footprint can vary, its size.
 * The tapped placeholder is the new control's **top-left anchor**; it grows right and down
 * from there.
 *
 * ## How the size limits are worked out
 *
 * Placeholders count as free space, real controls and the grid edges do not. Width and
 * height trade off against each other — a region might allow 1x8 or 4x1 but not 4x8 — so
 * there is no single "maximum size". Instead each type is offered only the freedom it can
 * actually use:
 *
 *  - `SINGLE_CELL` types always fit (the anchor itself is free) and get no size picker.
 *  - `FIXED_2X2` (thumbstick) is offered only when a free 2x2 area exists.
 *  - `LENGTH` (slider) gets an orientation choice, each direction enabled only if it has
 *    room, and a length stepper bounded by the free run in that direction.
 */
@Composable
fun AddControlDialog(
    uiManager: UIManager,
    anchor: PlaceholderButton,
    onDismiss: () -> Unit
) {
    val row = anchor.row
    val col = anchor.col

    // Free space available from this anchor, measured once per composition of the dialog.
    val maxHorizontal = uiManager.maxColSpanAt(row, col)
    val maxVertical = uiManager.maxRowSpanAt(row, col, colSpan = 1)
    val thumbstickFits = uiManager.canPlace(row, col, rowSpan = 2, colSpan = 2)
    val horizontalSliderFits = maxHorizontal >= SLIDER_MIN_SIZE
    val verticalSliderFits = maxVertical >= SLIDER_MIN_SIZE

    var selectedType by remember { mutableStateOf<ControlType?>(null) }
    var orientation by remember {
        mutableStateOf(
            if (horizontalSliderFits) Orientation.HORIZONTAL else Orientation.VERTICAL
        )
    }
    var requestedSize by remember { mutableIntStateOf(SLIDER_MIN_SIZE) }

    // The length limit depends on the chosen axis, so the user's requested length is
    // re-clamped on every read rather than stored pre-clamped — switching orientation must
    // not silently keep a length that no longer fits.
    val sliderMax = if (orientation == Orientation.HORIZONTAL) maxHorizontal else maxVertical
    val sliderSize = requestedSize.coerceIn(SLIDER_MIN_SIZE, maxOf(SLIDER_MIN_SIZE, sliderMax))

    /** Why a type cannot be placed here, or `null` if it can. */
    fun blockedReason(type: ControlType): String? = when (type.sizing) {
        ControlType.Sizing.SINGLE_CELL -> null
        ControlType.Sizing.FIXED_2X2 ->
            if (thumbstickFits) null else "Needs a free 2x2 area"
        ControlType.Sizing.LENGTH ->
            if (horizontalSliderFits || verticalSliderFits) null
            else "Needs $SLIDER_MIN_SIZE free cells in a row or column"
    }

    val chosen = selectedType
    val canAdd = chosen != null && blockedReason(chosen) == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add control") },
        text = {
            // Landscape leaves very little vertical room, so the body scrolls.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Empty cell at row $row, column $col",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                // Placeholders are generated, not placed, so they are excluded here.
                ControlType.values().filter { it.isAddable }.forEach { type ->
                    TypeOption(
                        type = type,
                        selected = type == chosen,
                        blockedReason = blockedReason(type),
                        onSelect = { selectedType = type }
                    )
                }

                // Slider is the only type with anything left to configure.
                if (chosen?.sizing == ControlType.Sizing.LENGTH) {
                    Spacer(Modifier.height(12.dp))
                    Text("Orientation", fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OrientationOption(
                            label = "Horizontal",
                            selected = orientation == Orientation.HORIZONTAL,
                            enabled = horizontalSliderFits,
                            onSelect = { orientation = Orientation.HORIZONTAL }
                        )
                        Spacer(Modifier.width(8.dp))
                        OrientationOption(
                            label = "Vertical",
                            selected = orientation == Orientation.VERTICAL,
                            enabled = verticalSliderFits,
                            onSelect = { orientation = Orientation.VERTICAL }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Length (max $sliderMax)", fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { requestedSize = sliderSize - 1 },
                            enabled = sliderSize > SLIDER_MIN_SIZE
                        ) { Text("-") }
                        Text(
                            text = "$sliderSize cells",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        OutlinedButton(
                            onClick = { requestedSize = sliderSize + 1 },
                            enabled = sliderSize < sliderMax
                        ) { Text("+") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canAdd,
                onClick = {
                    uiManager.addControl(
                        type = chosen!!,
                        row = row,
                        col = col,
                        sliderSize = sliderSize,
                        sliderOrientation = orientation
                    )
                    onDismiss()
                }
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** One selectable control type, greyed out with a reason when it will not fit. */
@Composable
private fun TypeOption(
    type: ControlType,
    selected: Boolean,
    blockedReason: String?,
    onSelect: () -> Unit
) {
    val enabled = blockedReason == null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Column {
            Text(
                text = type.displayName,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            if (blockedReason != null) {
                Text(
                    text = blockedReason,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** One slider axis choice, disabled when there is not enough room that way. */
@Composable
private fun OrientationOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Text(
            text = label,
            fontSize = 13.sp,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}
