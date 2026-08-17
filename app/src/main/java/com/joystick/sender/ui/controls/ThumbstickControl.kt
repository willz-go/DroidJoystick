package com.joystick.sender.ui.controls

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.ui.theme.AppColors

/** Radius of the draggable thumb. Also used as the travel-limit margin (see below). */
private val THUMB_RADIUS = 24.dp

/** Inset between the tile edge and the drawn base, so the base doesn't touch the border. */
private val BASE_INSET = 10.dp

/**
 * A two-axis, self-centering analog stick.
 *
 * Three things worth knowing about this implementation:
 *
 * 1. **Square travel, not circular.** X and Y are clamped independently to the same
 *    ±maxExtent, so the thumb can reach the corners of the base. That is why the base is
 *    drawn as a rounded *square* — the graphic matches the physical constraint. A circular
 *    clamp would need `hypot`-based limiting instead.
 *
 * 2. **Accumulated deltas, not absolute touch position.** `detectDragGestures` reports a
 *    per-frame `dragAmount`, which we add to the current offset. This makes the stick move
 *    relative to where it already is, rather than teleporting to the finger.
 *
 * 3. **Self-centering.** On drag end *or* cancel the offset snaps back to (0,0) — the
 *    spring-return behaviour of a physical stick. This is the key difference from `Slider`.
 */
@Composable
fun CustomThumbstick(stick: Thumbstick) {
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // Keyed on the model, not Unit: if Compose reuses this slot for a different
            // thumbstick, the handler must be rebuilt or it would keep driving the old one.
            .pointerInput(stick) {
                detectDragGestures(
                    onDragStart = { },
                    // Spring back to centre when the finger lifts or the gesture is stolen.
                    onDragEnd = { stick.recenter() },
                    onDragCancel = { stick.recenter() },
                    onDrag = { change, dragAmount ->
                        // Claim the event so no ancestor scrolls/pans while we drag.
                        change.consume()

                        // Travel limit: half the shorter side, minus the thumb radius, so
                        // the thumb graphic never spills outside the tile.
                        val minDim = minOf(size.width, size.height).toFloat()
                        val maxExtentPx = (minDim / 2f) - with(density) { THUMB_RADIUS.toPx() }

                        // Square constraint: clamp X and Y completely independently.
                        stick.x = (stick.x + dragAmount.x).coerceIn(-maxExtentPx, maxExtentPx)
                        stick.y = (stick.y + dragAmount.y).coerceIn(-maxExtentPx, maxExtentPx)

                        // Deflection is computed here, where the travel limit is known,
                        // but converting it to a value belongs to the model — each axis has
                        // its own configurable range, and the tile has no business knowing
                        // them. Y is inverted so "pushed up" reads positive to the operator.
                        if (maxExtentPx > 0f) {
                            stick.applyDeflection(
                                fractionX = stick.x / maxExtentPx,
                                fractionY = -stick.y / maxExtentPx
                            )
                        }
                    }
                )
            }
    ) {
        // Geometry in Dp, derived from the tile size handed to us by BoxWithConstraints.
        val minDimDp = minOf(maxWidth, maxHeight)
        val radiusDp = minDimDp / 2f
        val centerX = maxWidth / 2f
        val centerY = maxHeight / 2f

        // ---- Graphics -----------------------------------------------------------
        Canvas(modifier = Modifier.fillMaxSize()) {
            val halfSize = (radiusDp - BASE_INSET).toPx()

            // Base drawn as a rounded square to match the square clamp above.
            drawRoundRect(
                color = AppColors.Track,
                topLeft = Offset(centerX.toPx() - halfSize, centerY.toPx() - halfSize),
                size = Size(halfSize * 2, halfSize * 2),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
            )

            // Thumb, offset from centre by the model's live pixel offset.
            drawCircle(
                color = AppColors.Thumb,
                radius = THUMB_RADIUS.toPx(),
                center = Offset(centerX.toPx() + stick.x, centerY.toPx() + stick.y)
            )
        }

        // ---- Readout ------------------------------------------------------------
        // Reads the normalized pair the gesture handler stored, rather than re-deriving it
        // from pixels here. One derivation, so the display can never disagree with the wire.
        Text(
            text = "(${stick.normalizedX}, ${stick.normalizedY})",
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.5f)
        )
    }
}
