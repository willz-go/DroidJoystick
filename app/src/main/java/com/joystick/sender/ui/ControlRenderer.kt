package com.joystick.sender.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

/**
 * Draws the tile chrome (background, border, padding) shared by every control, then
 * dispatches on the concrete model type to the matching composable.
 *
 * This `when` is the ONE place that maps model -> UI. Adding a new control type means:
 * add the model in `model/`, add its composable in `ui/controls/`, add a branch here.
 */
@Composable
fun RenderControlItem(control: ControlButton) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Panel, RoundedCornerShape(8.dp))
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
    }
}
