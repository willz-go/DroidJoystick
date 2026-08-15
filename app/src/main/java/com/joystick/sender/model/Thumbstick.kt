package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * A self-centering two-axis analog stick. Always occupies a 2x2 block of the grid.
 *
 * [x] and [y] are the thumb's offset **in pixels** from the centre of the control, using
 * Compose screen conventions: +x is right, +y is DOWN. The UI layer is what clamps them to
 * the square travel limit, and it flips the sign of y when it displays a normalized value,
 * so that "up" reads as positive to the operator.
 *
 * Both are Compose state (`mutableFloatStateOf`), so writing to them from a gesture handler
 * automatically recomposes anything reading them — no listeners or callbacks needed.
 */
class Thumbstick(id: String, row: Int, col: Int) :
    ControlButton(id, ControlType.THUMBSTICK, row, col, rowSpan = 2, colSpan = 2) {

    /** Horizontal thumb offset from centre, in pixels. Positive = right. */
    var x by mutableFloatStateOf(0f)

    /** Vertical thumb offset from centre, in pixels. Positive = DOWN (screen coordinates). */
    var y by mutableFloatStateOf(0f)

    /**
     * Deflection as -100..100, right positive. Written by the UI.
     *
     * The raw pixel offsets above cannot be normalized by the model, because the travel
     * limit depends on the tile's measured size — which only the composable knows. So the
     * gesture handler, which computes that limit anyway to clamp the drag, stores the
     * normalized result here. This is the value the readout shows and the value that goes
     * on the wire; nothing downstream has to know about pixels.
     */
    var normalizedX by mutableIntStateOf(0)

    /** Deflection as -100..100, **up positive** — the sign of [y] is flipped on the way in. */
    var normalizedY by mutableIntStateOf(0)

    /** Springs the stick back to centre, raw and normalized together. */
    fun recenter() {
        x = 0f
        y = 0f
        normalizedX = 0
        normalizedY = 0
    }
}
