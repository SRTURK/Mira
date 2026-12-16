package com.mira.capture

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.pow

// Decoder for Mira's own LinearRaw layout (dng.cpp), not arbitrary camera DNGs.
internal class MiraRaw(private val file: FileChannel) {
    private fun read(offset: Long, size: Int): ByteBuffer {
        require(offset >= 0 && size in 1..1048576 && offset + size <= file.size())
        val data = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (data.hasRemaining()) check(file.read(data, offset + data.position()) > 0)
        data.flip()
        return data
    }

    private val header = read(0, minOf(file.size(), 1048576L).toInt())
    private fun directory(at: Int): Map<Int, Int> {
        val n = header.getShort(at).toInt() and 65535
        require(n <= 256)
        return (0 until n).associate {
            val pos = at + 2 + 12 * it
            (header.getShort(pos).toInt() and 65535) to header.getInt(pos + 8)
        }
    }

    private val main = directory(header.getInt(4))
    private val raw = directory(main.getValue(330))
    val width = raw.getValue(256)
    val height = raw.getValue(257)
    val angle = PhotoOrientation.degrees(main[274] ?: 1)
    val previewOffset = main.getValue(273).toLong() and 0xffffffffL
    private val across = (width + 511) / 512
    private val offsets = raw.getValue(324)
    private val lengths = raw.getValue(325)
    private fun ratio(pos: Int) = header.getInt(pos).toDouble() / header.getInt(pos + 4)
    private val black = ratio(raw.getValue(50714)).toInt()
    private val white = header.getInt(raw.getValue(50717))
    private val exposure = 2.0.pow(main[50730]?.let { ratio(it) } ?: 0.0)
    private val matrix = FloatArray(9)
    private val gamma = IntArray(4096) {
        val v = it / 4095.0
        (255 * (if (v <= .0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - .055) + .5).toInt()
    }

    init {
        require(header.getInt(0) == 0x002a4949 && width in 1..65535 && height in 1..65535)
        require(raw[322] == 512 && raw[323] == 128 && raw[259] == 7 && white > black)
        // D50 XYZ to linear sRGB, following the camera's forward matrix and as-shot WB.
        val rgb = doubleArrayOf(3.13386,-1.61687,-.49061, -.97877,1.91614,.03345, .07195,-.22899,1.40524)
        val forward = main[50964] ?: main[50965]
        for (i in 0..2) for (j in 0..2) {
            val gain = exposure * 4095 / ((white - black) * ratio(main.getValue(50728) + 8*j))
            val value = if (forward != null) (0..2).sumOf { k ->
                rgb[3*i+k] * ratio(forward + 8*(3*k+j))
            } else if (i == j) 1.0 else 0.0
            matrix[3*i+j] = (gain * value).toFloat()
        }
    }

    // SOF3 with predictor 1 and Mira's fixed five-bit category table.
    internal fun unpack(index: Int, pixels: IntArray) {
        val offset = header.getInt(offsets + index*4).toLong() and 0xffffffffL
        val size = header.getInt(lengths + index*4)
        val bytes = read(offset, size).array()
        require(bytes[41] == 0xc3.toByte() && bytes[60] == 0xda.toByte())
        var pos = 73
        var bits = 0
        var count = 0
        for (i in pixels.indices) {
            while (count < 21 && pos < size - 2) {
                val b = bytes[pos++].toInt() and 255
                if (b == 255) require(bytes[pos++].toInt() == 0)
                bits = (bits shl 8) or b
                count += 8
            }
            count -= 5
            val n = (bits ushr count) and 31
            require(n <= 16 && count >= 0)
            val delta = when (n) {
                0 -> 0
                16 -> -32768
                else -> {
                    count -= n
                    require(count >= 0)
                    val mask = (1 shl n) - 1
                    val code = (bits ushr count) and mask
                    if (code < (1 shl (n-1))) code - mask else code
                }
            }
            val prev = when {
                i % 1536 >= 3 -> pixels[i-3]
                i >= 1536 -> pixels[i-1536]
                else -> 32768
            }
            pixels[i] = (prev + delta) and 65535
        }
    }

    fun region(left: Int, top: Int, right: Int, bottom: Int, sample: Int, cancelled: () -> Boolean): IntArray? {
        val stride = (right-left + sample-1) / sample
        val result = IntArray(stride * ((bottom-top + sample-1) / sample))
        val pixels = IntArray(512*128*3)
        val m = matrix
        for (ty in top/128..(bottom-1)/128) for (tx in left/512..(right-1)/512) {
            if (cancelled()) return null
            unpack(ty*across + tx, pixels)
            val x0 = tx*512
            val y0 = ty*128
            for (y in maxOf(top,y0) until minOf(bottom,y0+128) step sample) {
                var dst = ((y-top)/sample)*stride + (maxOf(left,x0)-left)/sample
                for (x in maxOf(left,x0) until minOf(right,x0+512) step sample) {
                    val p = ((y-y0)*512 + x-x0)*3
                    val r = pixels[p]-black
                    val g = pixels[p+1]-black
                    val b = pixels[p+2]-black
                    val red = gamma[(m[0]*r + m[1]*g + m[2]*b).toInt().coerceIn(0,4095)]
                    val green = gamma[(m[3]*r + m[4]*g + m[5]*b).toInt().coerceIn(0,4095)]
                    val blue = gamma[(m[6]*r + m[7]*g + m[8]*b).toInt().coerceIn(0,4095)]
                    result[dst++] = (255 shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
        }
        return result
    }
}
