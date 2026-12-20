package com.momentbridge.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Native RAW pipeline. Decoding and resampling keep their pixels in direct
 * buffers so a 61 MP frame never has to fit in the Java heap.
 */
object RawNative {

    init {
        System.loadLibrary("mbraw")
    }

    /** Returns [width, height] from the RAW header without decoding pixels. */
    external fun probe(path: String): IntArray

    /** Decodes to interleaved 16 bit linear RGB: [width, height, ByteBuffer]. */
    external fun decode(path: String, halfSize: Boolean, autoWhite: Boolean): Array<Any>

    /** Lanczos resampling onto the fixed 4:3 canvas, EV applied. */
    external fun resize(
        source: ByteBuffer,
        width: Int,
        height: Int,
        outWidth: Int,
        outHeight: Int,
        fitPad: Boolean,
        ev: Float,
        threads: Int,
        centreX: Float = 0.5f,
        centreY: Float = 0.5f,
        zoom: Float = 1f,
    ): ByteBuffer

    /** Fast preview: half size decode downsampled to [maxSide], returns [w, h, ByteBuffer RGB8]. */
    external fun preview(path: String, maxSide: Int): Array<Any>

    external fun release(buffer: ByteBuffer)

    /** Mosaic + RAW10 packing: gains are four half resolution planes, matrix is 4x3. */
    external fun mosaicPack(
        canvas: ByteBuffer,
        width: Int,
        height: Int,
        angle: Int,
        gain0: FloatArray,
        gain1: FloatArray,
        gain2: FloatArray,
        gain3: FloatArray,
        matrix: FloatArray,
    ): ByteArray

    fun shorts(buffer: ByteBuffer): ByteBuffer = buffer.order(ByteOrder.nativeOrder())

    /** Same rule as the desktop build: half size only while it still covers 4096 px. */
    fun shouldDecodeHalf(width: Int): Boolean = width >= HALF_MIN_WIDTH

    const val HALF_MIN_WIDTH = 8192
}
