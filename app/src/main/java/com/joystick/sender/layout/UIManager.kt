package com.joystick.sender.layout

import androidx.compose.runtime.mutableStateListOf
import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.ControlType
import com.joystick.sender.model.MAX_UINT8
import com.joystick.sender.model.UNASSIGNED_NUMERIC_ID
import com.joystick.sender.model.Orientation
import com.joystick.sender.model.PlaceholderButton
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.SensorControl
import com.joystick.sender.model.Slider
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.sensor.RotationSnapshot

/** Shortest slider worth building. A single-cell slider has no usable travel. */
const val SLIDER_MIN_SIZE = 2

/**
 * Owns the dashboard layout: which controls exist and where they sit on the grid.
 *
 * This is the app's state holder. It survives recomposition because it is created once by
 * MainActivity and merely *read* by the composables. [controls] is a `mutableStateListOf`,
 * so adding or removing a control automatically redraws the dashboard.
 *
 * ## The covering invariant
 *
 * Every cell of the grid is covered by exactly one control. Real controls cover their whole
 * span; every cell not claimed by a real control is covered by its own 1x1
 * [PlaceholderButton]. [initializeEmptyGrid], [addControl] and [deleteControl] all preserve
 * this, which is what lets "is this cell free?" be answered by a single lookup, and lets a
 * deleted control's footprint be handed straight back to placeholders.
 */
class UIManager(private val orientationProvider: (() -> RotationSnapshot)? = null) {

    /** Every control on screen, real ones and auto-generated placeholders alike. */
    val controls = mutableStateListOf<ControlButton>()

    /**
     * Is a [SensorControl] on the dashboard right now?
     *
     * Reading [controls] makes this observable from a composable, so the options menu greys
     * out OpenTrack the moment a layout brings a sensor control in.
     */
    val hasSensorControl: Boolean
        get() = controls.any { it is SensorControl }

    /**
     * Called whenever the answer to [hasSensorControl] changes.
     *
     * MainActivity uses it to stop the OpenTrack stream: the two cannot both consume the
     * rotation data, and a stream already running when a sensor layout arrives has to be
     * shut down rather than left to fight over the sensor.
     */
    var onSensorPresenceChanged: ((Boolean) -> Unit)? = null

    // ==========================================================================
    // Layout construction
    // ==========================================================================

    /**
     * Builds the default dashboard.
     *
     * Two phases, and the order matters:
     *  1. Place the real controls at their fixed coordinates.
     *  2. Sweep every cell of the grid and drop a [PlaceholderButton] into any cell that is
     *     not already covered by a real control, establishing the covering invariant.
     */
    fun initializeEmptyGrid() {
        controls.clear()

        // --- Phase 1: the hand-authored layout -------------------------------------
        val manualControls = listOf(
            // Ranges left at the Thumbstick defaults (+/-256 per axis).
            Thumbstick("thumb_1", row = 0, col = 0),
            Slider("throttle_v", row = 0, col = 4, size = 3, orientation = Orientation.VERTICAL),
            Slider("pitch_h", row = 3, col = 4, size = 3, orientation = Orientation.HORIZONTAL),
            // Column 2 holds the discrete controls, stacked: push button, on/off lever,
            // three-position lever.
            RegularButton("fire_btn", row = 0, col = 2),
            SwitchButton("gear_switch", row = 1, col = 2),
            ThreewaySwitch("flap_switch", row = 2, col = 2)
        )
        manualControls.forEach { control ->
            control.numericId = nextNumericId()
            controls.add(control)
        }

        // --- Phase 2: fill every remaining cell with a placeholder ------------------
        fillWithPlaceholders(0, 0, GridSpec.ROWS, GridSpec.COLS)
    }

    // ==========================================================================
    // Occupancy queries
    // ==========================================================================

    /** The control covering a cell, or `null` if the cell is off-grid or uncovered. */
    fun controlAt(row: Int, col: Int): ControlButton? {
        if (row !in 0 until GridSpec.ROWS || col !in 0 until GridSpec.COLS) return null
        return controls.firstOrNull { it.covers(row, col) }
    }

    /**
     * Is this cell available to build on? Placeholders count as empty space; anything else
     * (and anything off-grid) blocks.
     */
    fun isCellFree(row: Int, col: Int): Boolean {
        if (row !in 0 until GridSpec.ROWS || col !in 0 until GridSpec.COLS) return false
        val occupant = controlAt(row, col)
        return occupant == null || occupant is PlaceholderButton
    }

    /** Can a `rowSpan` x `colSpan` rectangle anchored at (row, col) be placed? */
    fun canPlace(row: Int, col: Int, rowSpan: Int, colSpan: Int): Boolean {
        for (r in row until row + rowSpan) {
            for (c in col until col + colSpan) {
                if (!isCellFree(r, c)) return false
            }
        }
        return true
    }

    /**
     * How many cells wide a control anchored at (row, col) may be — i.e. the run of free
     * cells to the right, stopping at the first occupied cell or the grid edge.
     */
    fun maxColSpanAt(row: Int, col: Int): Int {
        var span = 0
        while (isCellFree(row, col + span)) span++
        return span
    }

    /**
     * How many cells tall a control anchored at (row, col) may be **at a given width**.
     *
     * Width and height trade off against each other: a free region might allow 1x8 or 4x1
     * but not 4x8. So the caller picks a width first and this reports the tallest rectangle
     * that is entirely free at that width — which is why the answer must be recomputed (and
     * the user's chosen height re-clamped) whenever the width changes.
     */
    fun maxRowSpanAt(row: Int, col: Int, colSpan: Int): Int {
        var span = 0
        while (canPlace(row, col, span + 1, colSpan)) span++
        return span
    }

    // ==========================================================================
    // Layout mutation
    // ==========================================================================

    /**
     * Removes a control and hands its whole footprint back to placeholders, so a 2x2
     * thumbstick becomes four separate empty cells.
     *
     * Deleting a placeholder is a no-op — that would punch a hole in the covering invariant
     * and leave a cell that renders nothing.
     */
    fun deleteControl(control: ControlButton) {
        if (control is PlaceholderButton) return
        if (!controls.remove(control)) return
        fillWithPlaceholders(control.row, control.col, control.rowSpan, control.colSpan)
    }

    /**
     * Builds a control of [type] anchored at (row, col) and places it on the grid, clearing
     * the placeholders it lands on.
     *
     * The size arguments are only read by the types that can vary — see
     * [ControlType.Sizing]. Everything else derives its span from its own constructor, which
     * is why the footprint is read back off the constructed control rather than passed in.
     *
     * @return the new control, or `null` if it would not fit (the caller should have checked
     *         first; this is a guard against a stale dialog acting on a changed grid).
     */
    fun addControl(
        type: ControlType,
        row: Int,
        col: Int,
        sliderSize: Int = SLIDER_MIN_SIZE,
        sliderOrientation: Orientation = Orientation.HORIZONTAL
    ): ControlButton? {
        // Placeholders are generated to fill empty cells, never placed on purpose; the add
        // dialog filters them out, and this guards the path anyway.
        if (!type.isAddable) return null

        val id = nextId(type)
        val control = when (type) {
            ControlType.PLACEHOLDER -> return null
            ControlType.THUMBSTICK -> Thumbstick(id, row, col)
            ControlType.SLIDER -> Slider(id, row, col, sliderSize, sliderOrientation)
            ControlType.SWITCH -> SwitchButton(id, row, col)
            ControlType.THREEWAY_SWITCH -> ThreewaySwitch(id, row, col)
            ControlType.BUTTON -> RegularButton(id, row, col)
            // Needs the sensor, and only one may exist: a second would stream the same
            // three values under another name.
            ControlType.SENSOR -> {
                if (orientationProvider == null || hasSensorControl) return null
                SensorControl(id, row, col, orientationProvider)
            }
        }

        if (!canPlace(row, col, control.rowSpan, control.colSpan)) return null

        // Clear the empty cells the new control is about to occupy. canPlace has already
        // guaranteed these are placeholders and nothing else.
        controls.removeAll { existing ->
            existing is PlaceholderButton &&
                existing.row in row until row + control.rowSpan &&
                existing.col in col until col + control.colSpan
        }
        control.numericId = nextNumericId()
        controls.add(control)
        return control
    }

    /**
     * Next free id for a type: `switch_1`, `switch_2`, and so on.
     *
     * Derived by probing the live list rather than kept in a counter field, so ids stay
     * unique no matter what has been deleted, and a freed number gets reused instead of
     * climbing forever. Coordinate-based ids were the alternative and were rejected — the id
     * is what the PC receiver keys on, so it must not change if a control is ever moved.
     */
    fun nextId(type: ControlType): String {
        var n = 1
        while (controls.any { it.id == "${type.idPrefix}_$n" }) n++
        return "${type.idPrefix}_$n"
    }

    /**
     * Lowest unused numeric id, or [UNASSIGNED_NUMERIC_ID] if all 256 are taken.
     *
     * Placeholders are skipped entirely — they are never transmitted, and with most of a
     * 32-cell grid empty they would otherwise consume most of the range for nothing. As with
     * [nextId], the value is derived by probing the live list rather than held in a counter,
     * so a deleted control's id becomes available again.
     *
     * Unlike the string [id], this is only unique **within a running session**: the same
     * number can refer to a different control after an edit, so the receiver has to be told
     * about layout changes before it can trust one.
     */
    fun nextNumericId(): Int {
        for (candidate in 0..MAX_UINT8) {
            if (controls.none { it !is PlaceholderButton && it.numericId == candidate }) {
                return candidate
            }
        }
        return UNASSIGNED_NUMERIC_ID
    }

    /**
     * Replaces the whole dashboard with a server-authored layout.
     *
     * A **full replace**, never a merge: whatever was on screen is discarded and every cell
     * the layout does not claim becomes a placeholder. That is what makes pushing a layout
     * idempotent, and it is why an operator's local edits vanish on the next reconnect.
     *
     * Atomic by construction — the controls arrive already parsed and fully validated by
     * [com.joystick.sender.net.tcp.parseLayout], so there is no failure path once this
     * begins and no way to leave a half-built screen.
     *
     * Numeric ids come from the server and are honoured exactly: not renumbered, not
     * compacted, not reordered. The server knows what every field of every frame refers to
     * before the first one arrives, and that only holds if we do not touch them.
     */
    fun applyLayout(newControls: List<ControlButton>) {
        val had = hasSensorControl

        controls.clear()
        controls.addAll(newControls)
        fillWithPlaceholders(0, 0, GridSpec.ROWS, GridSpec.COLS)

        val has = hasSensorControl
        if (has != had) onSensorPresenceChanged?.invoke(has)
    }

    // ==========================================================================
    // Internals
    // ==========================================================================

    /** Drops a 1x1 placeholder into every cell of a rectangle that nothing else covers. */
    private fun fillWithPlaceholders(row: Int, col: Int, rowSpan: Int, colSpan: Int) {
        for (r in row until row + rowSpan) {
            for (c in col until col + colSpan) {
                if (controls.none { it.covers(r, c) }) {
                    controls.add(PlaceholderButton("ph_${r}_${c}", r, c))
                }
            }
        }
    }
}

/**
 * Does this control's footprint include the given cell?
 *
 * The check has to account for spans — a 2x2 thumbstick at (0,0) occupies four cells, not
 * one — hence a range test on both axes rather than equality on `row`/`col`.
 */
private fun ControlButton.covers(row: Int, col: Int): Boolean =
    row >= this.row && row < this.row + rowSpan &&
        col >= this.col && col < this.col + colSpan
