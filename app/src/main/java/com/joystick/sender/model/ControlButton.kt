package com.joystick.sender.model

import org.json.JSONObject

/** Numeric id of a control that has not been assigned one (placeholders, or a full grid). */
const val UNASSIGNED_NUMERIC_ID = -1

/**
 * Base type for every widget that can be placed on the dashboard grid.
 *
 * A control is defined by *where* it sits on the grid (row/col) and *how much* of the
 * grid it occupies (rowSpan/colSpan). It deliberately knows nothing about Compose:
 * rendering lives in `com.joystick.sender.ui.controls`, so the same model can later be
 * serialized, sent over UDP, or restored from a saved profile without dragging the UI along.
 *
 * ## Two id schemes, on purpose
 *
 * [id] is a human-readable string (`throttle_v`, `switch_2`) used in layout config and by
 * anything a person reads. [numericId] is a uint8 assigned by `UIManager`, cheap enough to
 * put in every frame of a binary packet. The string id is authored or generated once and is
 * stable; the numeric id is allocated from a small pool and is only unique *within a running
 * session*, so it must be re-published to the receiver whenever the layout changes.
 *
 * @param id          stable, human-readable identifier.
 * @param controlType which kind of control this is; carries the uint8 wire [ControlType.code].
 * @param row         zero-based grid row of the control's top-left cell.
 * @param col         zero-based grid column of the control's top-left cell.
 * @param rowSpan     how many rows the control covers.
 * @param colSpan     how many columns the control covers.
 */
abstract class ControlButton(
    val id: String,
    val controlType: ControlType,
    var row: Int,
    var col: Int,
    var rowSpan: Int = 1,
    var colSpan: Int = 1
) {
    /** Machine-readable type tag used in the JSON layout config. */
    val type: String get() = controlType.tag

    /** uint8 type code for the binary protocol. See [ControlType.code]. */
    val typeCode: Int get() = controlType.code

    /**
     * uint8 identifying this specific control in a binary packet, or
     * [UNASSIGNED_NUMERIC_ID] if it has none.
     *
     * Assigned by `UIManager` when the control joins the grid and released when it leaves.
     * Placeholders never get one: they are empty cells that will never be transmitted, and
     * with most of a 32-cell grid empty they would consume most of the 256-value range for
     * nothing.
     */
    var numericId: Int = UNASSIGNED_NUMERIC_ID

    /**
     * Serializes the *layout* of this control (not its live value).
     *
     * The intent is a one-off handshake packet that tells the PC-side receiver which
     * controls exist, where they are, and which numeric id each will be reported under,
     * before the value stream starts. Subclasses override this to append their own fields.
     *
     * Not wired to the network yet — see technical_data.md.
     */
    open fun configToJson(): JSONObject {
        val json = JSONObject()
        json.put("id", id)
        json.put("type", type)
        json.put("typeCode", typeCode)
        json.put("numericId", numericId)
        json.put("row", row)
        json.put("col", col)
        json.put("rowSpan", rowSpan)
        json.put("colSpan", colSpan)
        return json
    }
}
