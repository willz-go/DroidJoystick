package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.net.MAX_BASE_PORT
import com.joystick.sender.net.server_ip
import com.joystick.sender.net.server_port

/**
 * Collects the UDP target address and writes it into the [server_ip] / [server_port] globals.
 *
 * Edits are held in local state and only committed on Save, so cancelling leaves the current
 * configuration untouched. The fields are seeded from the globals, making this an edit dialog
 * rather than a blank form on second use.
 *
 * Validation is deliberately shallow: the port must be a number in range, and the host must
 * be non-blank. The address is **not** resolved here — that needs a network round trip, so it
 * belongs to the connect step rather than to typing a value in a box.
 */
@Composable
fun ServerConfigDialog(onDismiss: () -> Unit) {
    // Seeded once from the globals; port shows blank rather than "0" when unconfigured.
    var ipText by remember { mutableStateOf(server_ip) }
    var portText by remember {
        mutableStateOf(if (server_port == 0) "" else server_port.toString())
    }

    val parsedPort = portText.toIntOrNull()
    val portValid = parsedPort != null && parsedPort in 1..MAX_BASE_PORT
    val ipValid = ipText.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server configuration") },
        text = {
            // The IME covers a lot of a landscape screen, so the body scrolls.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = ipText,
                    onValueChange = { ipText = it.trim() },
                    label = { Text("Server IP address") },
                    placeholder = { Text("192.168.1.100") },
                    singleLine = true,
                    isError = ipText.isNotEmpty() && !ipValid,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Server port") },
                    placeholder = { Text("4242") },
                    singleLine = true,
                    isError = portText.isNotEmpty() && !portValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                if (portText.isNotEmpty() && !portValid) {
                    Text(
                        text = "Port must be between 1 and $MAX_BASE_PORT",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(12.dp))

                // The port split is not obvious, so state it rather than let the user
                // discover it from a packet capture.
                Text(
                    text = if (portValid) {
                        "OpenTrack rotation stream will use ${parsedPort!! + 1}. " +
                            "The port above is reserved for control data."
                    } else {
                        "The rotation stream uses the port above, plus one."
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = ipValid && portValid,
                onClick = {
                    server_ip = ipText
                    server_port = parsedPort ?: 0
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
