package com.joystick.sender.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.SensorControl
import com.joystick.sender.model.Slider
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.ui.controls.CustomPlaceholder
import com.joystick.sender.ui.controls.CustomRegularButton
import com.joystick.sender.ui.controls.CustomSensorControl
import com.joystick.sender.ui.controls.CustomSlider
import com.joystick.sender.ui.controls.CustomSwitch
import com.joystick.sender.ui.controls.CustomThreewaySwitch
import com.joystick.sender.ui.controls.CustomThumbstick
import com.joystick.sender.ui.theme.AppColors

/** Size of the on-tile label. Fits [com.joystick.sender.model.LABEL_MAX_CHARS] on a 1x1 tile. */
private val LABEL_SIZE = 15.sp

/**
 * Draws the tile chrome (background, border, padding) shared by every control, then
 * dispatches on the concrete model type to the matching composable.
 *
 * This `when` is the ONE place that maps model -> UI. Adding a new control type means:
 * add the model in `model/`, add its composable in `ui/controls/`, add a branch here.
 *
 * The two cosmetic settings from the edit dialog are applied here, around that dispatch,
 * so no control composable has to know they exist: the background replaces the default
 * tile fill, and the label is painted on top of whatever the control drew.
 */
@Composable
fun RenderControlItem(control: ControlButton) {
    val tileColor = control.backgroundArgb?.let { Color(it) } ?: AppColors.Panel

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tileColor, RoundedCornerShape(8.dp))
            .border(1.dp, AppColors.PanelBorder, RoundedCornerShape(8.dp))
            .padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        when (control) {
            is Thumbstick -> CustomThumbstick(control)

            // The slider composable is intentionally stateless: it receives the current
            // value and reports changes back, and the model owns the value.
            is Slider -> CustomSlider(
                value = control.currentValue,
                onValueChange = { control.currentValue = it },
                min = control.min,
                max = control.max,
                orientation = control.orientation
            )

            // Discrete controls own their own state, so they just take the model.
            is SwitchButton -> CustomSwitch(control)
            is ThreewaySwitch -> CustomThreewaySwitch(control)
            is RegularButton -> CustomRegularButton(control)

            // Driven by the sensor rather than by touch; its only gesture is the
            // double-tap that re-centres it.
            is SensorControl -> CustomSensorControl(control)

            // PlaceholderButton and any future unmapped type land here.
            else -> CustomPlaceholder()
        }

        // Emitted after the control, so it paints over the widget rather than under it.
        // It carries no gesture handler of its own and therefore consumes nothing: touches
        // pass straight through to the control below, which is the whole point — the label
        // says what a tile is for and changes nothing about how it behaves.
        if (control.label.isNotEmpty()) {
            Text(
                text = control.label,
                // Picked off the tile's own luminance so a pale background does not swallow
                // white text; the palette is dark today, but the rule holds if it changes.
                color = if (tileColor.luminance() > 0.5f) Color.Black else Color.White,
                fontSize = LABEL_SIZE,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}
