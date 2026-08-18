package com.joystick.sender.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.LABEL_MAX_CHARS
import com.joystick.sender.ui.theme.AppColors
import com.joystick.sender.ui.theme.TilePalette

/**
 * The "Change configuration" page of the edit dialog: a control's two cosmetic settings.
 *
 * ## Cosmetic, and only cosmetic
 *
 * Nothing here touches what a control *does*. The label is painted over the middle of the
 * tile and the colour replaces its background fill; the value the control reports, its
 * type, its id, its numeric id, its footprint and every byte it puts on the wire are
 * untouched. That is the whole contract of this dialog, and it is why it can be offered
 * for every control type without any per-type branching — see `RenderControlItem`, which
 * applies both around the type dispatch rather than inside it.
 *
 * ## Edits commit on Save
 *
 * The dialog holds its edits in local state and writes them to the control only when Save
 * is pressed, so Cancel really does leave the tile as it was. That is the opposite of
 * [AppConfigDialog], where the noise filter applies live because it is tuned by watching
 * its effect — here there is nothing to watch until the dialog is out of the way.
 *
 * Labels are capped at [LABEL_MAX_CHARS] as they are typed rather than rejected on Save:
 * a field that simply stops accepting characters explains the limit better than an error
 * message would. The model truncates too, so the cap holds however the label is set.
 */
@Composable
fun ControlConfigDialog(
    control: ControlButton,
    onDismiss: () -> Unit
) {
    var label by remember(control) { mutableStateOf(control.label) }
    var backgroundArgb by remember(control) { mutableStateOf(control.backgroundArgb) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure control") },
        text = {
            // Landscape leaves very little vertical room, so the body scrolls.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "${control.type} · ${control.id}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = label,
                    // Newlines and tabs would break the single-line rendering on the tile,
                    // and there is no way to type one on purpose here, so they are dropped
                    // rather than treated as an error.
                    onValueChange = { typed ->
                        label = typed.filter { !it.isISOControl() }.take(LABEL_MAX_CHARS)
                    },
                    label = { Text("Label (max $LABEL_MAX_CHARS chars)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Drawn over the middle of the tile. Display only — it does not " +
                        "change what the control sends.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(16.dp))

                Text("Background", fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                ColorSwatches(
                    selected = backgroundArgb,
                    onSelect = { backgroundArgb = it }
                )

                Spacer(Modifier.height(16.dp))

                Text("Preview", fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                TilePreview(label = label, backgroundArgb = backgroundArgb)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    control.label = label
                    control.backgroundArgb = backgroundArgb
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * The palette, as a wrapping row of swatches.
 *
 * `null` is the default fill and is offered as a swatch like any other, so clearing a
 * colour is the same gesture as choosing one instead of a separate "reset" button.
 */
@Composable
private fun ColorSwatches(
    selected: Int?,
    onSelect: (Int?) -> Unit
) {
    // Fixed four per row: enough for the nine entries in three tidy rows, and it survives
    // the narrow dialog width without needing a flow layout.
    TilePalette.chunked(4).forEach { rowOfColors ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rowOfColors.forEach { entry ->
                val argb = entry.color?.toArgb()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(entry.color ?: AppColors.Panel, RoundedCornerShape(8.dp))
                            .border(
                                width = if (argb == selected) 3.dp else 1.dp,
                                color = if (argb == selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    AppColors.PanelBorder
                                },
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSelect(argb) }
                    )
                    Text(
                        text = entry.name,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * A tile-shaped preview of the pending settings.
 *
 * Worth the few lines: the label is drawn over a live control on a dark dashboard, and the
 * only other way to see whether a five-character word actually reads against the colour
 * picked is to save, dismiss two dialogs, look, and come back.
 */
@Composable
private fun TilePreview(label: String, backgroundArgb: Int?) {
    val tileColor = backgroundArgb?.let { Color(it) } ?: AppColors.Panel
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(tileColor, RoundedCornerShape(8.dp))
            .border(1.dp, AppColors.PanelBorder, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            // Mirrors RenderControlItem: same contrast rule, same weight.
            text = label.ifEmpty { "(no label)" },
            color = if (label.isEmpty()) {
                AppColors.PlaceholderLabel
            } else if (tileColor.luminance() > 0.5f) {
                Color.Black
            } else {
                Color.White
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
