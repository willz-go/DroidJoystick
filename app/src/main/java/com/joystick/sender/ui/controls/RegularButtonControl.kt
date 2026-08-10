package com.joystick.sender.ui.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.RegularButton
import com.joystick.sender.ui.theme.AppColors

/** Inset between the tile edge and the button face. */
private val FACE_INSET = 6.dp

/**
 * A momentary push button — reads `1` while held, `0` the moment the finger lifts.
 *
 * The whole tile is the touch target, with an arcade-style round face drawn inside it so it
 * is obviously a button and not a lever.
 *
 * The press lifecycle comes from `detectTapGestures(onPress = ...)`. `tryAwaitRelease()`
 * suspends until the finger lifts **or** the gesture is cancelled (the system steals the
 * pointer, the finger slides off, the app is backgrounded mid-press). Both outcomes fall
 * through to the same line, which is exactly what we want: there is no path where the
 * button gets stuck reporting `1` after the finger is gone. That matters more here than for
 * any other control — a jammed fire button is a real failure mode.
 */
@Composable
fun CustomRegularButton(control: RegularButton) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // Keyed on the model, not Unit: if Compose reuses this slot for a different
            // button, the handler must be rebuilt or it would keep driving the old one.
            .pointerInput(control) {
                detectTapGestures(
                    onPress = {
                        control.isPressed = true
                        tryAwaitRelease()
                        control.isPressed = false
                    }
                )
            }
    ) {
        // Round face sized to the shorter side, so it stays circular in any cell shape.
        val faceSize = minOf(maxWidth, maxHeight) - FACE_INSET * 2

        Box(
            modifier = Modifier
                .size(faceSize)
                .align(Alignment.Center)
                .background(
                    if (control.isPressed) AppColors.Active else AppColors.Inactive,
                    CircleShape
                )
                .border(2.dp, AppColors.Detent, CircleShape)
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
