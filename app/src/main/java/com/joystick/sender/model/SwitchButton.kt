package com.joystick.sender.model

/**
 * A two-state (on/off) switch occupying a single grid cell.
 *
 * NOT IMPLEMENTED YET: the model carries no state field and the UI draws a static "SWITCH"
 * label. To finish it, add `var isOn by mutableStateOf(false)` here and implement the
 * toggle in `ui/controls/SwitchControl.kt`.
 */
class SwitchButton(id: String, row: Int, col: Int) : ControlButton(id, "switch", row, col)
