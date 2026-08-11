package com.joystick.sender.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * A one-way UDP pipe to a fixed host and port.
 *
 * Deliberately dumb: it knows nothing about what it is sending. All methods must be called
 * off the main thread — [open] resolves a hostname, and Android throws
 * `NetworkOnMainThreadException` for that.
 *
 * UDP is connectionless, so "open" only means a local socket exists and the destination has
 * been resolved. It proves nothing about anything listening at the other end; a wrong
 * address fails silently by design, which is the right trade for a real-time stream.
 */
class UdpSender {

    private var socket: DatagramSocket? = null
    private var target: InetAddress? = null
    private var port: Int = 0

    /**
     * Resolves [host] and opens a local socket, replacing any previous one.
     *
     * @throws java.net.UnknownHostException if the host cannot be resolved.
     * @throws java.net.SocketException if a local socket cannot be created.
     */
    fun open(host: String, port: Int) {
        close()
        target = InetAddress.getByName(host)
        this.port = port
        socket = DatagramSocket()
    }

    /**
     * Sends one datagram. No-op if not open.
     *
     * @throws java.io.IOException on a transport-level failure. Callers streaming
     *         continuously should swallow these — a dropped datagram must not stall the loop.
     */
    fun send(data: ByteArray) {
        val activeSocket = socket ?: return
        val activeTarget = target ?: return
        activeSocket.send(DatagramPacket(data, data.size, activeTarget, port))
    }

    /** Releases the socket. Safe to call repeatedly. */
    fun close() {
        socket?.close()
        socket = null
        target = null
    }
}
