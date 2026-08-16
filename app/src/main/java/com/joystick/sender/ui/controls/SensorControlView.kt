package com.joystick.sender.ui.controls

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.joystick.sender.model.SensorControl
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** One needle per axis, so which is which is readable once the colours are learned. */
private val YAW_COLOUR = Color(0xFF4DD0E1)
private val PITCH_COLOUR = Color(0xFFFFB74D)
private val ROLL_COLOUR = Color(0xFFBA68C8)

/**
 * The sensor tile: a label and three needles.
 *
 * Each needle radiates from the centre and is rotated by its own axis angle, which is
 * literally "the angle of each". They are drawn at slightly different lengths so three
 * needles pointing the same way (the usual case just after a re-centre) stay distinguishable
 * instead of collapsing into one line.
 *
 * **Double-tap re-centres.** The current pose becomes the new zero for all three axes. A
 * single tap deliberately does nothing: this control has no touch value, and a stray tap
 * while reaching for a neighbour must not move the datum. The dashboard's own editor uses a
 * *two-finger* hold, so a one-finger double-tap does not collide with it.
 *
 * Angles are display only — what leaves the device is [SensorControl.yawAxis] and friends,
 * axis positions over the full i16 range.
 */
@Composable
fun CustomSensorControl(control: SensorControl) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(control) {
                detectTapGestures(onDoubleTap = { control.recenter() })
            },
        contentAlignment = Alignment.Center
    ) {
        // Reading the angles here, in the composable, is what subscribes this tile to the
        // sensor: they are backed by Compose state, so every new reading redraws just this
        // Canvas rather than the whole dashboard.
        val yaw = control.yawAngle
        val pitch = control.pitchAngle
        val roll = control.rollAngle

        Canvas(modifier = Modifier.fillMaxSize()) {
            val centre = Offset(size.width / 2f, size.height / 2f)
            val radius = min(size.width, size.height) / 2f - 4.dp.toPx()
            if (radius <= 0f) return@Canvas

            val stroke = 2.5.dp.toPx()
            needle(centre, radius * 0.95f, yaw, YAW_COLOUR, stroke)
            needle(centre, radius * 0.72f, pitch, PITCH_COLOUR, stroke)
            needle(centre, radius * 0.49f, roll, ROLL_COLOUR, stroke)

            drawCircle(Color.White.copy(alpha = 0.55f), radius = stroke, center = centre)
        }

        Text(
            text = "S",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

/**
 * Draws one needle from the centre at [degrees].
 *
 * 0° points straight up and the angle increases clockwise, which is how a compass or an
 * attitude indicator reads. Screen y grows downward, hence the negated cosine.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.needle(
    centre: Offset,
    length: Float,
    degrees: Float,
    colour: Color,
    stroke: Float
) {
    val radians = Math.toRadians(degrees.toDouble())
    val tip = Offset(
        x = centre.x + (length * sin(radians)).toFloat(),
        y = centre.y - (length * cos(radians)).toFloat()
    )
    drawLine(colour, start = centre, end = tip, strokeWidth = stroke, cap = StrokeCap.Round)
}
