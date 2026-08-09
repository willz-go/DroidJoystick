package com.joystick.sender.ui.controls

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.joystick.sender.ui.theme.AppColors

/**
 * Visual for an empty grid cell: a dimmed dash. Non-interactive by design.
 */
@Composable
fun CustomPlaceholder() {
    Text("--", color = AppColors.PlaceholderLabel)
}
