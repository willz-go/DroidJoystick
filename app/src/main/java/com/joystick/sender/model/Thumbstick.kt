package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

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
class Thumbstick(
    id: String,
    row: Int,
    col: Int,
    /**
     * Per-axis output ranges, independently configurable from a server layout.
     *
     * Each axis has its own pair, so a stick can be one range horizontally and another
     * vertically. **A spring-return control rests at the CENTRE of its range**, not at 0,
     * so an asymmetric range does not rest at zero — see [centreOf].
     */
    val xMin: Int = THUMB_DEFAULT_MIN,
    val xMax: Int = THUMB_DEFAULT_MAX,
    val yMin: Int = THUMB_DEFAULT_MIN,
    val yMax: Int = THUMB_DEFAULT_MAX
) : ControlButton(id, ControlType.THUMBSTICK, row, col, rowSpan = 2, colSpan = 2) {

    /** Horizontal thumb offset from centre, in pixels. Positive = right. */
    var x by mutableFloatStateOf(0f)

    /** Vertical thumb offset from centre, in pixels. Positive = DOWN (screen coordinates). */
    var y by mutableFloatStateOf(0f)

    /**
     * Deflection over [xMin]..[xMax], right positive. Written by the UI.
     *
     * The raw pixel offsets above cannot be normalized by the model, because the travel
     * limit depends on the tile's measured size — which only the composable knows. So the
     * gesture handler computes the deflection as a fraction and hands it to
     * [applyDeflection], which owns the range arithmetic. This is the value the readout
     * shows and the value that goes on the wire; nothing downstream knows about pixels.
     */
    var normalizedX by mutableIntStateOf(centreOf(xMin, xMax))

    /** Deflection over [yMin]..[yMax], **up positive** — [y]'s sign is flipped on the way in. */
    var normalizedY by mutableIntStateOf(centreOf(yMin, yMax))

    /**
     * Maps a deflection fraction onto each axis's range.
     *
     * @param fractionX -1..1, right positive.
     * @param fractionY -1..1, **up positive** — the caller flips screen coordinates.
     */
    fun applyDeflection(fractionX: Float, fractionY: Float) {
        normalizedX = deflectionToValue(fractionX, xMin, xMax)
        normalizedY = deflectionToValue(fractionY, yMin, yMax)
    }

    /** Springs the stick back to centre, raw and normalized together. */
    fun recenter() {
        x = 0f
        y = 0f
        normalizedX = centreOf(xMin, xMax)
        normalizedY = centreOf(yMin, yMax)
    }
}

/** Default per-axis range for a thumbstick. */
const val THUMB_DEFAULT_MIN = -256
const val THUMB_DEFAULT_MAX = 256

/**
 * The resting value of an axis: the middle of its range.
 *
 * A thumbstick springs back to the physical centre of the tile, and the value that centre
 * represents is the midpoint of the range — which is 0 only when the range is symmetric.
 */
fun centreOf(min: Int, max: Int): Int = (min + max) / 2

/**
 * Deflection fraction (-1..1) -> a value on this axis.
 *
 * Rounded once, from the float, so the full resolution of the drag survives; and clamped,
 * because a fraction slightly outside -1..1 (a rounding artefact of the pixel maths) must
 * not produce a value outside the range the descriptor declared.
 */
fun deflectionToValue(fraction: Float, min: Int, max: Int): Int {
    val centre = (min + max) / 2f
    val halfSpan = (max - min) / 2f
    return (centre + fraction.coerceIn(-1f, 1f) * halfSpan).roundToInt()
}
