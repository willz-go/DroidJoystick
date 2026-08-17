package com.joystick.sender.net

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.joystick.sender.sensor.RotationSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Interval between frames. 16ms is ~60Hz, matching the PoC's `postDelayed(16)`. */
private const val FRAME_INTERVAL_MILLIS = 16L

/** What the rotation stream is currently doing. */
sealed interface StreamState {
    /** Not streaming, and not trying to. */
    object Idle : StreamState

    /** Resolving the address and opening the socket. */
    object Connecting : StreamState

    /** Sending frames to [host]:[port]. */
    data class Streaming(val host: String, val port: Int) : StreamState

    /** Stopped because of [message]. */
    data class Failed(val message: String) : StreamState
}

/**
 * Streams device rotation to OpenTrack over UDP at ~60Hz.
 *
 * ## Which port
 *
 * Frames go to **`server_port + 1`**, never to `server_port` itself. The base port is
 * reserved for the future negotiation channel that will decide how control values are sent;
 * nothing binds or sends to it today. That is why [connect] derives the port here rather
 * than taking one — there is only ever one correct answer and it should not be possible to
 * pass the wrong one.
 *
 * ## What is in the frame
 *
 * Rotation only. X, Y and Z go out as `0.0`: the PoC drove Z from a thumbstick, and control
 * values are explicitly out of scope for this channel.
 *
 * ## Lifecycle
 *
 * [connect] and [disconnect] express the *user's intent*, which outlives the app being
 * backgrounded. [onForeground] and [onBackground] start and stop the actual work: while
 * backgrounded the sensor is released and the loop stops, but the intent is remembered, so
 * returning to the app resumes streaming without the user reconnecting.
 */
class RotationStreamer(private val rotationSource: RotationSource) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sender = UdpSender()

    /** Whether this streamer currently holds a reading subscription. See [holdSensor]. */
    private var holdsSensor = false
    private var loop: Job? = null

    /** User intent, as opposed to whether frames are flowing right now. */
    private var wantsToStream = false

    /**
     * Observable status for the UI. Written from a background coroutine, which snapshot
     * state supports; recomposition is still scheduled on the main thread.
     */
    var state: StreamState by mutableStateOf(StreamState.Idle)
        private set

    /** True while the user has asked to stream, even if currently backgrounded. */
    val isConnected: Boolean get() = wantsToStream

    /** Starts streaming to `server_port + 1`, or reports why it cannot. */
    fun connect() {
        if (!isServerConfigured) {
            state = StreamState.Failed("Server is not configured")
            return
        }
        if (!rotationSource.isAvailable) {
            state = StreamState.Failed("This device has no rotation sensor")
            return
        }
        wantsToStream = true
        startStreaming()
    }

    /** Stops streaming and clears the intent, so backgrounding will not resume it. */
    fun disconnect() {
        wantsToStream = false
        stopStreaming()
        state = StreamState.Idle
    }

    /** Called from `onResume`. Resumes only if the user had connected. */
    fun onForeground() {
        if (wantsToStream) startStreaming()
    }

    /**
     * Called from `onPause`. Releases the sensor and socket but keeps the intent.
     *
     * [state] is intentionally left reading `Streaming` — it reflects intent, and the UI
     * showing it is not visible while backgrounded anyway.
     */
    fun onBackground() {
        if (wantsToStream) stopStreaming()
    }

    /** Final teardown. The instance is unusable afterwards. */
    fun shutdown() {
        wantsToStream = false
        stopStreaming()
        scope.cancel()
    }

    private fun startStreaming() {
        stopStreaming()
        state = StreamState.Connecting

        // Captured once, so editing the server config mid-stream cannot retarget a running
        // loop halfway through. Reconnecting is what applies a new address.
        val host = server_ip
        val port = server_port + 1

        loop = scope.launch {
            try {
                sender.open(host, port)
            } catch (e: Exception) {
                state = StreamState.Failed(e.message ?: "Could not reach $host:$port")
                return@launch
            }

            holdSensor()
            state = StreamState.Streaming(host, port)

            while (isActive) {
                val reading = rotationSource.orientation
                try {
                    sender.send(
                        buildOpenTrackPacket(
                            x = 0.0,
                            y = 0.0,
                            z = 0.0,
                            yaw = reading.yaw.toDouble(),
                            pitch = reading.pitch.toDouble(),
                            roll = reading.roll.toDouble()
                        )
                    )
                } catch (_: Exception) {
                    // Swallowed on purpose. UDP is fire-and-forget and a transient drop must
                    // not stall a real-time stream; a genuinely bad address simply goes
                    // nowhere, which is the protocol working as intended.
                }
                delay(FRAME_INTERVAL_MILLIS)
            }
        }
    }

    private fun stopStreaming() {
        // Cancelling then closing can interrupt an in-flight send, which surfaces as a
        // SocketException inside the loop's catch. Harmless, and it is the tear-down path.
        loop?.cancel()
        loop = null
        releaseSensor()
        sender.close()
    }

    /**
     * Tracked with a flag rather than acquired and released blind, because `disconnect()`
     * is called on paths where the stream was never running. An unbalanced release would
     * decrement a count the dashboard's sensor control is also holding, and switch the
     * sensor off underneath it.
     */
    private fun holdSensor() {
        if (holdsSensor) return
        holdsSensor = true
        rotationSource.acquire()
    }

    private fun releaseSensor() {
        if (!holdsSensor) return
        holdsSensor = false
        rotationSource.release()
    }
}
