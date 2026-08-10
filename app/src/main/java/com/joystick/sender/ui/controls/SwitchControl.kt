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
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.ui.theme.AppColors

/** Width of the lever handle. */
private val HANDLE_WIDTH = 30.dp

/** Height of the lever handle — a squat rounded bar, so it does not read as a slider knob. */
private val HANDLE_HEIGHT = 20.dp

/** Thickness of the vertical rail the handle travels along. */
private val RAIL_THICKNESS = 8.dp

/**
 * A two-position latching lever: flip NORTH for on, SOUTH for off.
 *
 * Two ways to operate it, because a lever should feel like a lever but a tile should still
 * be tappable:
 *  - **Flick** — a vertical drag in either direction throws the lever that way. Only the
 *    *sign* of the drag matters, so a short flick is enough; you do not have to drag the
 *    handle all the way to the end like a slider.
 *  - **Tap** — anywhere on the tile toggles it.
 *
 * The two gesture detectors are stacked as separate `pointerInput` modifiers. They do not
 * fight each other: `detectTapGestures` gives up as soon as the pointer travels past touch
 * slop, which is the exact moment `detectVerticalDragGestures` takes over.
 *
 * The handle position is animated rather than snapped, so a flip is legible at a glance
 * even when the operator's eyes are elsewhere.
 */
@Composable
fun CustomSwitch(control: SwitchButton) {
    // 0f = handle at the top (north / on), 1f = at the bottom (south / off).
    // Animating the fraction, not the state, keeps the model instantaneous for the network
    // layer while the visuals catch up.
    val travel by animateFloatAsState(
        targetValue = if (control.isOn) 0f else 1f,
        label = "switchTravel"
    )

    BoxWithConstraints(
        // Fill the whole tile so the touch target is the tile, not just the thin lever.
        modifier = Modifier
            .fillMaxSize()
            // Keyed on the model, not Unit: if Compose reuses this slot for a different
            // switch, the handlers must be rebuilt or they would keep driving the old one.
            .pointerInput(control) {
                detectTapGestures { control.isOn = !control.isOn }
            }
            .pointerInput(control) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    // Negative dy is up the screen, i.e. north.
                    if (dragAmount < 0f) control.isOn = true
                    if (dragAmount > 0f) control.isOn = false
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

        // Detent marks at the two rest positions.
        SwitchDetent(Modifier.align(Alignment.TopCenter))
        SwitchDetent(Modifier.align(Alignment.BottomCenter))

        // Handle. Anchored at the top and pushed down by the travel fraction, so the
        // available run is the tile height minus the handle's own height.
        Box(
            modifier = Modifier
                .width(HANDLE_WIDTH)
                .height(HANDLE_HEIGHT)
                .align(Alignment.TopCenter)
                .offset(y = (maxHeight - HANDLE_HEIGHT) * travel)
                .background(
                    if (control.isOn) AppColors.Active else AppColors.Inactive,
                    RoundedCornerShape(6.dp)
                )
        )

        // Readout shows the emitted number, matching the other controls.
        Text(
            text = control.value.toString(),
            modifier = Modifier.align(Alignment.BottomStart).padding(2.dp),
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}

/** A short tick mark showing where the lever comes to rest. */
@Composable
private fun SwitchDetent(modifier: Modifier) {
    Box(
        modifier = modifier
            .width(HANDLE_WIDTH)
            .height(2.dp)
            .background(AppColors.Detent, RoundedCornerShape(1.dp))
    )
}
