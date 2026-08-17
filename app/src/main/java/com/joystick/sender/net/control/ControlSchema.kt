package com.joystick.sender.net.control

import com.joystick.sender.model.ControlButton
import com.joystick.sender.model.PlaceholderButton
import com.joystick.sender.model.RegularButton
import com.joystick.sender.model.SENSOR_AXIS_MAX
import com.joystick.sender.model.SENSOR_AXIS_MIN
import com.joystick.sender.model.SensorControl
import com.joystick.sender.model.Slider
import com.joystick.sender.model.SwitchButton
import com.joystick.sender.model.ThreewaySwitch
import com.joystick.sender.model.Thumbstick
import com.joystick.sender.model.UNASSIGNED_NUMERIC_ID
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Version of the control frame layout. Bumped if the header or encoding rules change. */
const val CONTROL_FRAME_VERSION = 1

/** version(u8) + fieldCount(u8) + sequence(u16). */
const val CONTROL_FRAME_HEADER_BYTES = 4

/** How a single value is encoded on the wire. */
enum class FieldFormat(val wireName: String, val byteCount: Int) {
    U8("u8", 1),
    I8("i8", 1),
    I16("i16", 2)
}

/**
 * One streamed value.
 *
 * A control is not always one field: a thumbstick contributes two (x and y) and a
 * SensorControl contributes three (yaw, pitch, roll), which is why the schema is a flat list
 * of *fields* rather than a list of controls.
 *
 * [read] closes over the control instance, so the schema keeps the exact objects it
 * described alive and reads their live values every frame.
 *
 * @param name      human-readable, e.g. `thumb_1.x`. For diagnostics only.
 * @param numericId uint8 of the owning control.
 * @param typeCode  uint8 [com.joystick.sender.model.ControlType] code of the owning control.
 * @param axis      0 for single-value controls; 0 = x and 1 = y for a thumbstick;
 *                  0 = yaw, 1 = pitch, 2 = roll for a sensor.
 * @param scale     divide the raw integer by this to recover the real value. **RESERVED —
 *                  must be 1.** It exists so a finer-grained control can be added later
 *                  without a new frame version, but the mechanism is only half-built:
 *                  [ControlSchema.toJson] declares it and [ControlSchema.buildFrame] never
 *                  applies it, and [read] is typed `() -> Int` so the precision is rounded
 *                  away at the source anyway. The Python server rejects any schema
 *                  declaring a scale other than 1, so setting one here fails the handshake
 *                  rather than silently decoding every frame off by a constant factor.
 *                  Before changing it, read `technical_specs.md` 10.2 in the server repo —
 *                  four things have to change together, on both sides.
 */
class ControlField(
    val name: String,
    val numericId: Int,
    val typeCode: Int,
    val axis: Int,
    val format: FieldFormat,
    val scale: Int,
    val min: Int,
    val max: Int,
    val read: () -> Int
)

/**
 * The ordered set of fields the app will stream, plus the descriptor that tells the server
 * how to parse them.
 *
 * ## Why the server needs this
 *
 * The frame is a packed binary blob with no per-field tags — that is what keeps it small.
 * The server can only decode it if it already knows the field order, sizes and meanings,
 * which is exactly what [toJson] carries over TCP before streaming starts.
 *
 * ## The snapshot rule
 *
 * A schema is built **once**, at negotiation time, from the controls that existed then, and
 * it holds references to those exact objects. Controls added later are not streamed, and
 * controls deleted later keep reporting their last value, because the frame layout the
 * server was told about must not change underneath it. Editing the layout therefore requires
 * a reconnect to take effect — see technical_data.md.
 */
class ControlSchema(val fields: List<ControlField>) {

    /** Total size of one frame. Fixed for the life of the schema. */
    val frameBytes: Int =
        CONTROL_FRAME_HEADER_BYTES + fields.sumOf { it.format.byteCount }

    /**
     * The descriptor sent over TCP. Single-line JSON, so it fits the line-delimited
     * control plane.
     *
     * Byte offsets are included explicitly rather than left for the server to accumulate:
     * it makes the contract checkable, and a mismatch shows up as a bad offset instead of
     * silently shifted values.
     */
    fun toJson(): String {
        val fieldArray = JSONArray()
        var offset = CONTROL_FRAME_HEADER_BYTES
        fields.forEach { field ->
            fieldArray.put(
                JSONObject().apply {
                    put("offset", offset)
                    put("name", field.name)
                    put("numericId", field.numericId)
                    put("typeCode", field.typeCode)
                    put("axis", field.axis)
                    put("format", field.format.wireName)
                    put("scale", field.scale)
                    put("min", field.min)
                    put("max", field.max)
                }
            )
            offset += field.format.byteCount
        }

        return JSONObject().apply {
            put("version", CONTROL_FRAME_VERSION)
            put("byteOrder", "little")
            put("frameBytes", frameBytes)
            put("headerBytes", CONTROL_FRAME_HEADER_BYTES)
            put("fieldCount", fields.size)
            put("fields", fieldArray)
        }.toString()
    }

    /**
     * Packs the current value of every field into one datagram.
     *
     * Little-endian throughout, matching the OpenTrack frame so the whole app speaks one
     * byte order.
     *
     * @param sequence wrapping counter, so the server can spot dropped or reordered
     *                 datagrams — UDP guarantees neither.
     */
    fun buildFrame(sequence: Int): ByteArray {
        val buffer = ByteBuffer.allocate(frameBytes).order(ByteOrder.LITTLE_ENDIAN)

        buffer.put(CONTROL_FRAME_VERSION.toByte())
        buffer.put(fields.size.toByte())
        buffer.putShort((sequence and 0xFFFF).toShort())

        fields.forEach { field ->
            val value = field.read()
            when (field.format) {
                FieldFormat.U8, FieldFormat.I8 -> buffer.put(value.toByte())
                FieldFormat.I16 -> buffer.putShort(value.toShort())
            }
        }

        return buffer.array()
    }
}

/**
 * Builds the schema for the controls currently on the grid.
 *
 * Placeholders and anything without a numeric id are excluded — they have nothing to report.
 * Fields are ordered by the owning control's numeric id, then by axis, so the order is
 * deterministic and reproducible rather than dependent on list insertion order.
 */
fun buildControlSchema(controls: List<ControlButton>): ControlSchema {
    val fields = controls
        .filter { it !is PlaceholderButton && it.numericId != UNASSIGNED_NUMERIC_ID }
        .sortedBy { it.numericId }
        .flatMap { control -> fieldsFor(control) }

    return ControlSchema(fields)
}

/** Expands one control into the field(s) it contributes. */
private fun fieldsFor(control: ControlButton): List<ControlField> = when (control) {

    // Multi-field: one axis each for x and y. (SensorControl is the other one.)
    // Ranges come from the model, independently per axis, so a stick configured to
    // something other than the default is described accurately rather than assumed.
    is Thumbstick -> listOf(
        axisField(control, "x", 0, control.xMin, control.xMax) { control.normalizedX },
        axisField(control, "y", 1, control.yMin, control.yMax) { control.normalizedY }
    )

    // Range comes from the model, so a slider configured to something other than -100..100
    // is described accurately rather than assumed.
    is Slider -> listOf(
        ControlField(
            name = control.id,
            numericId = control.numericId,
            typeCode = control.typeCode,
            axis = 0,
            format = FieldFormat.I16,
            scale = 1,
            min = control.min.roundToInt(),
            max = control.max.roundToInt(),
            read = { control.currentValue.roundToInt() }
        )
    )

    // Three fields from one cell. Values are axis positions over the full i16 range, not
    // angles — see SensorControl. Axis 0/1/2 mirrors the thumbstick's 0/1 convention.
    is SensorControl -> listOf(
        sensorField(control, "yaw", axis = 0) { control.yawAxis },
        sensorField(control, "pitch", axis = 1) { control.pitchAxis },
        sensorField(control, "roll", axis = 2) { control.rollAxis }
    )

    is SwitchButton -> listOf(discreteField(control, FieldFormat.U8, 0, 1) { control.value })
    is RegularButton -> listOf(discreteField(control, FieldFormat.U8, 0, 1) { control.value })
    is ThreewaySwitch -> listOf(discreteField(control, FieldFormat.I8, -1, 1) { control.value })

    else -> emptyList()
}

private fun sensorField(
    control: ControlButton,
    suffix: String,
    axis: Int,
    read: () -> Int
) = ControlField(
    name = "${control.id}.$suffix",
    numericId = control.numericId,
    typeCode = control.typeCode,
    axis = axis,
    format = FieldFormat.I16,
    scale = 1,
    min = SENSOR_AXIS_MIN,
    max = SENSOR_AXIS_MAX,
    read = read
)

private fun axisField(
    control: ControlButton,
    suffix: String,
    axis: Int,
    min: Int,
    max: Int,
    read: () -> Int
) = ControlField(
    name = "${control.id}.$suffix",
    numericId = control.numericId,
    typeCode = control.typeCode,
    axis = axis,
    format = FieldFormat.I16,
    scale = 1,
    min = min,
    max = max,
    read = read
)

private fun discreteField(
    control: ControlButton,
    format: FieldFormat,
    min: Int,
    max: Int,
    read: () -> Int
) = ControlField(
    name = control.id,
    numericId = control.numericId,
    typeCode = control.typeCode,
    axis = 0,
    format = format,
    scale = 1,
    min = min,
    max = max,
    read = read
)
