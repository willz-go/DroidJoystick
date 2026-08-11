package com.joystick.sender.net

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Size of an OpenTrack UDP frame: six 64-bit doubles. */
const val OPENTRACK_PACKET_BYTES = 48

/**
 * Builds an OpenTrack UDP frame.
 *
 * ## The protocol
 *
 * OpenTrack expects **exactly 48 bytes**: six IEEE-754 double-precision floats in
 * **little-endian** byte order, in the fixed sequence
 *
 * ```
 * [ X, Y, Z, Yaw, Pitch, Roll ]
 *   └── translation, cm ──┘ └── rotation, degrees ──┘
 * ```
 *
 * Little-endian is not a preference: OpenTrack runs on x86/x64, and getting the byte order
 * wrong produces plausible-looking garbage rather than an error.
 *
 * Kept as a pure function with no I/O so it can be reasoned about — and eventually tested —
 * independently of sockets, sensors and lifecycle.
 */
fun buildOpenTrackPacket(
    x: Double,
    y: Double,
    z: Double,
    yaw: Double,
    pitch: Double,
    roll: Double
): ByteArray {
    val buffer = ByteBuffer.allocate(OPENTRACK_PACKET_BYTES)
    buffer.order(ByteOrder.LITTLE_ENDIAN)

    // Order is part of the contract; do not rearrange.
    buffer.putDouble(x)
    buffer.putDouble(y)
    buffer.putDouble(z)
    buffer.putDouble(yaw)
    buffer.putDouble(pitch)
    buffer.putDouble(roll)

    return buffer.array()
}
