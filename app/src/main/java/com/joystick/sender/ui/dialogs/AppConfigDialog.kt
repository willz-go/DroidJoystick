package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.sensor.MAX_NOISE_THRESHOLD_DEGREES
import com.joystick.sender.sensor.NOISE_THRESHOLD_STEPS
import com.joystick.sender.sensor.rotationNoiseThreshold

/**
 * App-wide settings. Currently just the OpenTrack noise filter.
 *
 * Settings are applied **live** rather than on a Save button — the noise filter is something
 * you tune by watching its effect, so a commit step would make it much harder to dial in.
 */
@Composable
fun AppConfigDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App config") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("OpenTrack noise filter")
                Text(
                    text = "%.2f°".format(rotationNoiseThreshold),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Slider(
                    value = rotationNoiseThreshold,
                    onValueChange = { rotationNoiseThreshold = it },
                    valueRange = 0f..MAX_NOISE_THRESHOLD_DEGREES,
                    // One fewer than the number of intervals: `steps` counts the positions
                    // *between* the endpoints, so 49 gives the PoC's 51 stops over 0..50.
                    steps = NOISE_THRESHOLD_STEPS - 1,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "An axis only updates once it has moved further than this, which " +
                        "stops a phone sitting still from jittering the stream. 0 disables it.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
