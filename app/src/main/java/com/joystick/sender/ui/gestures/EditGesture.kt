package com.joystick.sender.ui.gestures

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull

/** How long both fingers must stay down before the edit gesture fires. */
const val EDIT_HOLD_MILLIS = 1000L

/** Fingers required. Two, because no normal control interaction uses more than one. */
private const val REQUIRED_FINGERS = 2

/**
 * Fires [onTriggered] when two fingers are held on this element for [holdMillis].
 *
 * This is the "edit this tile" gesture. It has to coexist with each control's own gestures
 * without either interfering with the other, which it does in two ways:
 *
 * 1. **It listens on [PointerEventPass.Initial].** That pass runs parent-before-child, so
 *    when this modifier sits on the tile wrapper — outside the control's own `pointerInput`
 *    — it sees every event first and can claim it before the control reacts.
 *
 * 2. **It only wakes up on the second finger.** One finger is a legitimate control input and
 *    is left completely alone. The moment a second lands, this gesture starts consuming
 *    events, and consumption is what cleans up the interaction already in progress: the
 *    existing detectors all treat a consumed event as a cancellation, so the thumbstick
 *    springs back to centre and a held button releases, with no extra wiring here.
 *
 * Finger *movement* does not cancel the hold — only lifting does. Two fingers planted on a
 * tile is unambiguous, so demanding they also stay perfectly still would just make the
 * gesture hard to trigger.
 *
 * @param key         restart key for the underlying `pointerInput`. Pass something identifying
 *                    the tile (its control id), so recycling a slot for a different control
 *                    rebuilds the handler instead of leaving it bound to the old one.
 * @param holdMillis  how long both fingers must remain down.
 * @param onTriggered invoked once per gesture, at the moment the hold completes — not on release.
 */
fun Modifier.twoFingerHold(
    key: Any?,
    holdMillis: Long = EDIT_HOLD_MILLIS,
    onTriggered: () -> Unit
): Modifier = pointerInput(key) {
    awaitPointerEventScope {
        while (true) {
            // --- Phase 1: idle until a second finger lands ----------------------------
            // Single-finger events fall through untouched so normal control use is unaffected.
            val start = awaitPointerEvent(PointerEventPass.Initial)
            if (start.changes.count { it.pressed } < REQUIRED_FINGERS) continue
            start.changes.forEach { it.consume() }

            // --- Phase 2: hold ------------------------------------------------------
            // Returns null on timeout (the hold completed) or Unit if a finger lifted early.
            // Nothing arrives at all while the fingers are still, which is the normal path
            // to the timeout.
            val liftedEarly = withTimeoutOrNull(holdMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                    if (event.changes.count { it.pressed } < REQUIRED_FINGERS) break
                }
            }
            if (liftedEarly == null) onTriggered()

            // --- Phase 3: drain -----------------------------------------------------
            // Swallow everything up to the last finger leaving, so the release cannot be
            // read as a tap by the control underneath once the dialog is up.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}
