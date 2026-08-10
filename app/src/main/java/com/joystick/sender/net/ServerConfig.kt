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

/** Target UDP port. `0` means "not configured". */
var server_port by mutableIntStateOf(0)

/** True once both fields hold something usable. */
val isServerConfigured: Boolean
    get() = server_ip.isNotBlank() && server_port in 1..65535
