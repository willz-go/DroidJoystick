package com.joystick.sender

import com.joystick.sender.model.LABEL_MAX_CHARS
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.net.control.buildControlSchema
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The two cosmetic settings from the edit dialog: an on-tile label and a tile colour.
 *
 * The claim being tested is the one the dialog makes to the user — that appearance is
 * *only* appearance. So alongside the truncation rule there is a test that setting both on
 * every control leaves the frame descriptor and the packed bytes byte-for-byte identical.
 */
class ControlAppearanceTest {

    @Test
    fun `a control starts with no label and the default background`() {
        val button = RegularButton("fire_btn", row = 0, col = 0)

        assertEquals("", button.label)
        assertNull(button.backgroundArgb)
    }

    @Test
    fun `an overlong label is truncated by the model, not rejected`() {
        val button = RegularButton("fire_btn", row = 0, col = 0)

        button.label = "AFTERBURNER"

        assertEquals(LABEL_MAX_CHARS, button.label.length)
        assertEquals("AFTER", button.label)
    }

    @Test
    fun `a label at or below the limit is kept verbatim`() {
        val button = RegularButton("fire_btn", row = 0, col = 0)

        button.label = "GEAR"
        assertEquals("GEAR", button.label)

        button.label = ""
        assertEquals("", button.label)
    }

    @Test
    fun `appearance changes nothing about what a control streams`() {
        fun layout() = listOf(
            RegularButton("fire_btn", row = 0, col = 0).apply { numericId = 0 },
            SwitchButton("gear_switch", row = 0, col = 1).apply { numericId = 1 }
        )

        val plain = layout()
        val decorated = layout().onEach { control ->
            control.label = "LABEL"
            control.backgroundArgb = 0xFF6E1F1F.toInt()
        }

        // Same value on both sides, so any difference in the bytes is the decoration.
        (plain + decorated).filterIsInstance<SwitchButton>().forEach { it.isOn = true }

        val plainSchema = buildControlSchema(plain)
        val decoratedSchema = buildControlSchema(decorated)

        assertEquals(plainSchema.toJson(), decoratedSchema.toJson())
        assertEquals(plainSchema.frameBytes, decoratedSchema.frameBytes)
        assertArrayEquals(plainSchema.buildFrame(7), decoratedSchema.buildFrame(7))
    }
}
