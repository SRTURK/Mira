package com.momentbridge.app

/**
 * Minimal protobuf reader for the M9 metadata blob.
 *
 * Only two wire types appear in this message (varint and length delimited), so the
 * reader stays deliberately small. Field numbers match the editor's M9Msg:
 * 1 IMGNAME, 3 AWB gains, 11 direction, 12/13 LSC rows and columns,
 * 14..17 LSC planes, 22/23 RAW width and height.
 */
class Meta(val bytes: ByteArray) {

    data class Field(val number: Int, val wireType: Int, val start: Int, val end: Int, val value: Long, val slice: ByteArray)

    val fields: List<Field> = parse()

    private fun parse(): List<Field> {
        val out = ArrayList<Field>()
        var i = 0
        while (i < bytes.size) {
            val start = i
            val tag = readVarint(i)
            i = tag.second
            val number = (tag.first ushr 3).toInt()
            when (val wire = (tag.first and 7L).toInt()) {
                0 -> {
                    val value = readVarint(i)
                    i = value.second
                    out += Field(number, wire, start, i, value.first, ByteArray(0))
                }
                2 -> {
                    val length = readVarint(i).let { i = it.second; it.first.toInt() }
                    require(length >= 0 && i + length <= bytes.size) { "M9 参数不完整" }
                    val slice = bytes.copyOfRange(i, i + length)
                    i += length
                    out += Field(number, wire, start, i, 0, slice)
                }
                1 -> {
                    require(i + 8 <= bytes.size) { "M9 参数不完整" }
                    val slice = bytes.copyOfRange(i, i + 8)
                    i += 8
                    out += Field(number, wire, start, i, 0, slice)
                }
                5 -> {
                    require(i + 4 <= bytes.size) { "M9 参数不完整" }
                    val slice = bytes.copyOfRange(i, i + 4)
                    i += 4
                    out += Field(number, wire, start, i, 0, slice)
                }
                else -> error("未知的 protobuf 类型 $wire")
            }
        }
        return out
    }

    /** Reads one varint and returns (value, next index). */
    private fun readVarint(from: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var index = from
        while (true) {
            require(index < bytes.size) { "M9 参数不完整" }
            val b = bytes[index].toInt() and 0xFF
            index++
            value = value or ((b and 0x7F).toLong() shl shift)
            if (b < 0x80) return value to index
            shift += 7
            require(shift <= 63) { "无效的 M9 参数" }
        }
    }

    fun number(field: Int, fallback: Int = 0): Int =
        fields.firstOrNull { it.number == field && it.wireType == 0 }?.value?.toInt() ?: fallback

    fun slice(field: Int): ByteArray? = fields.firstOrNull { it.number == field && it.wireType == 2 }?.slice

    fun fixed32(field: Int): Float? {
        val raw = fields.firstOrNull { it.number == field && it.wireType == 5 }?.slice ?: return null
        val bits = (raw[0].toInt() and 0xFF) or ((raw[1].toInt() and 0xFF) shl 8) or
            ((raw[2].toInt() and 0xFF) shl 16) or ((raw[3].toInt() and 0xFF) shl 24)
        return java.lang.Float.intBitsToFloat(bits)
    }

    /** Rewrites the given varint fields, keeping every other byte untouched. */
    fun patchVarints(changes: Map<Int, Int>): ByteArray {
        val out = java.io.ByteArrayOutputStream(bytes.size + 16)
        for (field in fields) {
            val replacement = changes[field.number]
            if (replacement != null && field.wireType == 0) {
                out.write(varintBytes((field.number shl 3).toLong()))
                out.write(varintBytes(replacement.toLong() and 0xFFFFFFFFL))
            } else {
                out.write(bytes, field.start, field.end - field.start)
            }
        }
        return out.toByteArray()
    }

    /** Replaces a field with new bytes, or drops it when [value] is null. */
    fun rewrite(changes: Map<Int, ByteArray?>): ByteArray {
        val out = java.io.ByteArrayOutputStream(bytes.size + 32)
        for (field in fields) {
            if (!changes.containsKey(field.number)) {
                out.write(bytes, field.start, field.end - field.start)
                continue
            }
            val value = changes[field.number] ?: continue
            if (field.wireType == 2) {
                out.write(varintBytes((field.number shl 3).toLong() or 2L))
                out.write(varintBytes(value.size.toLong()))
                out.write(value)
            } else {
                var v = 0L
                for ((index, b) in value.withIndex()) v = v or ((b.toLong() and 0xFF) shl (8 * index))
                out.write(varintBytes((field.number shl 3).toLong()))
                out.write(varintBytes(v))
            }
        }
        return out.toByteArray()
    }

    companion object {
        fun varintBytes(value: Long): ByteArray {
            var v = value
            val out = java.io.ByteArrayOutputStream(10)
            while (true) {
                if (v and 0x7FL.inv() == 0L) {
                    out.write(v.toInt())
                    return out.toByteArray()
                }
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
        }
    }
}
