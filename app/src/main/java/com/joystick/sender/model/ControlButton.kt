package com.joystick.sender.model

import org.json.JSONObject

/**
 * Base type for every widget that can be placed on the dashboard grid.
 *
 * A control is defined by *where* it sits on the grid (row/col) and *how much* of the
 * grid it occupies (rowSpan/colSpan). It deliberately knows nothing about Compose:
 * rendering lives in `com.joystick.sender.ui.controls`, so the same model can later be
 * serialized, sent over UDP, or restored from a saved profile without dragging the UI along.
 *
 * @param id     stable, unique identifier — this is the name the receiver end will see.
 * @param type   short machine-readable tag ("thumbstick", "slider", ...) used in the JSON config.
 * @param row    zero-based grid row of the control's top-left cell.
 * @param col    zero-based grid column of the control's top-left cell.
 * @param rowSpan how many rows the control covers.
 * @param colSpan how many columns the control covers.
 */
abstract class ControlButton(
    val id: String,
    val type: String,
    var row: Int,
    var col: Int,
    var rowSpan: Int = 1,
    var colSpan: Int = 1
) {
    /**
     * Serializes the *layout* of this control (not its live value).
     *
     * The intent is a one-off handshake packet that tells the PC-side receiver which
     * controls exist and where they are, before the value stream starts.
     * Subclasses override this to append their own descriptive fields.
     *
     * Not wired to the network yet — see technical_data.md, "Not implemented yet".
     */
    open fun configToJson(): JSONObject {
        val json = JSONObject()
        json.put("id", id)
        json.put("type", type)
        json.put("row", row)
        json.put("col", col)
        json.put("rowSpan", rowSpan)
        json.put("colSpan", colSpan)
        return json
    }
}
