package com.mira.capture

import java.io.DataInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Stream literals and shared ranges into the original LiteRT flatbuffer. */
internal class ModelDelta(private val input: DataInputStream) {
    private val digest = ByteArray(32)
    val size: Int

    init {
        require(input.readInt() == 0x4D444C31)
        input.readFully(digest)
        size = input.readInt()
        require(size > 0)
    }

    fun matches(hash: ByteArray) = hash.contentEquals(digest)

    fun restore(source: ByteBuffer, output: OutputStream) {
        val buffer = ByteArray(128 * 1024)
        val hash = MessageDigest.getInstance("SHA-256")
        var remaining = size
        while (remaining > 0) {
            val count = input.readInt()
            var bytes = kotlin.math.abs(count)
            require(bytes in 1..remaining)
            remaining -= bytes
            if (count > 0) {
                val offset = input.readInt()
                require(offset in 0..source.limit() - bytes)
                source.position(offset)
            }
            while (bytes > 0) {
                val n = minOf(bytes, buffer.size)
                if (count > 0) source.get(buffer, 0, n) else input.readFully(buffer, 0, n)
                output.write(buffer, 0, n)
                hash.update(buffer, 0, n)
                bytes -= n
            }
        }
        check(input.read() == -1 && matches(hash.digest())) { "模型数据校验失败" }
    }
}
