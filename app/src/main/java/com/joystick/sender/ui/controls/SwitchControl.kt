package com.joystick.sender.ui.controls

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.ui.theme.AppColors

/**
 * NOT IMPLEMENTED YET — renders a static "SWITCH" label as a visual stub.
 *
 * When implemented this should be a latching on/off toggle: tap flips the state, the tile
 * changes colour to show it, and the state is read from [SwitchButton].
 * The [control] parameter is already threaded through so the implementation has the model
 * (and its id) available without touching any other file.
 */
@Composable
fun CustomSwitch(control: SwitchButton) {
    Text("SWITCH", color = AppColors.Label)
}
