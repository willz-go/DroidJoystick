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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's main menu, opened from the "..." overlay button.
 *
 * Only "Server configuration" does anything today. The rest are shown disabled rather than
 * hidden, so the intended shape of the menu is visible and entries do not appear to move
 * around as they are implemented.
 */
@Composable
fun OptionsMenuDialog(
    onServerConfig: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Options") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                MenuItem(
                    label = "Server configuration",
                    detail = "Set the target IP address and port",
                    enabled = true,
                    onClick = onServerConfig
                )
                MenuItem(
                    label = "Connect to server",
                    detail = "Not implemented yet",
                    enabled = false,
                    onClick = { }
                )
                MenuItem(
                    label = "App configuration",
                    detail = "Not implemented yet",
                    enabled = false,
                    onClick = { }
                )
                MenuItem(
                    label = "Profile management",
                    detail = "Not implemented yet",
                    enabled = false,
                    onClick = { }
                )
            }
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
    onClick: () -> Unit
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
