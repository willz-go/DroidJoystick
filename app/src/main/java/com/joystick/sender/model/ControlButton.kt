package com.joystick.sender.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** Numeric id of a control that has not been assigned one (placeholders, or a full grid). */
const val UNASSIGNED_NUMERIC_ID = -1

/**
 * Longest on-tile [ControlButton.label].
 *
 * Five characters is what fits across the narrow side of a 1x1 tile at a size still
 * readable at arm's length, and every control has to survive being 1x1.
 */
const val LABEL_MAX_CHARS = 5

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
     * Free-text label painted over the middle of the tile, or "" for none.
     *
     * **Cosmetic only.** It says what a control does to the operator ("FLAPS", "GEAR") and
     * changes nothing else: it is not the [id], it is never transmitted, and it does not
     * touch the control's behaviour or its value. Overlong input is truncated here rather
     * than rejected, so the invariant holds no matter which caller sets it — the edit
     * dialog also stops at [LABEL_MAX_CHARS], but that is a courtesy to the typist and not
     * where the rule lives.
     *
     * Compose state, so editing it repaints the tile.
     */
    var label: String
        get() = labelState
        set(value) {
            labelState = value.take(LABEL_MAX_CHARS)
        }

    private var labelState by mutableStateOf("")

    /**
     * Tile background as a packed ARGB int, or `null` to use the theme's default fill.
     *
     * An `Int` and not a Compose `Color` on purpose: `model/` stays free of the UI layer
     * (see technical_data.md 3), and ARGB is also the form this would be persisted or
     * serialized in. The renderer is what turns it into a `Color`.
     *
     * Like [label], purely cosmetic — colouring a tile does not change what it emits.
     */
    var backgroundArgb: Int? by mutableStateOf(null)

    /**
     * Serializes the *layout* of this control (not its live value).
     *
     * Written as a handshake payload describing which controls exist; that job is now done
     * by `ControlSchema.toJson()` in the other direction, and layout authorship lives on the
     * server (`layout_description.md`), so **nothing calls this**. It survives as the
     * starting point for saving a layout locally, which nothing does yet. Subclasses
     * override it to append their own fields.
     *
     * Deliberately omits [label] and [backgroundArgb]: they are cosmetic, local to the
     * device, and not part of any layout contract.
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
