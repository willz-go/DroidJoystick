package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * A one-dimensional analog axis that KEEPS its position when released
 * (unlike [Thumbstick], which springs back to centre). Typical use: throttle, trim, pitch.
 *
 * The [size] parameter is expressed in grid cells and is applied to whichever axis the
 * slider runs along: a VERTICAL slider of size 3 is 1 column wide and 3 rows tall, a
 * HORIZONTAL one of size 3 is 3 columns wide and 1 row tall. That mapping happens right
 * here in the constructor so the grid layout code never has to special-case orientation.
 *
 * @param size        length of the slider in grid cells.
 * @param orientation travel axis, see [Orientation].
 * @param min         value reported at the bottom (vertical) / left (horizontal) end.
 * @param max         value reported at the top (vertical) / right (horizontal) end.
 */
class Slider(
    id: String,
    row: Int,
    col: Int,
    val size: Int,
    val orientation: Orientation = Orientation.HORIZONTAL,
    val min: Float = -100f,
    val max: Float = 100f
) : ControlButton(
    id, ControlType.SLIDER, row, col,
    rowSpan = if (orientation == Orientation.VERTICAL) size else 1,
    colSpan = if (orientation == Orientation.VERTICAL) 1 else size
) {
    /** Live value in the [min]..[max] range. Starts centred at 0. */
    var currentValue by mutableFloatStateOf(0f)

    /** Adds the slider-specific geometry on top of the common layout fields. */
    override fun configToJson(): JSONObject = super.configToJson().apply {
        put("orientation", orientation.name)
        put("size", size)
    }
}
