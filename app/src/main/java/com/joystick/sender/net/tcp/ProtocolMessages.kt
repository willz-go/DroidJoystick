package com.joystick.sender.net.tcp

/**
 * The wire vocabulary of the control plane (CHANNEL 1, TCP).
 *
 * **Newline-delimited UTF-8, one message per line, space-separated tokens.** Chosen over a
 * binary or length-prefixed framing because the control plane is low-rate and rarely-used,
 * and being able to drive either end from `netcat` while debugging is worth more here than
 * compactness. The data plane (CHANNEL 2, UDP) is where the packed binary lives.
 *
 * Every constant in this file is half of a contract with the server. Changing a spelling
 * here breaks interoperability silently — the peer simply never matches the message and
 * times out. Keep this file and `tcp.md` in step.
 */
object Protocol {

    /** Shared identity token. Present in the TCP hello and in the UDP test payload. */
    const val IDENTITY = "willzed"

    // --- App -> Server ------------------------------------------------------------
    const val HELLO = "HELLO"
    const val REQUEST_STREAM = "REQUEST_STREAM"
    const val SCHEMA = "SCHEMA"
    const val READY_QUERY = "READY?"
    const val STOP = "STOP"

    /** UDP verb, used only on the data channel during port validation. */
    const val TEST = "TEST"

    // --- Server -> App ------------------------------------------------------------
    const val HELLO_ACK = "HELLO_ACK"
    const val PORT = "PORT"
    const val PORT_CONFIRMED = "PORT_CONFIRMED"
    const val PORT_FAILED = "PORT_FAILED"
    const val SCHEMA_ACK = "SCHEMA_ACK"
    const val READY = "READY"

    // --- Layout exchange, between HELLO_ACK and REQUEST_STREAM ----------------------
    //
    // The server must answer HELLO_ACK with exactly one of LAYOUT or NO_LAYOUT, and we
    // answer exactly once. Single round trip, no retransmission either way. If neither
    // arrives within LAYOUT_TIMEOUT_MS we keep the dashboard we already have and carry on,
    // so a server that predates this still works.
    const val LAYOUT = "LAYOUT"
    const val NO_LAYOUT = "NO_LAYOUT"
    const val LAYOUT_ACK = "LAYOUT_ACK"
    const val LAYOUT_REJECTED = "LAYOUT_REJECTED"

    /** `LAYOUT_REJECTED <code> [detail]` — the code is for the program, the detail for a log. */
    fun layoutRejected(code: String, detail: String = ""): String =
        if (detail.isBlank()) "$LAYOUT_REJECTED $code" else "$LAYOUT_REJECTED $code $detail"

    /** `HELLO willzed` — identifies the client on connect. */
    fun hello(): String = "$HELLO $IDENTITY"

    /** `TEST willzed` — the UDP payload that proves the allocated port is reachable. */
    fun testPayload(): ByteArray = "$TEST $IDENTITY".toByteArray(Charsets.UTF_8)

    /** `SCHEMA {...}` — the single-line JSON descriptor of the data frame. */
    fun schema(json: String): String = "$SCHEMA $json"

    /** First token of a message, which is what every branch dispatches on. */
    fun verb(line: String): String = line.trim().substringBefore(' ')

    /** Everything after the first token, or "" if there is none. */
    fun argument(line: String): String =
        line.trim().substringAfter(' ', missingDelimiterValue = "").trim()

    /**
     * Extracts the allocated port from `PORT <n>`.
     *
     * The number is whatever the server chose — it is never assumed or derived on this side.
     *
     * @return the port, or null if the message is malformed or out of range.
     */
    fun parsePort(line: String): Int? = argument(line).toIntOrNull()?.takeIf { it in 1..65535 }
}
