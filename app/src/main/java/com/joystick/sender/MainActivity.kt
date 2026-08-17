package com.joystick.sender

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Log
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
import com.joystick.sender.sensor.RotationSnapshot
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
private const val LOG_TAG = "SensorAPP"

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

    /**
     * Whether the dashboard currently holds a sensor subscription.
     *
     * A [com.joystick.sender.model.SensorControl] needs live readings whether or not
     * anything is connected — its needles move on screen, and the values it streams have to
     * be real rather than a frozen zero. [RotationStreamer] used to be the only thing that
     * ever started the sensor, so a dashboard using a sensor control got a sensor that was
     * never registered and three axes pinned at 0. Tracked with a flag so acquire and
     * release stay balanced across pause/resume and layout changes.
     */
    private var dashboardHoldsSensor = false

    /** Foreground state, so [syncDashboardSensor] can weigh it against the layout. */
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rotationSource = RotationSource(this)

        // Null when the device has no usable rotation sensor, which is a real possibility:
        // TYPE_GAME_ROTATION_VECTOR needs a gyroscope. Passing a provider anyway would let
        // a sensor layout be accepted and then stream a frozen (0, 0, 0) forever, which is
        // indistinguishable from a bug. With null, parseLayout rejects the layout and the
        // server is told why, which is loud instead of silent.
        //
        // A lambda rather than the source itself: the controls only ever read, and keeping
        // the Android type out of them makes the layout and schema logic testable.
        val orientation: (() -> RotationSnapshot)? =
            if (rotationSource.isAvailable) {
                { rotationSource.orientation }
            } else {
                Log.w(LOG_TAG, "no rotation sensor on this device; sensor controls will be refused")
                null
            }

        uiManager = UIManager(orientation)
        rotationStreamer = RotationStreamer(rotationSource)
        streamNegotiator = StreamNegotiator(uiManager, orientation)

        // A dashboard carrying a SensorControl consumes the rotation data as a controller,
        // and the app will not also forward it to OpenTrack. A stream already running when
        // such a layout arrives is stopped here rather than left fighting for the sensor;
        // the menu entry greys out separately, off uiManager.hasSensorControl.
        uiManager.onSensorPresenceChanged = { inUse ->
            // Take our hold BEFORE disconnecting the streamer. Reference counting keeps the
            // outcome correct either way, but in this order the count goes 1 -> 2 -> 1 and
            // the sensor is never unregistered; the other order drops it to 0 in between,
            // needlessly tearing down the sensor thread and re-registering a moment later.
            syncDashboardSensor()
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
        resumed = true
        syncDashboardSensor()
    }

    /**
     * Releases sensors and sockets while backgrounded. Both connections remember that the
     * user wanted them, so [onResume] brings them back without any further interaction.
     */
    override fun onPause() {
        super.onPause()
        rotationStreamer.onBackground()
        streamNegotiator.onBackground()
        // Backgrounded: nothing is on screen to show and no session is streaming, so the
        // sensor is pure battery cost until we come back.
        resumed = false
        syncDashboardSensor()
    }

    /**
     * Holds the sensor exactly while the dashboard is visible and needs it.
     *
     * Idempotent, so it is safe to call from every path that could change either condition.
     */
    private fun syncDashboardSensor() {
        val wanted = resumed && uiManager.hasSensorControl
        if (wanted == dashboardHoldsSensor) return

        dashboardHoldsSensor = wanted
        Log.i(LOG_TAG, if (wanted) "dashboard needs rotation readings" else "dashboard released rotation")
        if (wanted) rotationSource.acquire() else rotationSource.release()
    }

    override fun onDestroy() {
        super.onDestroy()
        resumed = false
        syncDashboardSensor()
        rotationStreamer.shutdown()
        streamNegotiator.shutdown()
    }
}
