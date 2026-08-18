package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.LABEL_MAX_CHARS

/**
 * Shown when the two-finger hold lands on a **real** control.
 *
 * Two actions: change the control's appearance, or delete it. Both live in the body rather
 * than in the dialog's button slots — `AlertDialog` gives only two of those, and Cancel
 * needs one of them.
 *
 * "Change configuration" **swaps** this dialog for [ControlConfigDialog] rather than
 * stacking a second one on top of it, the same way the options menu swaps to its
 * sub-pages. Two nested dialogs on a landscape phone leave almost no room for the one the
 * user actually came for.
 */
@Composable
fun EditControlDialog(
    control: ControlButton,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var configuring by remember(control) { mutableStateOf(false) }

    if (configuring) {
        // Dismissing the config page closes the whole edit interaction: it commits or
        // cancels on its own buttons, so returning to a menu with nothing left to choose
        // would be a step backwards.
        ControlConfigDialog(control = control, onDismiss = onDismiss)
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit control") },
        text = {
            Column {
                Text(
                    text = "${control.type} · ${control.id}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Row ${control.row}, column ${control.col} " +
                        "· ${control.rowSpan}x${control.colSpan}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { configuring = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Change configuration")
                }
                Text(
                    text = "Tile colour and a ${LABEL_MAX_CHARS}-character label. Appearance " +
                        "only — what the control sends does not change.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete control")
                }
                Text(
                    text = "Its cells become empty placeholders.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
