package dev.fonebrew.domain.device.flipper.rpc

import java.io.ByteArrayOutputStream
import java.io.IOException

internal const val MAX_RPC_FRAME = 16_384

internal data class ProtoField(val tag: Int, val number: ULong? = null, val bytes: ByteArray? = null)

/** Wire types used by the pinned schema. Unknown scalar and length-delimited fields are skippable. */
internal fun decodeProto(bytes: ByteArray): List<ProtoField> {
    var offset = 0
    fun take(): UByte {
        if (offset == bytes.size) throw IOException("Truncated protobuf field")
        return bytes[offset++].toUByte()
    }
    fun varint(): ULong {
        var value = 0UL
        for (index in 0..9) {
            val byte = take().toInt()
            if (index == 9 && byte > 1) throw IOException("Protobuf varint overflow")
            value = value or ((byte and 127).toULong() shl (index * 7))
            if (byte < 128) return value
        }
        throw IOException("Overlong protobuf varint")
    }
    fun fixed(size: Int) {
        if (size > bytes.size - offset) throw IOException("Truncated protobuf field")
        offset += size
    }

    val fields = mutableListOf<ProtoField>()
    while (offset < bytes.size) {
        val key = varint()
        if (key > UInt.MAX_VALUE.toULong() || key shr 3 == 0UL) throw IOException("Invalid protobuf tag")
        val tag = (key shr 3).toInt()
        when ((key and 7UL).toInt()) {
            0 -> fields.add(ProtoField(tag, number = varint()))
            1 -> fixed(8)
            2 -> {
                val length = varint()
                if (length > (bytes.size - offset).toULong()) throw IOException("Invalid protobuf field length")
                val start = offset
                fixed(length.toInt())
                fields.add(ProtoField(tag, bytes = bytes.copyOfRange(start, offset)))
            }
            5 -> fixed(4)
            else -> throw IOException("Unsupported protobuf wire type")
        }
    }
    return fields
}

internal fun List<ProtoField>.uint(tag: Int): UInt {
    val field = lastOrNull { it.tag == tag } ?: return 0u
    val value = field.number ?: throw IOException("Expected protobuf integer field $tag")
    if (value > UInt.MAX_VALUE.toULong()) throw IOException("Invalid protobuf uint32")
    return value.toUInt()
}

internal fun List<ProtoField>.payload(tag: Int): ByteArray? {
    val field = lastOrNull { it.tag == tag } ?: return null
    return field.bytes ?: throw IOException("Expected protobuf payload field $tag")
}

internal fun requestFrame(commandId: UInt, commandTag: Int, payload: ByteArray, hasNext: Boolean = false): ByteArray {
    val envelope = ByteArrayOutputStream().apply {
        writeVarint(8)
        writeVarint(commandId.toLong())
        if (hasNext) {
            writeVarint(24) // field 3 (has_next), varint
            writeVarint(1)
        }
        writeField(commandTag, payload)
    }.toByteArray()
    require(envelope.size <= MAX_RPC_FRAME)
    return ByteArrayOutputStream().apply {
        writeVarint(envelope.size.toLong())
        write(envelope)
    }.toByteArray()
}

internal fun encodeBytes(tag: Int, bytes: ByteArray): ByteArray =
    ByteArrayOutputStream().apply { writeField(tag, bytes) }.toByteArray()

/** Proto3 omits default values, so a zero/false/empty field encodes to nothing. Fields are emitted in the caller's (ascending) order. */
internal fun encodeString(tag: Int, value: String): ByteArray =
    if (value.isEmpty()) ByteArray(0) else encodeBytes(tag, value.encodeToByteArray())

internal fun encodeBool(tag: Int, value: Boolean): ByteArray =
    if (!value) ByteArray(0) else ByteArrayOutputStream().apply { writeVarint(tag.toLong() shl 3); writeVarint(1) }.toByteArray()

/** A nested message is always emitted, even when empty (it is a oneof member or a set sub-message). */
internal fun encodeMessage(tag: Int, message: ByteArray): ByteArray = encodeBytes(tag, message)

internal fun concat(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()

private fun ByteArrayOutputStream.writeField(tag: Int, bytes: ByteArray) {
    writeVarint((tag.toLong() shl 3) or 2)
    writeVarint(bytes.size.toLong())
    write(bytes)
}

private fun ByteArrayOutputStream.writeVarint(value: Long) {
    var remaining = value
    while (remaining >= 128) {
        write((remaining.toInt() and 127) or 128)
        remaining = remaining ushr 7
    }
    write(remaining.toInt())
}
