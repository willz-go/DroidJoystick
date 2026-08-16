package com.joystick.sender.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.net.RotationStreamer
import com.joystick.sender.net.tcp.StreamNegotiator
import com.joystick.sender.ui.dialogs.AppConfigDialog
import com.joystick.sender.ui.dialogs.OptionsMenuDialog
import com.joystick.sender.ui.dialogs.ServerConfigDialog
import com.joystick.sender.ui.theme.AppColors

/** Which overlay dialog is currently open, if any. */
private enum class OpenDialog { NONE, MENU, SERVER_CONFIG, APP_CONFIG }

/**
 * The "..." affordance that opens the app menu, plus the dialogs it leads to.
 *
 * Drawn as an overlay in the top-right corner, on top of whatever control occupies that
 * cell. It is emitted *after* the dashboard in `MainActivity`, which puts it last in the
 * parent `Box` — so it both paints over the grid and wins the hit test against the tile
 * underneath, rather than competing with that tile's own gestures.
 *
 * The button is deliberately small and semi-transparent: it sits on top of a live control,
 * so it has to be reachable without stealing much of the tile it covers.
 */
@Composable
fun OptionsButton(
    streamer: RotationStreamer,
    negotiator: StreamNegotiator,
    rotationUsedAsControl: Boolean,
    modifier: Modifier = Modifier
) {
    var openDialog by remember { mutableStateOf(OpenDialog.NONE) }

    Box(
        modifier = modifier
            .padding(12.dp)
            .size(36.dp)
            .background(AppColors.Panel.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .border(1.dp, AppColors.PanelBorder, RoundedCornerShape(8.dp))
            .clickable { openDialog = OpenDialog.MENU },
        contentAlignment = Alignment.Center
    ) {
        Text(text = "...", color = AppColors.Label, fontSize = 18.sp)
    }

    when (openDialog) {
        OpenDialog.NONE -> Unit

        // Picking a sub-page swaps one dialog for the other rather than stacking them.
        // Connect/disconnect is handled inside the menu and leaves it open, so the status
        // line updates in place.
        OpenDialog.MENU -> OptionsMenuDialog(
            streamer = streamer,
            negotiator = negotiator,
            rotationUsedAsControl = rotationUsedAsControl,
            onServerConfig = { openDialog = OpenDialog.SERVER_CONFIG },
            onAppConfig = { openDialog = OpenDialog.APP_CONFIG },
            onDismiss = { openDialog = OpenDialog.NONE }
        )

        OpenDialog.SERVER_CONFIG -> ServerConfigDialog(
            onDismiss = { openDialog = OpenDialog.NONE }
        )

        OpenDialog.APP_CONFIG -> AppConfigDialog(
            onDismiss = { openDialog = OpenDialog.NONE }
        )
    }
}
