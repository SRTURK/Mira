package com.mira.capture

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.os.ParcelFileDescriptor
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.security.DigestInputStream
import java.security.MessageDigest

/** Called from the packaged N7LiteRt constructor. HTP still maps the base model directly. */
object ModelStore {
    @JvmStatic
    @Synchronized
    fun open(context: Context, name: String): AssetFileDescriptor {
        if (name != "n7v5/prior-compatible.tflite") return context.assets.openFd(name)
        val file = File(context.cacheDir, "prior-compatible.tflite")
        DataInputStream(context.assets.open("n7v5/prior.delta").buffered()).use { input ->
            val delta = ModelDelta(input)
            if (!valid(file, delta)) {
                val tmp = File(context.cacheDir, "prior-compatible.tmp")
                try {
                    context.assets.openFd("n7v5/prior.tflite").use { base ->
                        FileInputStream(base.fileDescriptor).use { stream ->
                            val source = stream.channel.map(FileChannel.MapMode.READ_ONLY,
                                base.startOffset, base.length)
                            tmp.outputStream().use { delta.restore(source, it) }
                        }
                    }
                    check(tmp.renameTo(file))
                } finally {
                    tmp.delete()
                }
            }
        }
        return AssetFileDescriptor(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
            0, file.length())
    }

    private fun valid(file: File, delta: ModelDelta): Boolean {
        if (file.length() != delta.size.toLong()) return false
        val hash = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), hash).use { stream ->
            val buffer = ByteArray(128 * 1024)
            while (stream.read(buffer) >= 0) Unit
        }
        return delta.matches(hash.digest())
    }
}
