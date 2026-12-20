package com.momentbridge.app

import java.io.ByteArrayOutputStream

/**
 * Big-endian TIFF/EXIF writer matching the desktop output.
 *
 * Layout: IFD0 (camera identity) -> ExifIFD (capture details, including the 0x88B0
 * marker the editor uses to recognise a 一瞬 container) -> IFD1 with a thumbnail.
 */
object Exif {

    private const val TYPE_BYTE = 1
    private const val TYPE_ASCII = 2
    private const val TYPE_SHORT = 3
    private const val TYPE_LONG = 4
    private const val TYPE_UNDEFINED = 7

    private class Entry(val tag: Int, val type: Int, val count: Int, val payload: ByteArray)

    private fun ascii(tag: Int, value: String): Entry {
        val bytes = value.toByteArray(Charsets.US_ASCII) + 0x00.toByte()
        return Entry(tag, TYPE_ASCII, bytes.size, bytes)
    }

    private fun byte(tag: Int, value: Int) = Entry(tag, TYPE_BYTE, 1, byteArrayOf(value.toByte()))

    private fun short(tag: Int, value: Int) = Entry(
        tag, TYPE_SHORT, 1,
        byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte(), 0, 0),
    )

    private fun long(tag: Int, value: Int) = Entry(tag, TYPE_LONG, 1, intBytes(value))

    private fun undefined(tag: Int, value: ByteArray) = Entry(tag, TYPE_UNDEFINED, value.size, value)

    private fun intBytes(value: Int) = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(), ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte(),
    )

    /** Serialises one IFD at [base]; values longer than four bytes go to a data area. */
    private fun ifd(entries: List<Entry>, base: Int, next: Int): ByteArray {
        val sorted = entries.sortedBy { it.tag }
        val dataStart = base + 2 + sorted.size * 12 + 4
        val out = ByteArrayOutputStream()
        out.write((sorted.size shr 8) and 0xFF)
        out.write(sorted.size and 0xFF)
        var dataOffset = dataStart
        val data = ByteArrayOutputStream()
        for (entry in sorted) {
            out.write((entry.tag shr 8) and 0xFF)
            out.write(entry.tag and 0xFF)
            out.write((entry.type shr 8) and 0xFF)
            out.write(entry.type and 0xFF)
            out.write(intBytes(entry.count))
            if (entry.payload.size <= 4) {
                out.write(entry.payload)
                repeat(4 - entry.payload.size) { out.write(0) }
            } else {
                out.write(intBytes(dataOffset))
                data.write(entry.payload)
                if (entry.payload.size % 2 == 1) data.write(0)
                dataOffset += entry.payload.size + (entry.payload.size % 2)
            }
        }
        out.write(intBytes(next))
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    fun build(width: Int, height: Int, dateTime: String, subSeconds: String, thumbnail: ByteArray): ByteArray {
        val mode = Container.MODE
        val device = Container.DEVICE
        val model = Container.MODEL

        val ifd0 = { exifPointer: Int ->
            listOf(
                long(256, width),
                long(257, height),
                ascii(270, "Converted RAW / synthetic M9 input"),
                ascii(271, "Xiaomi"),
                ascii(272, model),
                short(274, 1),
                ascii(305, "MomentBridge 0.1"),
                ascii(306, dateTime),
                undefined(0x889A, byteArrayOf(0)),
                ascii(0x889D, "Madrid"),
                ascii(0x88A3, "{}"),
                ascii(0x9999, mode),
                ascii(0x9A00, model),
                long(34665, exifPointer),
            )
        }

        val exif = { _: Int, _: Int ->
            listOf(
                undefined(0x9000, "0230".toByteArray(Charsets.US_ASCII)),
                ascii(0x9003, dateTime),
                ascii(0x9004, dateTime),
                ascii(0x9290, subSeconds),
                ascii(0x9291, subSeconds),
                ascii(0x9292, subSeconds),
                short(0xA001, 1),
                long(0xA002, width),
                long(0xA003, height),
                short(0xA405, 23),
                byte(0x88B0, 1),
                long(0x8895, 0),
                undefined(0x889A, byteArrayOf(0)),
                ascii(0x889D, "Madrid"),
                ascii(0x889E, device),
                ascii(0x9999, mode),
                ascii(0x9A00, model),
                long(0xA661, 256),
            )
        }

        // Sizes are known before the offsets, so lay out in two passes.
        val probe0 = ifd(ifd0(0), 8, 0)
        val exifStart = 8 + probe0.size
        val probeExif = ifd(exif(0, 0), exifStart, 0)
        val ifd1Start = exifStart + probeExif.size
        val thumbStart = ifd1Start + 2 + 12 * 3 + 4

        val ifd1 = listOf(short(259, 6), long(513, thumbStart), long(514, thumbnail.size))

        val out = ByteArrayOutputStream()
        out.write('M'.code)
        out.write('M'.code)
        out.write(0)
        out.write(42)
        out.write(intBytes(8))
        out.write(ifd(ifd0(exifStart), 8, ifd1Start))
        out.write(ifd(exif(thumbStart, thumbnail.size), exifStart, 0))
        out.write(ifd(ifd1, ifd1Start, 0))
        out.write(thumbnail)
        return out.toByteArray()
    }
}
