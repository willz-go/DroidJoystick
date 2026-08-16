package com.joystick.sender.model

/** Largest value a [ControlType.code] or a control's numeric id may take (uint8). */
const val MAX_UINT8 = 255

/**
 * The registry of every control type, including the ones the user cannot add.
 *
 * This serves two jobs at once:
 *
 *  - **The add dialog** lists the entries where [isAddable] is true, and uses [sizing] to
 *    decide what to ask about a control's footprint.
 *  - **The wire protocol** uses [code], a uint8 that identifies the type of a control in a
 *    packet. Nothing streams it yet — the control payload is still to be designed — but the
 *    codes are fixed now so that both ends can be written against them.
 *
 * [code] values are part of an external contract: once a receiver is written against them
 * they must not be renumbered, and a removed type's code must not be recycled.
 *
 * @param displayName human-readable label shown in the add dialog.
 * @param idPrefix    prefix for auto-generated string ids: `"switch"` yields `switch_1`, …
 * @param tag         machine-readable tag used in the JSON layout config.
 * @param code        uint8 type code for the binary protocol. Stable, never renumber.
 * @param sizing      how the add dialog may size this control — see [Sizing].
 * @param isAddable   false for types the user cannot place by hand (placeholders).
 */
enum class ControlType(
    val displayName: String,
    val idPrefix: String,
    val tag: String,
    val code: Int,
    val sizing: Sizing,
    val isAddable: Boolean = true
) {
    PLACEHOLDER("Empty cell", "ph", "placeholder", 0, Sizing.SINGLE_CELL, isAddable = false),
    THUMBSTICK("Thumbstick", "thumb", "thumbstick", 1, Sizing.FIXED_2X2),
    SLIDER("Slider", "slider", "slider", 2, Sizing.LENGTH),
    SWITCH("On/Off Switch", "switch", "switch", 3, Sizing.SINGLE_CELL),
    THREEWAY_SWITCH("3-Way Switch", "threeway", "threeway_switch", 4, Sizing.SINGLE_CELL),
    BUTTON("Push Button", "button", "button", 5, Sizing.SINGLE_CELL),

    /**
     * Device orientation as three axes. Single cell, but the only 1x1 control that
     * contributes more than one field — yaw, pitch and roll. Placing one disables
     * OpenTrack forwarding, since the rotation data becomes a controller input.
     */
    SENSOR("Sensor", "sensor", "sensor", 6, Sizing.SINGLE_CELL);

    /**
     * How much freedom the user has over a control's footprint.
     *
     * Spans are NOT free parameters on every type — [Thumbstick] hardcodes 2x2 and [Slider]
     * derives its spans from a length plus an orientation. So the dialog asks only for what
     * each type can actually vary, rather than offering a generic rowSpan/colSpan picker
     * that most types would have to ignore.
     */
    enum class Sizing {
        /** Always 1x1. Nothing to ask the user. */
        SINGLE_CELL,

        /** Always 2x2 ([Thumbstick]). Offered only when a free 2x2 area exists. */
        FIXED_2X2,

        /** Variable length along a chosen axis ([Slider]). Cross-axis is always 1. */
        LENGTH
    }
}
