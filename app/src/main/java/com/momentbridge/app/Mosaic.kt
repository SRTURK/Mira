package com.momentbridge.app

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Turns the linear RGB canvas into the M9 sensor mosaic and packs MIPI RAW10.
 *
 * The maths mirrors the desktop reference: per Bayer slot a colour matrix row and
 * a lens shading grid scale the pixel, the square-root encoding maps it into ten
 * bits, then four samples collapse into five bytes.
 */
object Mosaic {

    // Inverse of the row-normalised M9 colour matrix (see sensor.py).
    private val INVERSE = arrayOf(
        floatArrayOf(0.66255492f, 0.31755558f, 0.01988952f),
        floatArrayOf(0.12753522f, 0.83196300f, 0.04050178f),
        floatArrayOf(0.07405859f, 0.36814857f, 0.55779290f),
    )

    private val TAGS = intArrayOf(17, 15, 14, 16)
    private val CHANNELS = intArrayOf(2, 1, 1, 0)

    /** Mosaic and RAW10 packing run in native code: double precision and fast. */
    fun packCanvas(canvas: ByteBuffer, width: Int, height: Int, meta: Meta, rotation: Int? = null): ByteArray {
        val angle = rotation ?: ((meta.number(11, 0) / 90) % 4)
        val longSide = if (angle % 2 == 0) width else height
        val shortSide = if (angle % 2 == 0) height else width
        val halfWidth = longSide / 2
        val halfHeight = shortSide / 2
        val balance = whiteBalance(meta)
        val gains = Array(4) { index ->
            interpolate(
                meta.slice(TAGS[index]), meta.number(12, 13), meta.number(13, 17),
                halfWidth, halfHeight, balance[CHANNELS[index]],
            )
        }
        val matrix = FloatArray(12) { i -> INVERSE[CHANNELS[i / 3]][i % 3] }
        return RawNative.mosaicPack(
            canvas, width, height, angle, gains[0], gains[1], gains[2], gains[3], matrix,
        )
    }

    /** MIPI RAW10: four ten bit samples share five bytes. */
    fun pack(raw: ShortArray): ByteArray {
        require(raw.size % 4 == 0) { "RAW10 长度不合法" }
        val out = ByteArray(raw.size / 4 * 5)
        var source = 0
        var target = 0
        while (source < raw.size) {
            val a = raw[source].toInt() and 0x3FF
            val b = raw[source + 1].toInt() and 0x3FF
            val c = raw[source + 2].toInt() and 0x3FF
            val d = raw[source + 3].toInt() and 0x3FF
            out[target] = (a ushr 2).toByte()
            out[target + 1] = (b ushr 2).toByte()
            out[target + 2] = (c ushr 2).toByte()
            out[target + 3] = (d ushr 2).toByte()
            out[target + 4] = ((a and 3) or ((b and 3) shl 2) or ((c and 3) shl 4) or ((d and 3) shl 6)).toByte()
            source += 4
            target += 5
        }
        return out
    }

    private fun whiteBalance(meta: Meta): FloatArray {
        val awb = meta.slice(3)?.let { Meta(it) }
        val wb = FloatArray(3) { i -> awb?.fixed32(i + 1) ?: 1f }
        val green = if (wb[1] != 0f) wb[1] else 1f
        return floatArrayOf(wb[0] / green, 1f, wb[2] / green)
    }

    /** Bilinear spread of the 13x17 table across the half resolution planes. */
    private fun interpolate(table: ByteArray?, rows: Int, cols: Int, width: Int, height: Int, scale: Float): FloatArray {
        require(table != null && table.size >= rows * cols * 4) { "镜头阴影表不完整" }
        val buffer = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val grid = FloatArray(rows * cols)
        buffer.get(grid)

        // Horizontal pass at full width, then bilinear vertically.
        val wide = FloatArray(rows * width)
        for (row in 0 until rows) {
            for (x in 0 until width) {
                val position = if (width == 1) 0.0 else x * (cols - 1).toDouble() / (width - 1)
                val left = position.toInt().coerceIn(0, cols - 1)
                val right = (left + 1).coerceAtMost(cols - 1)
                val frac = (position - left).toFloat()
                val a = grid[row * cols + left]
                val b = grid[row * cols + right]
                wide[row * width + x] = a + (b - a) * frac
            }
        }

        val out = FloatArray(width * height)
        for (y in 0 until height) {
            val position = if (height == 1) 0.0 else y * (rows - 1).toDouble() / (height - 1)
            val top = position.toInt().coerceIn(0, rows - 1)
            val bottom = (top + 1).coerceAtMost(rows - 1)
            val frac = (position - top).toFloat()
            for (x in 0 until width) {
                val a = wide[top * width + x]
                val b = wide[bottom * width + x]
                out[y * width + x] = (a + (b - a) * frac) * scale
            }
        }
        return out
    }

    /** Reads uint16 RGB from the native buffer, optionally rotated like np.rot90. */
    private interface Pixels {
        val width: Int
        val height: Int
        fun get(x: Int, y: Int): FloatArray
    }

    private class ShortBufferReader(buffer: ByteBuffer, override val width: Int, override val height: Int) : Pixels {
        private val data = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        private val pixel = FloatArray(3)
        override fun get(x: Int, y: Int): FloatArray {
            val at = (y * width + x) * 3
            pixel[0] = (data.get(at).toInt() and 0xFFFF) / 65535f
            pixel[1] = (data.get(at + 1).toInt() and 0xFFFF) / 65535f
            pixel[2] = (data.get(at + 2).toInt() and 0xFFFF) / 65535f
            return pixel
        }
    }

    private class Rotated(private val source: Pixels, private val quarter: Int) : Pixels {
        override val width: Int = if (quarter == 2) source.width else source.height
        override val height: Int = if (quarter == 2) source.height else source.width
        override fun get(x: Int, y: Int): FloatArray = when (quarter) {
            1 -> source.get(y, source.height - 1 - x)
            2 -> source.get(source.width - 1 - x, source.height - 1 - y)
            else -> source.get(source.width - 1 - y, x)
        }
    }
}
