package com.joystick.sender.model

/**
 * The catalogue of control types a user can add to the grid at runtime.
 *
 * This is the bridge between the "add control" dialog and the concrete model classes: the
 * dialog lists these entries, and `UIManager.addControl` switches on one to construct the
 * matching [ControlButton]. Adding a new control type means adding an entry here as well as
 * a model, a composable, and a branch in `ControlRenderer`.
 *
 * @param displayName human-readable label shown in the add dialog.
 * @param idPrefix    prefix for auto-generated ids: `"switch"` yields `switch_1`, `switch_2`, …
 *                    Kept in sync with the hand-authored ids already in the default layout.
 * @param sizing      how the dialog should let the user size this control — see [Sizing].
 */
enum class ControlType(
    val displayName: String,
    val idPrefix: String,
    val sizing: Sizing
) {
    THUMBSTICK("Thumbstick", "thumb", Sizing.FIXED_2X2),
    SLIDER("Slider", "slider", Sizing.LENGTH),
    SWITCH("On/Off Switch", "switch", Sizing.SINGLE_CELL),
    THREEWAY_SWITCH("3-Way Switch", "threeway", Sizing.SINGLE_CELL),
    BUTTON("Push Button", "button", Sizing.SINGLE_CELL);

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
