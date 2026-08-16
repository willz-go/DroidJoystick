package com.joystick.sender.net.tcp

/**
 * The sensor-APP client state machine from `tcp.md`.
 *
 * The order below is the happy path. [PORT_FAILED], [STREAM_STOPPING] and [ORPHANED] are the
 * three exits, and all of them route back to [INITIAL].
 */
enum class NegotiationState(val label: String) {

    /** No TCP connection. The baseline, and where every failure path ends up. */
    INITIAL("Not connected"),

    /** TCP is up; the identification handshake has been sent. */
    SAY_HELLO("Saying hello"),

    /** Hello acknowledged and a stream requested; waiting for the server's port offer. */
    /** Receiving and applying the server's dashboard, before any stream is negotiated. */
    APPLYING_LAYOUT("Applying layout"),

    WAITING_PORT_OFFER("Waiting for port offer"),

    /** Firing UDP test payloads at the offered port to prove it is reachable. */
    PORT_TESTING("Testing UDP port"),

    /**
     * Port confirmed; telling the server how the data frame is laid out.
     *
     * Not in the original `tcp.md` — added because the server cannot parse a packed binary
     * frame without being told its field order and sizes first. It sits here, after the port
     * is proven and before the readiness query, so that "are you ready?" means "ready to
     * receive the layout I just described".
     */
    SENDING_SCHEMA("Sending data schema"),

    /** Schema acknowledged; asking the server to confirm it is ready to receive. */
    STREAM_READY("Confirming readiness"),

    /** Sending control frames over UDP. */
    STREAMING("Streaming control data"),

    /** UDP test payloads went unanswered, or the server refused the port. */
    PORT_FAILED("Port validation failed"),

    /** User stopped, or a fatal timeout. Sends STOP so the server can free the port. */
    STREAM_STOPPING("Stopping"),

    /** The TCP connection dropped unexpectedly. Everything is torn down. */
    ORPHANED("Connection lost");

    /** True while the session is doing something that should show as in-progress. */
    val isBusy: Boolean
        get() = this != INITIAL && this != STREAMING
}
