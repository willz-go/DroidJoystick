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
 * App-wide Material theme wrapper. Forced dark; there is no light variant by design.
 */
@Composable
fun JoystickTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(), content = content)
}
