package com.joystick.sender

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.joystick.sender.layout.UIManager
import com.joystick.sender.net.RotationStreamer
import com.joystick.sender.net.tcp.StreamNegotiator
import com.joystick.sender.sensor.RotationSource
import com.joystick.sender.ui.DashboardScreen
import com.joystick.sender.ui.OptionsButton
import com.joystick.sender.ui.theme.AppColors
import com.joystick.sender.ui.theme.JoystickTheme

/**
 * Application entry point. Deliberately thin.
 *
 * Its only jobs are: lock the screen to landscape, build the control layout, and hand it to
 * the Compose UI. Everything else lives in dedicated packages:
 *
 *   model/         the control definitions and their live values (no Compose UI)
 *   layout/        the grid spec and UIManager, which decides what goes where
 *   ui/            the dashboard, the model -> composable dispatcher, and the theme
 *   ui/controls/   one file per control widget
 *
 * See technical_data.md at the repository root for the full picture.
 */
class MainActivity : ComponentActivity() {

    /**
     * Held by the Activity (not by a composable) so the layout survives recomposition, and
     * across a server-pushed layout replacing every control on it.
     *
     * Built in [onCreate] rather than as a field initialiser because it needs
     * [rotationSource], which needs a Context.
     */
    private lateinit var uiManager: UIManager

    /** Sensor plumbing. Created in [onCreate] because it needs a Context. */
    private lateinit var rotationSource: RotationSource

    /** Owns the OpenTrack stream and its coroutine scope; driven by the callbacks below. */
    private lateinit var rotationStreamer: RotationStreamer

    /**
     * Owns the TCP control plane and the negotiated control-data stream. Independent of
     * [rotationStreamer] — different transport, different port, separate connect action.
     */
    private lateinit var streamNegotiator: StreamNegotiator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rotationSource = RotationSource(this)
        uiManager = UIManager(rotationSource)
        rotationStreamer = RotationStreamer(rotationSource)
        streamNegotiator = StreamNegotiator(uiManager, rotationSource)

        // A dashboard carrying a SensorControl consumes the rotation data as a controller,
        // and the app will not also forward it to OpenTrack. A stream already running when
        // such a layout arrives is stopped here rather than left fighting for the sensor;
        // the menu entry greys out separately, off uiManager.hasSensorControl.
        uiManager.onSensorPresenceChanged = { inUse ->
            if (inUse) rotationStreamer.disconnect()
        }

        // A joystick dashboard only makes sense held sideways. USER_LANDSCAPE lets the
        // operator pick either of the two landscape directions but blocks portrait.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE

        // Build the default control layout before the first composition reads it.
        uiManager.initializeEmptyGrid()

        setContent {
            JoystickTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = AppColors.Background) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        DashboardScreen(uiManager)
                        // Emitted after the dashboard so it paints on top of the top-right
                        // tile and wins the hit test against it.
                        OptionsButton(
                            streamer = rotationStreamer,
                            negotiator = streamNegotiator,
                            // Read here so Compose re-reads it when a pushed layout brings a
                            // sensor control in or takes one away.
                            rotationUsedAsControl = uiManager.hasSensorControl,
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                    }
                }
            }
        }
    }

    /**
     * Resumes whatever the user had connected before backgrounding.
     *
     * The OpenTrack stream simply restarts; the TCP session cannot, and renegotiates from
     * the beginning, because the server frees the allocated UDP port on teardown.
     */
    override fun onResume() {
        super.onResume()
        // Never resume the OpenTrack stream into a dashboard that has taken the sensor.
        if (!uiManager.hasSensorControl) rotationStreamer.onForeground()
        streamNegotiator.onForeground()
    }

    /**
     * Releases sensors and sockets while backgrounded. Both connections remember that the
     * user wanted them, so [onResume] brings them back without any further interaction.
     */
    override fun onPause() {
        super.onPause()
        rotationStreamer.onBackground()
        streamNegotiator.onBackground()
    }

    override fun onDestroy() {
        super.onDestroy()
        rotationStreamer.shutdown()
        streamNegotiator.shutdown()
    }
}
