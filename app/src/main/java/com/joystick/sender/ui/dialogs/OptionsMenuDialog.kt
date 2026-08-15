package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.net.RotationStreamer
import com.joystick.sender.net.StreamState
import com.joystick.sender.net.isServerConfigured
import com.joystick.sender.net.tcp.NegotiationState
import com.joystick.sender.net.tcp.StreamNegotiator

/**
 * The app's main menu, opened from the "..." overlay button.
 *
 * Disabled entries are shown dimmed rather than hidden, so the menu's intended shape is
 * visible and entries do not shuffle around as they get built.
 *
 * Note the two distinct connection entries: **"Connect to server"** is the future
 * negotiation channel on `server_port`, still unimplemented, while **"Connect to OpenTrack"**
 * starts the rotation stream on `server_port + 1`. They are separate destinations on
 * separate ports and are deliberately not merged into one action.
 */
@Composable
fun OptionsMenuDialog(
    streamer: RotationStreamer,
    negotiator: StreamNegotiator,
    onServerConfig: () -> Unit,
    onAppConfig: () -> Unit,
    onDismiss: () -> Unit
) {
    val state = streamer.state
    val streaming = streamer.isConnected

    MenuDialogFrame(onDismiss) {
        MenuItem(
            label = "Server configuration",
            detail = "Set the target IP address and port",
            enabled = true,
            onClick = onServerConfig
        )
        MenuItem(
            label = if (negotiator.isConnected) "Disconnect from server" else "Connect to server",
            detail = negotiator.statusMessage.ifBlank { negotiator.state.label },
            detailColor = if (negotiator.state == NegotiationState.PORT_FAILED ||
                negotiator.state == NegotiationState.ORPHANED
            ) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            // Disconnecting must stay possible even if the config was cleared mid-session.
            enabled = negotiator.isConnected || isServerConfigured,
            onClick = {
                if (negotiator.isConnected) negotiator.disconnect() else negotiator.connect()
            }
        )
        MenuItem(
            label = if (streaming) "Disconnect from OpenTrack" else "Connect to OpenTrack",
            detail = streamStatusText(state, streaming),
            detailColor = if (state is StreamState.Failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            // Without a target there is nothing to connect to, but disconnecting must always
            // be possible even if the config has since been cleared.
            enabled = streaming || isServerConfigured,
            onClick = {
                if (streaming) streamer.disconnect() else streamer.connect()
            }
        )
        MenuItem(
            label = "App configuration",
            detail = "Noise filter and other app settings",
            enabled = true,
            onClick = onAppConfig
        )
        MenuItem(
            label = "Profile management",
            detail = "Not implemented yet",
            enabled = false,
            onClick = { }
        )
    }
}

/** Human-readable summary of what the rotation stream is doing. */
private fun streamStatusText(state: StreamState, streaming: Boolean): String = when {
    state is StreamState.Failed -> state.message
    state is StreamState.Connecting -> "Connecting…"
    state is StreamState.Streaming -> "Streaming rotation to ${state.host}:${state.port}"
    streaming -> "Streaming rotation"
    !isServerConfigured -> "Configure the server first"
    else -> "Stream rotation on the configured port, plus one"
}

@Composable
private fun MenuDialogFrame(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Options") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) { content() }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/** One menu row. Disabled entries are dimmed and not clickable, but stay visible. */
@Composable
private fun MenuItem(
    label: String,
    detail: String,
    enabled: Boolean,
    onClick: () -> Unit,
    detailColor: Color? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Text(
            text = detail,
            fontSize = 11.sp,
            color = detailColor ?: MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
