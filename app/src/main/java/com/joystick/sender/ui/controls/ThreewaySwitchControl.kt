package com.joystick.sender.ui.controls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.SwitchPosition
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.ui.theme.AppColors

/** Width of the lever handle. */
private val HANDLE_WIDTH = 30.dp

/** Height of the lever handle. Shorter than the two-way handle to leave room for 3 detents. */
private val HANDLE_HEIGHT = 16.dp

/** Thickness of the vertical rail the handle travels along. */
private val RAIL_THICKNESS = 8.dp

/**
 * A three-position latching lever: NORTH emits +1, NEUTRAL emits 0, SOUTH emits -1.
 *
 * The interaction is **absolute**, not incremental: whichever vertical third of the tile
 * you touch is the detent the lever moves to. That applies to both a tap and a drag, which
 * is why the same [positionAt] helper serves both — dragging slides the lever through the
 * detents under your finger, and a tap jumps straight to one.
 *
 * Incremental stepping (each flick moves one detent) was the alternative, but a per-frame
 * drag delta would race through all three positions in a single gesture. Absolute mapping
 * also matches how `CustomSlider` reads touch position, keeping the two consistent.
 */
@Composable
fun CustomThreewaySwitch(control: ThreewaySwitch) {
    // 0f = handle at the top (north), 0.5f = centre (neutral), 1f = bottom (south).
    val travel by animateFloatAsState(
        targetValue = when (control.position) {
            SwitchPosition.NORTH -> 0f
            SwitchPosition.NEUTRAL -> 0.5f
            SwitchPosition.SOUTH -> 1f
        },
        label = "threewayTravel"
    )

    BoxWithConstraints(
        // Fill the whole tile so the touch target is the tile, not just the thin lever.
        modifier = Modifier
            .fillMaxSize()
            // Keyed on the model, not Unit: if Compose reuses this slot for a different
            // switch, the handlers must be rebuilt or they would keep driving the old one.
            .pointerInput(control) {
                detectTapGestures { offset ->
                    control.position = positionAt(offset.y, size.height.toFloat())
                }
            }
            .pointerInput(control) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    control.position = positionAt(change.position.y, size.height.toFloat())
                }
            }
    ) {
        // Rail.
        Box(
            modifier = Modifier
                .width(RAIL_THICKNESS)
                .fillMaxHeight()
                .align(Alignment.Center)
                .background(AppColors.Track, RoundedCornerShape(RAIL_THICKNESS / 2))
        )

        // Detent marks at all three rest positions.
        ThreewayDetent(Modifier.align(Alignment.TopCenter))
        ThreewayDetent(Modifier.align(Alignment.Center))
        ThreewayDetent(Modifier.align(Alignment.BottomCenter))

        // Handle. Anchored at the top and pushed down by the travel fraction.
        // Neutral is dimmed; either committed direction lights up.
        Box(
            modifier = Modifier
                .width(HANDLE_WIDTH)
                .height(HANDLE_HEIGHT)
                .align(Alignment.TopCenter)
                .offset(y = (maxHeight - HANDLE_HEIGHT) * travel)
                .background(
                    if (control.position == SwitchPosition.NEUTRAL) AppColors.Inactive
                    else AppColors.Active,
                    RoundedCornerShape(5.dp)
                )
        )

        // Readout shows the emitted number, signed so north and south are distinguishable.
        Text(
            text = if (control.value > 0) "+${control.value}" else control.value.toString(),
            modifier = Modifier.align(Alignment.BottomStart).padding(2.dp),
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}

/**
 * Maps a touch's vertical position onto a detent by splitting the control into thirds.
 *
 * Top third -> NORTH, middle -> NEUTRAL, bottom -> SOUTH. Touches outside the control
 * (which a drag can produce) clamp to the nearest end rather than falling through.
 */
private fun positionAt(y: Float, height: Float): SwitchPosition {
    if (height <= 0f) return SwitchPosition.NEUTRAL
    val fraction = (y / height).coerceIn(0f, 1f)
    return when {
        fraction < 1f / 3f -> SwitchPosition.NORTH
        fraction < 2f / 3f -> SwitchPosition.NEUTRAL
        else -> SwitchPosition.SOUTH
    }
}

/** A short tick mark showing where the lever comes to rest. */
@Composable
private fun ThreewayDetent(modifier: Modifier) {
    Box(
        modifier = modifier
            .width(HANDLE_WIDTH)
            .height(2.dp)
            .background(AppColors.Detent, RoundedCornerShape(1.dp))
    )
}
