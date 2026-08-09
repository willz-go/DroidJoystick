package com.joystick.sender.ui.controls

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.ui.theme.AppColors

/**
 * NOT IMPLEMENTED YET — renders a static "3-WAY" label as a visual stub.
 *
 * When implemented this should be a three-position selector (low / centre / high), most
 * naturally as a short vertical track with three detents, cycling on tap or snapping on
 * drag. The [control] parameter is already threaded through so the implementation has the
 * model (and its id) available without touching any other file.
 */
@Composable
fun CustomThreewaySwitch(control: ThreewaySwitch) {
    Text("3-WAY", color = AppColors.Label)
}
