package com.joystick.sender.net

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Where the UDP stream will be sent, once transmission exists.
 *
 * These are deliberately global and deliberately named to match `PoC.bkp`, so the working
 * networking code there can be ported across with its references intact. They are Compose
 * state rather than plain fields, so any UI that displays the target (a status line, a
 * connection indicator) will update the moment they change.
 *
 * Nothing reads them yet — the app still has no networking. They are set by
 * `ui/dialogs/ServerConfigDialog.kt` and, being globals, are lost when the process dies;
 * persisting them is part of the settings work still to come.
 */

/** Target host, as typed by the user. Empty until configured. Not validated or resolved yet. */
var server_ip by mutableStateOf("")

/**
 * Base UDP port. `0` means "not configured".
 *
 * Two ports are derived from this one: the base itself is reserved for the future
 * negotiation channel that will decide how control values are sent, and **`server_port + 1`**
 * carries the OpenTrack rotation stream. That is why the ceiling is [MAX_BASE_PORT] and not
 * 65535 — a base of 65535 would put the rotation stream on 65536, which is not a port.
 */
var server_port by mutableIntStateOf(0)

/** Highest usable base port: one below the maximum, because [openTrackPort] adds one. */
const val MAX_BASE_PORT = 65534

/** Where the OpenTrack rotation stream is sent. Always one above the configured base port. */
val openTrackPort: Int
    get() = server_port + 1

/** True once both fields hold something usable. */
val isServerConfigured: Boolean
    get() = server_ip.isNotBlank() && server_port in 1..MAX_BASE_PORT
