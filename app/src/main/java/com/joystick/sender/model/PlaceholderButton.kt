package com.joystick.sender.model

/**
 * An empty 1x1 grid cell.
 *
 * Placeholders are generated automatically by `UIManager` to fill every cell that no real
 * control claimed. They exist so the grid always renders a complete, visible matrix — and
 * so a future "edit mode" has something to tap on when adding a control to a free slot.
 * They hold no value and send nothing.
 */
class PlaceholderButton(id: String, row: Int, col: Int) : ControlButton(id, ControlType.PLACEHOLDER, row, col)
