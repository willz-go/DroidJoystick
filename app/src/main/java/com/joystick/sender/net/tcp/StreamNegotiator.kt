package com.joystick.sender.net.tcp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.joystick.sender.layout.UIManager
import com.joystick.sender.net.UdpSender
import com.joystick.sender.net.control.ControlSchema
import com.joystick.sender.net.control.buildControlSchema
import com.joystick.sender.sensor.RotationSnapshot
import com.joystick.sender.net.isServerConfigured
import com.joystick.sender.net.openTrackPort
import com.joystick.sender.net.server_ip
import com.joystick.sender.net.server_port
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

/** How long to wait for the TCP connection itself. */
private const val CONNECT_TIMEOUT_MS = 5_000

/** How long to wait for HELLO_ACK and the port offer. */
private const val HANDSHAKE_TIMEOUT_MS = 5_000L

/** Interval between retries of the UDP test payload, the schema, and the readiness query. */
private const val RETRY_INTERVAL_MS = 500L

/** UDP test payload attempts, per `tcp.md` ("max retry limit (4 times)"). */
private const val PORT_TEST_ATTEMPTS = 4

/** Schema and readiness query attempts, per `tcp.md` ("2 more times (3 total attempts)"). */
private const val QUERY_ATTEMPTS = 3

/** Control frame interval. 16ms is ~60Hz, matching the OpenTrack stream. */
private const val FRAME_INTERVAL_MS = 16L

/**
 * How long to wait for `LAYOUT` or `NO_LAYOUT` after `HELLO_ACK`.
 *
 * A server implementing the layout exchange always answers, so this only ever elapses for
 * one that does not — in which case we keep the dashboard we already have and carry on.
 */
private const val LAYOUT_TIMEOUT_MS = 5_000L

/**
 * Pause before reconnecting after the server drops us mid-session.
 *
 * That is how a layout push lands: the server has no way to re-lay-out a live session, so
 * it ends the session and we come straight back to pick up the new dashboard. Short enough
 * to feel like one action to the operator, long enough that the server has finished tearing
 * the old session down and freed the UDP port.
 */
private const val RECONNECT_DELAY_MS = 900L

/** Consecutive failed reconnects before giving up, so a dead server is not hammered. */
private const val MAX_RECONNECT_ATTEMPTS = 5

/**
 * Runs the stream negotiation state machine defined in `tcp.md`.
 *
 * ## Shape
 *
 * The whole protocol is written as **one linear coroutine** rather than an event-dispatching
 * state machine. The protocol is strictly sequential — each step waits for a specific reply
 * before the next — so straight-line code with suspending waits reads exactly like the flow
 * in `tcp.md`, and the retry/timeout rules sit where they apply instead of being scattered
 * across event handlers.
 *
 * A second coroutine does nothing but read TCP lines into [incoming]. That split is what
 * makes [NegotiationState.ORPHANED] cheap to detect: if the reader hits EOF or an error at
 * any point, it cancels the session, and every suspended wait unwinds at once.
 *
 * ## Channels
 *
 * - TCP to `server_ip:server_port` — the control plane. Stays open for the whole session,
 *   because it carries `STOP` and is how a dropped connection is noticed.
 * - UDP to `server_ip:<port the server allocated>` — the data plane. The port is never
 *   derived or guessed on this side; it is whatever arrived in the `PORT` message.
 *
 * The OpenTrack rotation stream is a separate mechanism on `server_port + 1` and is
 * untouched by any of this — the two run independently.
 */
class StreamNegotiator(
    private val uiManager: UIManager,
    private val orientationProvider: (() -> RotationSnapshot)? = null
) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var session: Job? = null
    private var reader: Job? = null
    private var socket: Socket? = null
    private var writer: OutputStreamWriter? = null
    private val dataSender = UdpSender()

    /** Lines received from the server. Closed by the reader when the connection ends. */
    private var incoming = Channel<String>(Channel.BUFFERED)

    /** User intent, which survives backgrounding. Distinct from whether a session is live. */
    private var wantsToConnect = false

    /** Consecutive reconnect attempts, reset once a session reaches STREAMING. */
    private var reconnectAttempts = 0

    /** Where the machine is. Observable so the menu can show it. */
    var state: NegotiationState by mutableStateOf(NegotiationState.INITIAL)
        private set

    /** Extra detail for the UI — the allocated port, or why the last attempt failed. */
    var statusMessage: String by mutableStateOf("")
        private set

    /** True once the user has asked to connect, whether or not a session is up yet. */
    val isConnected: Boolean get() = wantsToConnect

    // ==========================================================================
    // Public control
    // ==========================================================================

    fun connect() {
        if (!isServerConfigured) {
            statusMessage = "Server is not configured"
            return
        }
        wantsToConnect = true
        reconnectAttempts = 0
        startSession()
    }

    /** Stops and clears the intent, so returning to the foreground will not reconnect. */
    fun disconnect() {
        wantsToConnect = false
        stopSession(sendStop = true)
        state = NegotiationState.INITIAL
        statusMessage = ""
    }

    /**
     * Called from `onResume`. Renegotiates from scratch.
     *
     * There is no resuming a session: the server frees the UDP port on teardown, so the only
     * way back is the full handshake.
     */
    fun onForeground() {
        if (wantsToConnect) startSession()
    }

    /**
     * Called from `onPause`. Tears the session down, keeping the intent.
     *
     * Holding a TCP socket open while backgrounded is not something Android will honour
     * reliably, and a half-dead connection is worse than none — the server would sit on an
     * allocated port waiting for data that never comes.
     */
    fun onBackground() {
        if (wantsToConnect) stopSession(sendStop = true)
    }

    fun shutdown() {
        wantsToConnect = false
        stopSession(sendStop = true)
        scope.cancel()
    }

    // ==========================================================================
    // The state machine
    // ==========================================================================

    private fun startSession() {
        stopSession(sendStop = false)

        val host = server_ip
        val controlPort = server_port
        incoming = Channel(Channel.BUFFERED)

        session = scope.launch {
            try {
                if (!openControlChannel(host, controlPort)) return@launch
                if (!sayHello()) return@launch
                if (!exchangeLayout()) return@launch

                val dataPort = requestPort(host) ?: return@launch
                if (!testPort(host, dataPort)) return@launch

                val schema = buildControlSchema(uiManager.controls.toList())
                if (!sendSchema(schema)) return@launch
                if (!confirmReadiness()) return@launch

                stream(schema)
            } catch (e: Exception) {
                // Any unexpected transport failure is an orphaned session.
                if (isActive) {
                    state = NegotiationState.ORPHANED
                    statusMessage = e.message ?: "Connection lost"
                }
            }
        }
    }

    /** TCP connect, then start the reader that turns the socket into a line stream. */
    private suspend fun openControlChannel(host: String, port: Int): Boolean {
        state = NegotiationState.SAY_HELLO
        statusMessage = "Connecting to $host:$port"

        val newSocket = try {
            Socket().apply { connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
        } catch (e: Exception) {
            fail(e.message ?: "Could not connect to $host:$port")
            return false
        }

        socket = newSocket
        writer = OutputStreamWriter(newSocket.getOutputStream(), Charsets.UTF_8)
        startReader(newSocket)
        return true
    }

    /**
     * Pumps TCP lines into [incoming] until the peer closes or errors.
     *
     * Reaching the end of the stream *is* the orphan signal: there is no other way to learn
     * that a TCP peer has gone away without writing to it.
     */
    private fun startReader(activeSocket: Socket) {
        reader = scope.launch {
            try {
                val source = BufferedReader(
                    InputStreamReader(activeSocket.getInputStream(), Charsets.UTF_8)
                )
                while (isActive) {
                    val line = source.readLine() ?: break
                    if (line.isNotBlank()) incoming.send(line.trim())
                }
            } catch (_: Exception) {
                // Socket closed underneath us, deliberately or otherwise.
            } finally {
                incoming.close()
                onControlChannelClosed()
            }
        }
    }

    /**
     * The control channel ended. If that happened mid-session it is an orphan; if we were
     * already stopping, it is just the expected tail of teardown.
     */
    private fun onControlChannelClosed() {
        val wasLive = state != NegotiationState.INITIAL &&
            state != NegotiationState.STREAM_STOPPING &&
            state != NegotiationState.PORT_FAILED

        if (wasLive) {
            state = NegotiationState.ORPHANED
            statusMessage = "TCP connection dropped"
            dataSender.close()
            scheduleReconnect()
        }
    }

    /**
     * Comes back after the server drops us, provided the user still wants to be connected.
     *
     * This is what makes a layout push a single action. Protocol v1 carries a layout only
     * between HELLO_ACK and REQUEST_STREAM, so the server cannot re-lay-out a live session;
     * it ends the session instead, and this brings us straight back onto the new dashboard
     * without the operator touching the phone.
     *
     * Bounded, because the same path is taken when the server has genuinely gone away, and
     * an unbounded retry would sit there burning battery against a host that is not coming
     * back. The counter resets as soon as a session reaches STREAMING.
     */
    private fun scheduleReconnect() {
        if (!wantsToConnect) return

        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            statusMessage = "Connection lost — gave up after $MAX_RECONNECT_ATTEMPTS attempts"
            wantsToConnect = false
            return
        }

        reconnectAttempts++
        val attempt = reconnectAttempts
        scope.launch {
            delay(RECONNECT_DELAY_MS)
            if (!wantsToConnect) return@launch
            statusMessage = "Reconnecting ($attempt/$MAX_RECONNECT_ATTEMPTS)"
            startSession()
        }
    }

    private suspend fun sayHello(): Boolean {
        send(Protocol.hello())
        val reply = awaitLine(HANDSHAKE_TIMEOUT_MS) { Protocol.verb(it) == Protocol.HELLO_ACK }
        if (reply == null) {
            fail("Server did not acknowledge hello")
            return false
        }
        return true
    }

    /**
     * Receives the server's dashboard, applies it, and answers exactly once.
     *
     * Sits between HELLO_ACK and REQUEST_STREAM because everything downstream depends on
     * which controls exist — the numeric ids in the frame, the field count, every byte
     * offset. Applying the layout first means the `SCHEMA` we send back is derived from the
     * server's own layout by construction, so the two cannot disagree.
     *
     * **Application is atomic**: the payload is parsed and fully validated before the
     * dashboard is touched, so a rejected layout leaves the screen exactly as it was.
     *
     * **A rejection is not fatal.** We carry on with our existing dashboard and the frame
     * description we eventually send will describe *that*. The server is expected to STOP
     * if it cannot work with a screen it did not design.
     *
     * @return false only if the session itself should end.
     */
    private suspend fun exchangeLayout(): Boolean {
        state = NegotiationState.APPLYING_LAYOUT
        statusMessage = "Waiting for a layout"

        val line = awaitLine(LAYOUT_TIMEOUT_MS) {
            val verb = Protocol.verb(it)
            verb == Protocol.LAYOUT || verb == Protocol.NO_LAYOUT
        }

        // A server that predates this exchange simply never answers. Keeping our own
        // dashboard and continuing is what lets an old server still work.
        if (line == null) {
            statusMessage = "No layout offered; keeping the current dashboard"
            return true
        }

        if (Protocol.verb(line) == Protocol.NO_LAYOUT) {
            statusMessage = "Server has no layout; keeping the current dashboard"
            return true
        }

        when (val result = parseLayout(Protocol.argument(line), orientationProvider)) {
            is LayoutResult.Rejected -> {
                // Nothing has been touched: the dashboard is still whatever it was.
                send(Protocol.layoutRejected(result.code, result.detail))
                statusMessage = "Layout rejected: ${result.code}"
                return true
            }

            is LayoutResult.Valid -> {
                uiManager.applyLayout(result.controls)
                send(Protocol.LAYOUT_ACK)
                statusMessage = "Applied layout '${result.name}' (${result.controls.size} controls)"
                return true
            }
        }
    }

    /** Asks for a stream and waits for the server's allocated port. */
    private suspend fun requestPort(host: String): Int? {
        state = NegotiationState.WAITING_PORT_OFFER
        statusMessage = "Requesting a data port"
        send(Protocol.REQUEST_STREAM)

        val reply = awaitLine(HANDSHAKE_TIMEOUT_MS) {
            Protocol.verb(it) == Protocol.PORT || Protocol.verb(it) == Protocol.PORT_FAILED
        }

        if (reply == null || Protocol.verb(reply) == Protocol.PORT_FAILED) {
            fail(reply?.let { Protocol.argument(it) }.orEmpty().ifBlank { "No port offered" })
            return null
        }

        val port = Protocol.parsePort(reply)
        if (port == null) {
            fail("Server sent a malformed port: $reply")
            return null
        }

        // The rotation stream already owns this port. Two streams on one port would
        // interleave two different frame formats into one socket.
        if (port == openTrackPort) {
            fail("Server offered port $port, already used by the OpenTrack stream")
            return null
        }

        statusMessage = "Server allocated port $port"
        return port
    }

    /**
     * Proves the allocated port is reachable by firing test payloads at it.
     *
     * Confirmation comes back over **TCP**, not UDP — the server has no return address for
     * this app's ephemeral source port and does not need one.
     */
    private suspend fun testPort(host: String, port: Int): Boolean {
        state = NegotiationState.PORT_TESTING
        statusMessage = "Testing UDP port $port"

        try {
            dataSender.open(host, port)
        } catch (e: Exception) {
            fail(e.message ?: "Could not open UDP socket")
            return false
        }

        repeat(PORT_TEST_ATTEMPTS) { attempt ->
            statusMessage = "Testing UDP port $port (${attempt + 1}/$PORT_TEST_ATTEMPTS)"
            runCatching { dataSender.send(Protocol.testPayload()) }

            val reply = awaitLine(RETRY_INTERVAL_MS) {
                val verb = Protocol.verb(it)
                verb == Protocol.PORT_CONFIRMED || verb == Protocol.PORT_FAILED
            }

            when {
                reply == null -> Unit // no answer yet; try again
                Protocol.verb(reply) == Protocol.PORT_CONFIRMED -> return true
                else -> {
                    portFailed(Protocol.argument(reply).ifBlank { "Server refused the port" })
                    return false
                }
            }
        }

        portFailed("No response after $PORT_TEST_ATTEMPTS test payloads")
        return false
    }

    /** Tells the server how to parse the frames it is about to receive. */
    private suspend fun sendSchema(schema: ControlSchema): Boolean {
        state = NegotiationState.SENDING_SCHEMA
        statusMessage = "Describing ${schema.fields.size} fields (${schema.frameBytes} bytes)"

        repeat(QUERY_ATTEMPTS) {
            send(Protocol.schema(schema.toJson()))
            val reply = awaitLine(RETRY_INTERVAL_MS) {
                Protocol.verb(it) == Protocol.SCHEMA_ACK
            }
            if (reply != null) return true
        }

        abandon("Server did not acknowledge the data schema")
        return false
    }

    /** The synchronization check: ask, and retry on silence, per Flow 2 in `tcp.md`. */
    private suspend fun confirmReadiness(): Boolean {
        state = NegotiationState.STREAM_READY

        repeat(QUERY_ATTEMPTS) { attempt ->
            statusMessage = "Asking if the server is ready (${attempt + 1}/$QUERY_ATTEMPTS)"
            send(Protocol.READY_QUERY)
            val reply = awaitLine(RETRY_INTERVAL_MS) { Protocol.verb(it) == Protocol.READY }
            if (reply != null) return true
        }

        abandon("Server never confirmed it was ready")
        return false
    }

    /** The data plane. Runs until cancelled or the control channel drops. */
    private suspend fun stream(schema: ControlSchema) {
        state = NegotiationState.STREAMING
        // Getting this far means the server is healthy, so a later drop starts counting
        // from scratch rather than inheriting attempts from an earlier bad patch.
        reconnectAttempts = 0
        statusMessage = "Streaming ${schema.fields.size} fields to ${server_ip}"

        var sequence = 0
        while (currentCoroutineContext().isActive) {
            // Send failures are swallowed: UDP is fire-and-forget and a dropped frame must
            // not stall the stream. The next one is 16ms away.
            runCatching { dataSender.send(schema.buildFrame(sequence)) }
            sequence = (sequence + 1) and 0xFFFF
            delay(FRAME_INTERVAL_MS)
        }
    }

    // ==========================================================================
    // Helpers
    // ==========================================================================

    /**
     * Waits for a line matching [predicate], discarding anything else.
     *
     * Discarding is safe because the protocol is strictly sequential: at any point exactly
     * one reply is expected, and anything else is either stale or unsolicited.
     *
     * @return the matching line, or null on timeout or if the channel closed.
     */
    private suspend fun awaitLine(timeoutMs: Long, predicate: (String) -> Boolean): String? =
        withTimeoutOrNull(timeoutMs) {
            for (line in incoming) {
                if (predicate(line)) return@withTimeoutOrNull line
            }
            null
        }

    private fun send(message: String) {
        runCatching {
            writer?.apply {
                write(message)
                write("\n")
                flush()
            }
        }
    }

    /**
     * A failure before a port was ever offered — no connection, no hello, no offer.
     *
     * Straight back to INITIAL, since there is nothing on the server to tear down yet.
     * [statusMessage] carries the reason; it is the only trace once the state resets.
     */
    private fun fail(message: String) {
        state = NegotiationState.INITIAL
        statusMessage = message
        wantsToConnect = false
        closeSockets()
    }

    /**
     * Port validation failed. `tcp.md`: notify the user and drop to INITIAL — plus a `STOP`
     * so the server frees the port it allocated rather than waiting out its own timeout.
     *
     * The state is left readable as PORT_FAILED so the menu can show what happened; the
     * machine is functionally at INITIAL, with no sockets and no intent.
     */
    private fun portFailed(message: String) {
        send(Protocol.STOP)
        state = NegotiationState.PORT_FAILED
        statusMessage = message
        wantsToConnect = false
        closeSockets()
    }

    /**
     * A fatal timeout after the port was confirmed — the schema or readiness query went
     * unanswered. Flow 2: warn the server via `STOP`, drop the connection, reset.
     */
    private fun abandon(message: String) {
        send(Protocol.STOP)
        state = NegotiationState.STREAM_STOPPING
        statusMessage = message
        wantsToConnect = false
        closeSockets()
    }

    /**
     * Tears the session down without waiting for it.
     *
     * Deliberately does **not** join the coroutines. Cancellation alone cannot interrupt a
     * thread parked in a blocking socket call — `Socket.connect` can sit there for the full
     * 5s timeout — so joining from the main thread would risk an ANR every time the user
     * hits disconnect during a slow connect. Closing the socket is what actually unblocks
     * that thread; the cancelled coroutine then unwinds on its own, and any write it
     * attempts on the way out is absorbed by [send]'s runCatching.
     */
    private fun stopSession(sendStop: Boolean) {
        if (sendStop && socket != null) {
            state = NegotiationState.STREAM_STOPPING
            send(Protocol.STOP)
        }

        session?.cancel()
        reader?.cancel()
        session = null
        reader = null
        closeSockets()
    }

    private fun closeSockets() {
        runCatching { writer?.close() }
        runCatching { socket?.close() }
        writer = null
        socket = null
        dataSender.close()
    }
}
