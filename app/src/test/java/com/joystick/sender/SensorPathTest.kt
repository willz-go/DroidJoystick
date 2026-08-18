package com.joystick.sender

import com.joystick.sender.model.SENSOR_AXIS_MAX
import com.joystick.sender.model.SENSOR_AXIS_MIN
import com.joystick.sender.model.SensorControl
import com.joystick.sender.model.THUMB_DEFAULT_MAX
import com.joystick.sender.model.THUMB_DEFAULT_MIN
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.model.centreOf
import com.joystick.sender.model.deflectionToValue
import com.joystick.sender.model.angleToAxis
import com.joystick.sender.net.control.buildControlSchema
import com.joystick.sender.net.tcp.LayoutResult
import com.joystick.sender.net.tcp.parseLayout
import com.joystick.sender.sensor.RotationSnapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Exercises the whole sensor path off-device: a server layout in, packed UDP bytes out.
 *
 * This is the path that was reported as "no sensor streaming", so it is tested end to end
 * rather than in pieces — parse the exact payload the Python builder emits, apply it, build
 * the frame descriptor from the resulting controls, and decode the bytes back.
 */
class SensorPathTest {

    /** The payload `layout_model.Layout.to_wire()` produces for a sensor + a button. */
    private val serverPayload = """
        {"version":1,"name":"Test","grid":{"rows":4,"cols":8},"controls":[
        {"id":"thumb_1","type":"thumbstick","typeCode":1,"numericId":0,"row":0,"col":0,"rowSpan":2,"colSpan":2},
        {"id":"sensor_1","type":"sensor","typeCode":6,"numericId":1,"row":0,"col":2,"rowSpan":1,"colSpan":1},
        {"id":"fire","type":"button","typeCode":5,"numericId":2,"row":0,"col":3,"rowSpan":1,"colSpan":1}]}
    """.trimIndent().replace("\n", "")

    private var pose = RotationSnapshot(0f, 0f, 0f)
    private val provider: () -> RotationSnapshot = { pose }

    @Test
    fun `server payload parses and yields a sensor control`() {
        val result = parseLayout(serverPayload, provider)
        assertTrue("expected Valid, got $result", result is LayoutResult.Valid)

        val controls = (result as LayoutResult.Valid).controls
        assertEquals(3, controls.size)
        assertEquals(1, controls.count { it is SensorControl })
        assertEquals(listOf(0, 1, 2), controls.map { it.numericId })
    }

    @Test
    fun `schema built from the parsed layout contains the three sensor fields`() {
        val controls = (parseLayout(serverPayload, provider) as LayoutResult.Valid).controls
        val schema = buildControlSchema(controls)

        assertEquals(
            listOf("thumb_1.x", "thumb_1.y", "sensor_1.yaw", "sensor_1.pitch", "sensor_1.roll", "fire"),
            schema.fields.map { it.name }
        )
        val sensorFields = schema.fields.filter { it.name.startsWith("sensor_1.") }
        assertEquals(listOf(0, 1, 2), sensorFields.map { it.axis })
        assertEquals(listOf(6, 6, 6), sensorFields.map { it.typeCode })
        sensorFields.forEach {
            assertEquals(SENSOR_AXIS_MIN, it.min)
            assertEquals(SENSOR_AXIS_MAX, it.max)
            assertEquals(1, it.scale)
        }
        // 4 header + 2+2 thumb + 2+2+2 sensor + 1 button
        assertEquals(15, schema.frameBytes)
    }

    @Test
    fun `descriptor json declares the sensor fields with explicit offsets`() {
        val controls = (parseLayout(serverPayload, provider) as LayoutResult.Valid).controls
        val json = JSONObject(buildControlSchema(controls).toJson())
        val fields = json.getJSONArray("fields")

        assertEquals(6, json.getInt("fieldCount"))
        assertEquals(15, json.getInt("frameBytes"))

        val byName = (0 until fields.length())
            .map { fields.getJSONObject(it) }
            .associateBy { it.getString("name") }

        assertEquals(8, byName.getValue("sensor_1.yaw").getInt("offset"))
        assertEquals(10, byName.getValue("sensor_1.pitch").getInt("offset"))
        assertEquals(12, byName.getValue("sensor_1.roll").getInt("offset"))
        assertEquals("i16", byName.getValue("sensor_1.yaw").getString("format"))
    }

    @Test
    fun `packed frame carries the live sensor values`() {
        val controls = (parseLayout(serverPayload, provider) as LayoutResult.Valid).controls
        val schema = buildControlSchema(controls)

        pose = RotationSnapshot(yaw = 90f, pitch = -45f, roll = 180f)
        val frame = ByteBuffer.wrap(schema.buildFrame(7)).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals(1, frame.get().toInt())          // version
        assertEquals(6, frame.get().toInt())          // fieldCount
        assertEquals(7, frame.getShort().toInt())     // sequence
        frame.getShort(); frame.getShort()            // thumbstick x, y

        assertEquals(angleToAxis(90f).toShort(), frame.getShort())
        assertEquals(angleToAxis(-45f).toShort(), frame.getShort())
        assertEquals(angleToAxis(180f).toShort(), frame.getShort())

        // A live reading must actually reach the wire, not a frozen zero.
        assertTrue("sensor axes were all zero", angleToAxis(90f) != 0)
    }

    @Test
    fun `axis mapping spans the full i16 range from the float reading`() {
        assertEquals(0, angleToAxis(0f))
        assertEquals(SENSOR_AXIS_MAX, angleToAxis(180f))
        assertEquals(-SENSOR_AXIS_MAX, angleToAxis(-180f))
        // 90/180 * 32767 = 16383.5, which rounds up. Integer-dividing the constant would
        // give 16383 and assert the wrong thing.
        assertEquals(16384, angleToAxis(90f))
        // Sub-degree precision survives: quantising to whole degrees first would collapse
        // these onto the same value.
        assertTrue(angleToAxis(10.00f) != angleToAxis(10.01f))
    }

    @Test
    fun `recentre makes the current pose read zero`() {
        val control = SensorControl("s", 0, 0, provider)
        pose = RotationSnapshot(30f, 20f, -10f)
        assertTrue(control.yawAxis != 0)

        control.recenter()
        assertEquals(0, control.yawAxis)
        assertEquals(0, control.pitchAxis)
        assertEquals(0, control.rollAxis)

        // Movement after re-centring is measured from the new datum.
        pose = RotationSnapshot(40f, 20f, -10f)
        assertEquals(angleToAxis(10f), control.yawAxis)

        // And the arc wraps rather than running off the end.
        pose = RotationSnapshot(-170f, 20f, -10f)
        assertEquals(angleToAxis(160f), control.yawAxis)
    }

    @Test
    fun `a device without a rotation sensor rejects a sensor layout instead of crashing`() {
        val result = parseLayout(serverPayload, null)
        assertTrue(result is LayoutResult.Rejected)
        assertEquals("UNKNOWN_TYPE", (result as LayoutResult.Rejected).code)
    }

    @Test
    fun `two sensor controls are rejected`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"s1","type":"sensor","numericId":0,"row":0,"col":0},
            {"id":"s2","type":"sensor","numericId":1,"row":0,"col":1}]}""".replace("\n", "")
        val result = parseLayout(payload, provider)
        assertEquals("DUPLICATE_SENSOR", (result as LayoutResult.Rejected).code)
    }

    @Test
    fun `thumbstick defaults to plus or minus 256 on both axes`() {
        val controls = (parseLayout(serverPayload, provider) as LayoutResult.Valid).controls
        val schema = buildControlSchema(controls)
        val axes = schema.fields.filter { it.name.startsWith("thumb_1.") }

        assertEquals(listOf(THUMB_DEFAULT_MIN, THUMB_DEFAULT_MIN), axes.map { it.min })
        assertEquals(listOf(THUMB_DEFAULT_MAX, THUMB_DEFAULT_MAX), axes.map { it.max })
        assertEquals(-256, THUMB_DEFAULT_MIN)
        assertEquals(256, THUMB_DEFAULT_MAX)
    }

    @Test
    fun `each thumbstick axis carries its own range`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"t","type":"thumbstick","numericId":0,"row":0,"col":0,
             "xMin":-1000,"xMax":1000,"yMin":0,"yMax":500}]}""".replace("\n", "")
        val controls = (parseLayout(payload, provider) as LayoutResult.Valid).controls
        val schema = buildControlSchema(controls)

        assertEquals(listOf(-1000, 0), schema.fields.map { it.min })
        assertEquals(listOf(1000, 500), schema.fields.map { it.max })
    }

    @Test
    fun `a spring-return stick rests at the centre of an asymmetric range`() {
        val stick = Thumbstick("t", 0, 0, xMin = 0, xMax = 500, yMin = -256, yMax = 256)
        assertEquals(250, stick.normalizedX)
        assertEquals(0, stick.normalizedY)

        stick.applyDeflection(1f, 1f)
        assertEquals(500, stick.normalizedX)
        assertEquals(256, stick.normalizedY)

        stick.applyDeflection(-1f, -1f)
        assertEquals(0, stick.normalizedX)
        assertEquals(-256, stick.normalizedY)

        stick.recenter()
        assertEquals(250, stick.normalizedX)
        assertEquals(0, stick.normalizedY)
    }

    @Test
    fun `deflection maps onto the range and clamps`() {
        assertEquals(0, deflectionToValue(0f, -256, 256))
        assertEquals(256, deflectionToValue(1f, -256, 256))
        assertEquals(-256, deflectionToValue(-1f, -256, 256))
        assertEquals(128, deflectionToValue(0.5f, -256, 256))
        // A pixel-maths overshoot must not escape the declared range.
        assertEquals(256, deflectionToValue(1.4f, -256, 256))
        assertEquals(-256, deflectionToValue(-1.4f, -256, 256))
        assertEquals(250, centreOf(0, 500))
    }

    @Test
    fun `a thumbstick with an inverted range is rejected`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"t","type":"thumbstick","numericId":0,"row":0,"col":0,
             "xMin":100,"xMax":-100}]}""".replace("\n", "")
        assertEquals("BAD_RANGE", (parseLayout(payload, provider) as LayoutResult.Rejected).code)
    }

    @Test
    fun `colour and label arrive from the layout`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"fire","type":"button","numericId":0,"row":0,"col":0,
             "label":"FIRE","color":"#FF6E1F1F"},
            {"id":"gear","type":"switch","numericId":1,"row":0,"col":1,"color":"#1B3F73"},
            {"id":"plain","type":"switch","numericId":2,"row":0,"col":2}]}""".replace("\n", "")
        val controls = (parseLayout(payload, provider) as LayoutResult.Valid).controls
        val byId = controls.associateBy { it.id }

        assertEquals("FIRE", byId.getValue("fire").label)
        // 0xFF6E1F1F is 4,285,079,327 unsigned -- it must survive as a negative Int rather
        // than overflowing to something else.
        assertEquals(0xFF6E1F1F.toInt(), byId.getValue("fire").backgroundArgb)

        // Six digits get full opacity.
        assertEquals(0xFF1B3F73.toInt(), byId.getValue("gear").backgroundArgb)

        assertEquals("", byId.getValue("plain").label)
        assertNull(byId.getValue("plain").backgroundArgb)
    }

    @Test
    fun `an overlong label is truncated and a bad colour falls back to the default`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"a","type":"button","numericId":0,"row":0,"col":0,
             "label":"TOOLONG","color":"not a colour"}]}""".replace("\n", "")
        val control = (parseLayout(payload, provider) as LayoutResult.Valid).controls.single()

        assertEquals(5, control.label.length)
        assertEquals("TOOLO", control.label)
        // A bad swatch must not cost the whole dashboard.
        assertNull(control.backgroundArgb)
    }

    @Test
    fun `appearance does not reach the frame`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"fire","type":"button","numericId":0,"row":0,"col":0,
             "label":"FIRE","color":"#FF6E1F1F"}]}""".replace("\n", "")
        val controls = (parseLayout(payload, provider) as LayoutResult.Valid).controls
        val schema = buildControlSchema(controls)

        // Cosmetic means cosmetic: one field, one byte, nothing about appearance.
        assertEquals(listOf("fire"), schema.fields.map { it.name })
        assertEquals(5, schema.frameBytes)
        assertFalse(schema.toJson().contains("color"))
        assertFalse(schema.toJson().contains("label"))
    }

    @Test
    fun `a layout the server would emit for every type is accepted`() {
        val payload = """{"version":1,"grid":{"rows":4,"cols":8},"controls":[
            {"id":"thumb_1","type":"thumbstick","typeCode":1,"numericId":0,"row":0,"col":0,"rowSpan":2,"colSpan":2},
            {"id":"throttle","type":"slider","typeCode":2,"numericId":1,"row":0,"col":4,"rowSpan":3,"colSpan":1,"orientation":"VERTICAL","size":3,"min":-100,"max":100},
            {"id":"gear","type":"switch","typeCode":3,"numericId":2,"row":1,"col":2,"rowSpan":1,"colSpan":1},
            {"id":"flap","type":"threeway_switch","typeCode":4,"numericId":3,"row":2,"col":2,"rowSpan":1,"colSpan":1},
            {"id":"fire","type":"button","typeCode":5,"numericId":4,"row":0,"col":2,"rowSpan":1,"colSpan":1},
            {"id":"sensor_1","type":"sensor","typeCode":6,"numericId":5,"row":3,"col":0,"rowSpan":1,"colSpan":1}]}""".replace("\n", "")
        val result = parseLayout(payload, provider)
        assertTrue("expected Valid, got $result", result is LayoutResult.Valid)

        val schema = buildControlSchema((result as LayoutResult.Valid).controls)
        assertEquals(
            listOf("thumb_1.x", "thumb_1.y", "throttle", "gear", "flap", "fire",
                   "sensor_1.yaw", "sensor_1.pitch", "sensor_1.roll"),
            schema.fields.map { it.name }
        )
    }
}
