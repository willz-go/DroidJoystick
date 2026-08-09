package com.joystick.sender.model

/**
 * A three-position switch (e.g. flaps up / neutral / down) occupying a single grid cell.
 *
 * NOT IMPLEMENTED YET: the model carries no state field and the UI draws a static "3-WAY"
 * label. To finish it, add a position field (-1 / 0 / +1, or a small enum) here and
 * implement the tap/drag interaction in `ui/controls/ThreewaySwitchControl.kt`.
 */
class ThreewaySwitch(id: String, row: Int, col: Int) : ControlButton(id, "threeway_switch", row, col)
