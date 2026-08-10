package com.joystick.sender.ui.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.Orientation
import com.joystick.sender.ui.theme.AppColors

/** Diameter of the draggable knob. */
private val KNOB_SIZE = 24.dp

/** Thickness of the rail the knob slides along. */
private val RAIL_THICKNESS = 8.dp

/**
 * A latching one-dimensional axis, drawn from scratch rather than using Material's Slider
 * (which does not support a vertical orientation).
 *
 * Stateless / "hoisted": it renders whatever [value] it is given and reports the new value
 * through [onValueChange]. The model (`Slider.currentValue`) is the single owner of state.
 *
 * How a touch becomes a value:
 *  - the gesture gives an absolute touch position inside the control (`change.position`);
 *  - that is divided by the control's length to get a 0..1 fraction, clamped to that range
 *    so dragging past the end just saturates;
 *  - for VERTICAL the fraction is inverted (`1f - ...`), because screen Y grows downward
 *    while the operator expects the top of the rail to be the maximum;
 *  - finally the fraction is mapped onto [min]..[max].
 *
 * Note this jumps the knob straight to the touch point (absolute), unlike the thumbstick
 * which accumulates deltas (relative).
 *
 * @param orientation which axis the slider runs along; also selects the gesture detector.
 *                    It is the `pointerInput` key, so changing it rebuilds the handler.
 */
@Composable
fun CustomSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    min: Float,
    max: Float,
    orientation: Orientation
) {
    val range = max - min
    // 0f = bottom/left end of travel, 1f = top/right end. Drives the knob position.
    val fraction = (value - min) / range

    // The gesture block below outlives recomposition — `pointerInput` restarts only when its
    // key changes, and `orientation` is a poor key because every horizontal slider shares it.
    // A lambda captured directly inside the block would therefore go stale when Compose reused
    // this slot for a different slider, and the drag would end up driving the *other* control.
    // rememberUpdatedState keeps the long-lived block calling the current lambda instead.
    val onFractionChanged by rememberUpdatedState<(Float) -> Unit> { newFraction ->
        onValueChange(min + newFraction * (max - min))
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(orientation) {
                if (orientation == Orientation.VERTICAL) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val f = (1f - (change.position.y / size.height.toFloat())).coerceIn(0f, 1f)
                        onFractionChanged(f)
                    }
                } else {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val f = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onFractionChanged(f)
                    }
                }
            }
    ) {
        // Numeric readout in the corner of the tile.
        Text(
            text = value.toInt().toString(),
            modifier = Modifier.align(Alignment.BottomStart).padding(2.dp),
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.6f)
        )

        if (orientation == Orientation.VERTICAL) {
            // Rail: a thin vertical bar down the middle.
            Box(
                modifier = Modifier
                    .width(RAIL_THICKNESS)
                    .fillMaxHeight()
                    .align(Alignment.Center)
                    .background(AppColors.Track, RoundedCornerShape(RAIL_THICKNESS / 2))
            )
            // Knob: anchored at the top, pushed DOWN as the fraction decreases, hence
            // `(1f - fraction)`. Travel is shortened by the knob size so it stays inside.
            Box(
                modifier = Modifier
                    .size(KNOB_SIZE)
                    .align(Alignment.TopCenter)
                    .offset(y = (maxHeight - KNOB_SIZE) * (1f - fraction))
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(KNOB_SIZE / 2))
            )
        } else {
            // Rail: a thin horizontal bar across the middle.
            Box(
                modifier = Modifier
                    .height(RAIL_THICKNESS)
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .background(AppColors.Track, RoundedCornerShape(RAIL_THICKNESS / 2))
            )
            // Knob: anchored at the left, pushed RIGHT as the fraction grows.
            Box(
                modifier = Modifier
                    .size(KNOB_SIZE)
                    .align(Alignment.CenterStart)
                    .offset(x = (maxWidth - KNOB_SIZE) * fraction)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(KNOB_SIZE / 2))
            )
        }
    }
}
