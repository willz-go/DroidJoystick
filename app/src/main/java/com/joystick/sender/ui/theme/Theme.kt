package com.joystick.sender.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The fixed colours used across the dashboard.
 *
 * These were previously magic hex literals scattered through the UI code. Collecting them
 * here means the look can be adjusted in one place, and the names document intent.
 */
object AppColors {
    /** Page background — near-black, chosen so the app doesn't wash out a cockpit at night. */
    val Background = Color(0xFF121212)

    /** Fill of an individual control tile. */
    val Panel = Color(0xFF1E1E1E)

    /** Hairline outline around each tile, so the grid stays readable. */
    val PanelBorder = Color.DarkGray

    /** Static parts of a control: slider rails, thumbstick base. */
    val Track = Color.DarkGray

    /** The moving part of the thumbstick. */
    val Thumb = Color.Cyan

    /** A discrete control that is currently engaged: switch on, button held, lever off-centre. */
    val Active = Color.Cyan

    /** A discrete control at rest. Deliberately dimmer than [Track] so the knob still reads. */
    val Inactive = Color(0xFF757575)

    /** Detent marks showing where a lever can come to rest. */
    val Detent = Color(0xFF4A4A4A)

    /** Label text on implemented controls. */
    val Label = Color.White

    /** Label text on an empty grid cell. */
    val PlaceholderLabel = Color.Gray
}

/**
 * One entry of the tile background palette offered by the control config dialog.
 *
 * @param name  what the swatch is called in the dialog.
 * @param color the fill, or `null` for [AppColors.Panel] — the untouched default.
 */
data class TileColor(val name: String, val color: Color?)

/**
 * The backgrounds a control tile can be given.
 *
 * A fixed palette rather than a free colour picker: the point is to group controls at a
 * glance (all the weapons red, all the gear blue), which a handful of clearly distinct
 * choices does better than a wheel offering a thousand near-identical browns. Every entry
 * is deliberately dark and desaturated so the widget drawn on top — cyan thumb, cyan
 * detents, white readout — still reads against it, since the tile is a background and not
 * the thing the operator is aiming at.
 */
val TilePalette: List<TileColor> = listOf(
    TileColor("Default", null),
    TileColor("Red", Color(0xFF6E1F1F)),
    TileColor("Orange", Color(0xFF6E4218)),
    TileColor("Yellow", Color(0xFF6B5E12)),
    TileColor("Green", Color(0xFF1E5B2A)),
    TileColor("Teal", Color(0xFF14554F)),
    TileColor("Blue", Color(0xFF1B3F73)),
    TileColor("Purple", Color(0xFF432A6B)),
    TileColor("Grey", Color(0xFF3A3A3A))
)

/**
 * App-wide Material theme wrapper. Forced dark; there is no light variant by design.
 */
@Composable
fun JoystickTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(), content = content)
}
