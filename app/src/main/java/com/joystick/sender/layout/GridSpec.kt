package com.joystick.sender.layout

/**
 * The single source of truth for the dashboard grid dimensions.
 *
 * Both the layout generator ([UIManager.initializeEmptyGrid]) and the renderer
 * (`ui/DashboardScreen.kt`) read these constants. Previously the numbers 4 and 8 were
 * duplicated in both places, which meant changing the grid size silently broke one of them.
 */
object GridSpec {
    /** Number of rows the screen is divided into. */
    const val ROWS = 4

    /** Number of columns the screen is divided into. */
    const val COLS = 8
}
