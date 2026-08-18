package com.joystick.sender.net.tcp

import com.joystick.sender.layout.GridSpec
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.ControlType
import com.joystick.sender.model.LABEL_MAX_CHARS
import com.joystick.sender.model.Orientation
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.SensorControl
import com.joystick.sender.model.Slider
import com.joystick.sender.model.THUMB_DEFAULT_MAX
import com.joystick.sender.model.THUMB_DEFAULT_MIN
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.sensor.RotationSnapshot
import org.json.JSONException
import org.json.JSONObject

/**
 * Parsing and validating a server-authored dashboard.
 *
 * The contract is `layout_description.md` / `server_layout_desc.md`; this file is the app's
 * half of it. Every rejection code in §7 has a check here, and each one is returned rather
 * than thrown, because the protocol requires us to answer
 * `LAYOUT_REJECTED <code> [detail]` with the code the server can act on.
 *
 * ## Validation is total, and happens before anything is applied
 *
 * §5 requires application to be **atomic**: a rejected layout must leave the dashboard
 * exactly as it was, with no partial application and no half-built screen. That is why
 * [parseLayout] builds a complete list of controls in memory and validates all of it
 * before [com.joystick.sender.layout.UIManager.applyLayout] is ever called. Nothing here
 * touches live state.
 *
 * ## Spans are ours to derive
 *
 * The server may send `rowSpan`/`colSpan`, but only as assertions. We compute the footprint
 * from the type — a thumbstick is always 2x2, a slider's comes from size and orientation,
 * everything else is 1x1 — and reject a declared span that disagrees. A server cannot make
 * us render a 3x3 thumbstick, and the redundancy turns a silent mismatch into one located
 * `SPAN_MISMATCH`.
 *
 * ## Ranges
 *
 * A slider carries `min`/`max`; a thumbstick carries `xMin`/`xMax`/`yMin`/`yMax`, one pair
 * per axis, defaulting to +/-256. Bad bounds on either are rejected before anything is
 * built — `BAD_SLIDER` for a slider, `BAD_RANGE` for a thumbstick.
 */

/** Layout format version this app implements. */
const val LAYOUT_VERSION = 1

/** Shortest slider with usable travel. */
private const val SLIDER_MIN_SIZE = 2

/** Outcome of parsing a layout: either controls ready to apply, or a code to send back. */
sealed interface LayoutResult {
    data class Valid(val name: String, val controls: List<ControlButton>) : LayoutResult
    data class Rejected(val code: String, val detail: String) : LayoutResult
}

private fun reject(code: String, detail: String = "") = LayoutResult.Rejected(code, detail)

/**
 * Turns the JSON that followed the `LAYOUT` verb into controls, or into a rejection.
 *
 * @param orientationProvider needed only to construct a [SensorControl]; null means this
 *        device has no usable rotation sensor, and a layout asking for one is rejected. A
 *        layout without one never touches it.
 */
fun parseLayout(
    payload: String,
    orientationProvider: (() -> RotationSnapshot)?
): LayoutResult {
    val root = try {
        JSONObject(payload)
    } catch (e: JSONException) {
        return reject("BAD_JSON", e.message ?: "unparseable")
    }

    if (root.optInt("version", -1) != LAYOUT_VERSION) {
        return reject("BAD_VERSION", "got ${root.opt("version")}")
    }

    val grid = root.optJSONObject("grid")
        ?: return reject("GRID_MISMATCH", "grid is missing")
    if (grid.optInt("rows", -1) != GridSpec.ROWS || grid.optInt("cols", -1) != GridSpec.COLS) {
        return reject(
            "GRID_MISMATCH",
            "expected ${GridSpec.ROWS}x${GridSpec.COLS}, got ${grid.optInt("rows", -1)}x${grid.optInt("cols", -1)}"
        )
    }

    val entries = root.optJSONArray("controls")
        ?: return reject("MISSING_FIELD", "controls is missing")

    val controls = mutableListOf<ControlButton>()
    val seenIds = mutableSetOf<String>()
    val seenNumericIds = mutableSetOf<Int>()
    // cell -> the id that claimed it, so an overlap can name both parties.
    val claimed = mutableMapOf<Int, String>()
    var sensorOwner: String? = null

    for (i in 0 until entries.length()) {
        val entry = entries.optJSONObject(i)
            ?: return reject("BAD_JSON", "control $i is not an object")

        for (key in listOf("id", "type", "numericId", "row", "col")) {
            if (!entry.has(key)) return reject("MISSING_FIELD", "control $i is missing '$key'")
        }

        val id = entry.optString("id")
        if (!isValidId(id)) return reject("BAD_ID", id.ifBlank { "(blank)" })
        if (!seenIds.add(id)) return reject("DUPLICATE_ID", id)

        val tag = entry.optString("type")
        if (tag == ControlType.PLACEHOLDER.tag) {
            return reject("TYPE_NOT_PLACEABLE", "$id is a placeholder")
        }
        val type = ControlType.entries.firstOrNull { it.tag == tag && it.isAddable }
            ?: return reject("UNKNOWN_TYPE", tag)

        if (entry.has("typeCode") && entry.optInt("typeCode", -1) != type.code) {
            return reject(
                "TYPE_CODE_MISMATCH",
                "$id: typeCode ${entry.optInt("typeCode", -1)} != ${type.code}"
            )
        }

        val numericId = entry.optInt("numericId", -1)
        if (numericId !in 0..255) return reject("BAD_NUMERIC_ID", "$id: $numericId")
        if (!seenNumericIds.add(numericId)) return reject("DUPLICATE_NUMERIC_ID", "$id: $numericId")

        val row = entry.optInt("row", -1)
        val col = entry.optInt("col", -1)

        // Only one device orientation exists, so a second sensor control would stream the
        // same values twice under a different name.
        if (type == ControlType.SENSOR) {
            sensorOwner?.let {
                return reject("DUPLICATE_SENSOR", "$it and $id: only one sensor control is allowed")
            }
            sensorOwner = id
            if (orientationProvider == null) {
                return reject("UNKNOWN_TYPE", "$id: this device has no rotation sensor")
            }
        }

        val control = when (type) {
            ControlType.THUMBSTICK -> {
                // Four optional flat keys, one pair per axis, defaulting to +/-256. Absent
                // is normal: a layout that does not care about ranges omits them entirely.
                val xLow = entry.optInt("xMin", THUMB_DEFAULT_MIN)
                val xHigh = entry.optInt("xMax", THUMB_DEFAULT_MAX)
                val yLow = entry.optInt("yMin", THUMB_DEFAULT_MIN)
                val yHigh = entry.optInt("yMax", THUMB_DEFAULT_MAX)

                for ((axis, pair) in listOf("x" to (xLow to xHigh), "y" to (yLow to yHigh))) {
                    val (low, high) = pair
                    if (low >= high) {
                        return reject("BAD_RANGE", "$id: $axis min $low >= max $high")
                    }
                    if (low < Short.MIN_VALUE || high > Short.MAX_VALUE) {
                        return reject("BAD_RANGE", "$id: $axis bounds outside i16")
                    }
                }
                Thumbstick(id, row, col, xLow, xHigh, yLow, yHigh)
            }
            ControlType.SWITCH -> SwitchButton(id, row, col)
            ControlType.THREEWAY_SWITCH -> ThreewaySwitch(id, row, col)
            ControlType.BUTTON -> RegularButton(id, row, col)
            ControlType.SENSOR -> SensorControl(id, row, col, orientationProvider!!)
            ControlType.SLIDER -> {
                val orientationTag = entry.optString("orientation")
                val orientation = when (orientationTag) {
                    "VERTICAL" -> Orientation.VERTICAL
                    "HORIZONTAL" -> Orientation.HORIZONTAL
                    else -> return reject("BAD_SLIDER", "$id: orientation '$orientationTag'")
                }
                if (!entry.has("size")) return reject("MISSING_FIELD", "$id is missing 'size'")
                val size = entry.optInt("size", -1)
                val maxSize = if (orientation == Orientation.VERTICAL) GridSpec.ROWS else GridSpec.COLS
                if (size < SLIDER_MIN_SIZE || size > maxSize) {
                    return reject("BAD_SLIDER", "$id: size $size outside $SLIDER_MIN_SIZE..$maxSize")
                }

                val min = entry.optInt("min", -100)
                val max = entry.optInt("max", 100)
                if (min >= max) return reject("BAD_SLIDER", "$id: min $min >= max $max")
                if (min < Short.MIN_VALUE || max > Short.MAX_VALUE) {
                    return reject("BAD_SLIDER", "$id: bounds outside i16")
                }
                // Bounds are integers on the wire and quantised to i16 steps; carrying them
                // as Float here only matches the existing Slider signature.
                Slider(id, row, col, size, orientation, min.toFloat(), max.toFloat())
            }
            ControlType.PLACEHOLDER -> return reject("TYPE_NOT_PLACEABLE", id)
        }

        // Spans are derived above by each constructor; a declared one is only an assertion.
        if (entry.has("rowSpan") && entry.optInt("rowSpan", -1) != control.rowSpan) {
            return reject(
                "SPAN_MISMATCH",
                "$id: rowSpan ${entry.optInt("rowSpan", -1)} != ${control.rowSpan}"
            )
        }
        if (entry.has("colSpan") && entry.optInt("colSpan", -1) != control.colSpan) {
            return reject(
                "SPAN_MISMATCH",
                "$id: colSpan ${entry.optInt("colSpan", -1)} != ${control.colSpan}"
            )
        }

        if (row < 0 || col < 0 ||
            row + control.rowSpan > GridSpec.ROWS ||
            col + control.colSpan > GridSpec.COLS
        ) {
            return reject(
                "OUT_OF_BOUNDS",
                "$id at ($row,$col) ${control.rowSpan}x${control.colSpan}"
            )
        }

        for (r in row until row + control.rowSpan) {
            for (c in col until col + control.colSpan) {
                val cell = r * GridSpec.COLS + c
                val other = claimed[cell]
                if (other != null) {
                    return reject("OVERLAP", "$other and $id both cover cell ($r,$c)")
                }
                claimed[cell] = id
            }
        }

        // Appearance: cosmetic, and applied to every type. Both are optional; absent means
        // the app's own default. `label` is capped at LABEL_MAX_CHARS by the setter, so an
        // overlong one is truncated rather than rejected -- the server validates the length
        // when authoring, and being lenient here means a stricter server can never lock an
        // older app out over a purely decorative field.
        control.label = entry.optString("label", "")
        control.backgroundArgb = parseColor(entry.optString("color", ""))

        control.numericId = numericId
        controls.add(control)
    }

    return LayoutResult.Valid(root.optString("name", "Untitled"), controls)
}

/**
 * `#RRGGBB` or `#AARRGGBB` -> a packed ARGB Int, or null for the theme default.
 *
 * A string on the wire rather than a number because a packed ARGB such as `0xFF6E1F1F` is
 * 4,285,079,327 unsigned, which overflows a signed 32-bit JSON integer and would arrive as
 * something else entirely. Six digits are given full opacity, since a layout asking for a
 * colour means an opaque tile.
 *
 * An unparseable value yields null — the default fill — rather than failing the layout: a
 * dashboard is still perfectly usable in the wrong colour, and rejecting the whole thing
 * over one bad swatch would be a poor trade.
 */
private fun parseColor(raw: String): Int? {
    val text = raw.trim().removePrefix("#")
    if (text.length != 6 && text.length != 8) return null
    val value = text.toLongOrNull(16) ?: return null
    return if (text.length == 6) (0xFF000000L or value).toInt() else value.toInt()
}

/** 1-32 characters of `A-Z a-z 0-9 _ -`. Dots are excluded: a thumbstick's fields append them. */
private fun isValidId(id: String): Boolean =
    id.isNotEmpty() && id.length <= 32 && id.all { ch ->
        // Explicitly ASCII: Char.isLetterOrDigit() accepts any Unicode letter, which would
        // let an accented id through here and fail on the server, which checks A-Za-z0-9.
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' || ch == '-'
    }
